package pactboard

import cats.effect.IO

import pactboard.TestSupport.*
import pactboard.db.Seed
import pactboard.repo.*

/** Seed determinism and idempotency (T3 / NFR). */
class SeedSpec extends munit.CatsEffectSuite:

  test("the demo account exists and its password verifies through BCrypt") {
    harness.use { h =>
      IO.blocking {
        h.db.withConnection(conn => UserRepository.findByEmail(conn, "cenius@cenius.ai"))
      }.map {
        case Some((user, hash)) =>
          assertEquals(user.email, "cenius@cenius.ai")
          assertEquals(user.displayName, "Cenius Demo")
          assert(hash.startsWith("$2a$") || hash.startsWith("$2b$"), s"expected a BCrypt hash, got $hash")
          assert(org.mindrot.jbcrypt.BCrypt.checkpw("cenius", hash), "the seeded password must verify")
          assert(!hash.contains("cenius"), "the plain password must never be stored")
        case None => fail("demo user was not seeded")
      }
    }
  }

  test("seed data covers every entity the screens need") {
    harness.use { h =>
      IO.blocking {
        h.db.withConnection { conn =>
          (
            UserRepository.count(conn),
            ServiceRepository.list(conn).size,
            EnvironmentRepository.list(conn).map(_.displayOrder),
            PactRepository.count(conn),
            VerificationRepository.count(conn),
            DeploymentRepository.count(conn)
          )
        }
      }.map { case (users, services, orders, pacts, verifications, deployments) =>
        assertEquals(users, 1)
        assertEquals(services, 10)
        assertEquals(orders, List(10, 20, 25, 30))
        assert(pacts >= 10, s"expected at least 10 pacts, got $pacts")
        assert(verifications >= 12, s"expected at least 12 verifications, got $verifications")
        assert(deployments >= 20, s"expected at least 20 deployments, got $deployments")
      }
    }
  }

  test("re-running the seed is idempotent") {
    harness.use { h =>
      IO.blocking {
        def counts(): (Int, Int, Int, Int) = h.db.withConnection { conn =>
          (ServiceRepository.list(conn).size, PactRepository.count(conn), VerificationRepository.count(conn), DeploymentRepository.count(conn))
        }
        val before = counts()
        val auth = new pactboard.auth.AuthService(h.db, h.config)
        val outcome = Seed.run(h.db, auth)
        val after = counts()
        (outcome, before, after)
      }.map { case (outcome, before, after) =>
        assertEquals(outcome.demoUserCreated, false)
        assertEquals(outcome.registrySeeded, false)
        assertEquals(after, before)
      }
    }
  }

  test("seeded pacts keep exactly one active row per consumer + provider + version") {
    harness.use { h =>
      IO.blocking {
        h.db.withConnection { conn =>
          val pacts = PactRepository.list(conn, None, None, 500)
          val active = PactRepository.activeIds(conn)
          pacts.groupBy(pact => (pact.consumerServiceId, pact.providerServiceId, pact.consumerVersion)).values
            .map(rows => rows.count(pact => active.contains(pact.id)))
            .toList
        }
      }.map { activeCounts =>
        assert(activeCounts.nonEmpty)
        assert(activeCounts.forall(_ == 1), s"expected one active pact per key, got $activeCounts")
      }
    }
  }

  test("the republished pact keeps the older row as superseded") {
    harness.use { h =>
      IO.blocking {
        h.db.withConnection { conn =>
          val pacts = PactRepository.list(conn, None, None, 500).filter(pact =>
            pact.consumerServiceId == id("service:orders-api") &&
              pact.providerServiceId == id("service:payments-api") &&
              pact.consumerVersion == "2.1.0"
          )
          val active = PactRepository.activeIds(conn)
          (pacts.size, pacts.count(pact => active.contains(pact.id)))
        }
      }.map { case (total, activeCount) =>
        assert(total >= 2, s"expected the republished version to keep both rows, got $total")
        assertEquals(activeCount, 1)
      }
    }
  }
