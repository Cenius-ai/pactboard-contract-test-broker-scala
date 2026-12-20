package pactboard

import cats.effect.{IO, IOApp}

import pactboard.auth.AuthService
import pactboard.db.{Db, Seed}
import pactboard.repo.{EnvironmentRepository, PactRepository, ServiceRepository, UserRepository, VerificationRepository}

/**
 * Seed entrypoint. Creates the schema, ensures the demo user and loads the demo
 * registry when it is empty. Exits immediately and never binds the HTTP port.
 */
object SeedMain extends IOApp.Simple:

  def run: IO[Unit] =
    val config = AppConfig.fromEnv()
    IO.blocking {
      val db = Db.open(config)
      val auth = new AuthService(db, config)
      val outcome = Seed.run(db, auth)
      val counts = db.withConnection { conn =>
        (
          UserRepository.count(conn),
          ServiceRepository.list(conn).size,
          PactRepository.count(conn),
          VerificationRepository.count(conn),
          EnvironmentRepository.count(conn)
        )
      }
      db.close()
      (outcome, counts)
    }.flatMap { case (outcome, counts) =>
      val (users, services, pacts, verifications, environments) = counts
      IO.println(
        s"[pactboard] seed complete: demoUserCreated=${outcome.demoUserCreated} registrySeeded=${outcome.registrySeeded} " +
          s"users=$users services=$services pacts=$pacts verifications=$verifications environments=$environments"
      )
    }
