package pactboard

import cats.effect.IO
import io.circe.Json
import org.http4s.Status

import pactboard.TestSupport.*

/** Role-aware can-i-deploy, integrations and dashboard aggregation (F7, F8, F9, D7, D13, D14). */
class CanIDeploySpec extends munit.CatsEffectSuite:

  private val dev = id("environment:dev")
  private val staging = id("environment:staging")
  private val canary = id("environment:canary")
  private val production = id("environment:production")

  test("consumer direction passes when the deployed provider has a successful verification") {
    harness.use { h =>
      // checkout-web 1.4.2 -> orders-api, orders-api 2.1.0 is deployed in staging and verified.
      get(h, s"/api/can-i-deploy?serviceId=${id("service:checkout-web")}&environmentId=$staging&version=1.4.2").flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(response.status, Status.Ok)
          assertEquals(json.hcursor.get[String]("environmentName").toOption, Some("staging"))
          val checks = json.hcursor.downField("checks").as[List[Json]].getOrElse(Nil)
          assert(checks.nonEmpty)
          assert(json.hcursor.get[List[String]]("consideredVerificationIds").getOrElse(Nil).nonEmpty)
        }
      }
    }
  }

  test("a failed latest verification blocks with a human-readable reason") {
    harness.use { h =>
      // analytics-pipeline 3.0.0 in dev: orders-api 2.2.0 has no verification for that pact.
      get(h, s"/api/can-i-deploy?serviceId=${id("service:analytics-pipeline")}&environmentId=$dev&version=3.0.0").flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(json.hcursor.get[Boolean]("allowed").toOption, Some(false))
          val reasons = json.hcursor.get[List[String]]("blockingReasons").getOrElse(Nil)
          assert(reasons.exists(_.contains("No verification for orders-api 2.2.0")), reasons.mkString(" | "))
        }
      }
    }
  }

  test("both-role services evaluate consumer and provider directions in one verdict") {
    harness.use { h =>
      // orders-api is role=both: it consumes payments/inventory and provides to checkout/analytics/legacy.
      get(h, s"/api/can-i-deploy?serviceId=${id("service:orders-api")}&environmentId=$staging&version=2.1.0").flatMap { response =>
        bodyJson(response).map { json =>
          val checks = json.hcursor.downField("checks").as[List[Json]].getOrElse(Nil)
          val directions = checks.flatMap(_.hcursor.get[String]("direction").toOption).distinct.sorted
          assertEquals(directions, List("consumer", "provider"))
          val blocked = json.hcursor.get[Boolean]("allowed").toOption
          assertEquals(blocked, Some(false))
          assert(json.hcursor.get[List[String]]("blockingReasons").getOrElse(Nil).exists(_.contains("legacy-sync-bridge")))
        }
      }
    }
  }

  test("a provider deployed nowhere passes with an explicit no-deployed-counterpart note") {
    harness.use { h =>
      for
        consumer <- postJson(
          h,
          "/api/services",
          Json.obj("name" -> Json.fromString("widget-web"), "role" -> Json.fromString("consumer"))
        )
        consumerBody <- bodyJson(consumer)
        consumerId = consumerBody.hcursor.downField("service").get[String]("id").toOption.getOrElse("")
        _ <- postJson(
          h,
          "/api/pacts",
          Json.obj(
            "consumerServiceId" -> Json.fromString(consumerId),
            "providerServiceId" -> Json.fromString(id("service:identity-service").toString),
            "consumerVersion" -> Json.fromString("1.0.0"),
            "contentJson" -> Json.fromString("""{"consumer":{"name":"widget-web"},"provider":{"name":"identity-service"},"interactions":[]}""")
          )
        )
        verdict <- get(h, s"/api/can-i-deploy?serviceId=$consumerId&environmentId=$production&version=1.0.0")
        verdictBody <- bodyJson(verdict)
      yield
        assertEquals(verdictBody.hcursor.get[Boolean]("allowed").toOption, Some(true))
        val notes = verdictBody.hcursor.get[List[String]]("passingNotes").getOrElse(Nil)
        assert(notes.exists(_.contains("not deployed in production")), notes.mkString(" | "))
    }
  }

  test("a fresh integration passes end to end and then blocks after a failing verification") {
    harness.use { h =>
      for
        provider <- postJson(h, "/api/services", Json.obj("name" -> Json.fromString("currency-service"), "role" -> Json.fromString("provider")))
        providerBody <- bodyJson(provider)
        providerId = providerBody.hcursor.downField("service").get[String]("id").toOption.getOrElse("")
        pact <- postJson(
          h,
          "/api/pacts",
          Json.obj(
            "consumerServiceId" -> Json.fromString(id("service:checkout-web").toString),
            "providerServiceId" -> Json.fromString(providerId),
            "consumerVersion" -> Json.fromString("1.5.0"),
            "contentJson" -> Json.fromString("""{"consumer":{"name":"checkout-web"},"provider":{"name":"currency-service"},"interactions":[]}""")
          )
        )
        pactBody <- bodyJson(pact)
        pactId = pactBody.hcursor.downField("pact").get[String]("id").toOption.getOrElse("")
        _ <- postJson(
          h,
          "/api/verifications",
          Json.obj("pactId" -> Json.fromString(pactId), "providerVersion" -> Json.fromString("1.0.0"), "success" -> Json.fromBoolean(true))
        )
        _ <- postJson(
          h,
          "/api/deployments",
          Json.obj(
            "serviceId" -> Json.fromString(providerId),
            "environmentId" -> Json.fromString(staging.toString),
            "version" -> Json.fromString("1.0.0")
          )
        )
        passing <- get(h, s"/api/can-i-deploy?serviceId=${id("service:checkout-web")}&environmentId=$staging&version=1.5.0")
        passingBody <- bodyJson(passing)
        _ <- IO.sleep(scala.concurrent.duration.DurationInt(5).millis)
        _ <- postJson(
          h,
          "/api/verifications",
          Json.obj("pactId" -> Json.fromString(pactId), "providerVersion" -> Json.fromString("1.0.0"), "success" -> Json.fromBoolean(false))
        )
        failing <- get(h, s"/api/can-i-deploy?serviceId=${id("service:checkout-web")}&environmentId=$staging&version=1.5.0")
        failingBody <- bodyJson(failing)
      yield
        assertEquals(passingBody.hcursor.get[Boolean]("allowed").toOption, Some(true), passingBody.spaces2)
        assertEquals(failingBody.hcursor.get[Boolean]("allowed").toOption, Some(false))
        assert(failingBody.hcursor.get[List[String]]("blockingReasons").getOrElse(Nil).exists(_.contains("currency-service 1.0.0")))
    }
  }

  test("version is prefilled from the latest deployment in the HTML check form") {
    harness.use { h =>
      get(h, s"/can-i-deploy?serviceId=${id("service:analytics-pipeline")}&environmentId=$staging").flatMap { response =>
        body(response).map { html =>
          assertEquals(response.status, Status.Ok)
          assert(html.contains("""value="3.0.0""""), "expected the deployed version as the prefilled value")
        }
      }
    }
  }

  test("environment selectors are ordered by display_order") {
    harness.use { h =>
      get(h, "/can-i-deploy").flatMap(response => body(response).map { html =>
        val positions = List(">dev<", ">staging<", ">canary<", ">production<").map(html.indexOf)
        assert(positions.forall(_ >= 0), s"missing environment option: $positions")
        assertEquals(positions, positions.sorted)
      })
    }
  }

  test("integrations list consumes-from and provides-to from active pacts") {
    harness.use { h =>
      get(h, s"/api/services/${id("service:orders-api")}/integrations").flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(response.status, Status.Ok)
          val consumes = json.hcursor.downField("consumesFrom").as[List[Json]].getOrElse(Nil)
          val provides = json.hcursor.downField("providesTo").as[List[Json]].getOrElse(Nil)
          val consumed = consumes.flatMap(_.hcursor.get[String]("counterpartName").toOption).sorted
          val provided = provides.flatMap(_.hcursor.get[String]("counterpartName").toOption).sorted
          assertEquals(consumed, List("inventory-service", "payments-api"))
          assertEquals(provided, List("analytics-pipeline", "checkout-web", "legacy-sync-bridge"))
          assert(consumes.forall(_.hcursor.get[String]("latestConsumerVersion").toOption.isDefined))
        }
      }
    }
  }

  test("a service with no active pacts has empty integration lists") {
    harness.use { h =>
      get(h, s"/api/services/${id("service:identity-service")}/integrations").flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(json.hcursor.downField("consumesFrom").as[List[Json]].getOrElse(Nil), Nil)
          assertEquals(json.hcursor.downField("providesTo").as[List[Json]].getOrElse(Nil), Nil)
        }
      }
    }
  }

  test("dashboard defaults to the first service by name and orders environments") {
    harness.use { h =>
      get(h, "/api/dashboard").flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(response.status, Status.Ok)
          assertEquals(json.hcursor.downField("selectedService").get[String]("name").toOption, Some("analytics-pipeline"))
          val environments = json.hcursor.downField("environments").as[List[Json]].getOrElse(Nil)
          val names = environments.flatMap(_.hcursor.downField("environment").get[String]("name").toOption)
          assertEquals(names, List("dev", "staging", "canary", "production"))
          val statuses = environments.flatMap(_.hcursor.get[String]("status").toOption)
          assert(statuses.contains("blocked"), statuses.mkString(","))
          assert(statuses.contains("allowed"), statuses.mkString(","))
          assert(statuses.contains("not_deployed"), statuses.mkString(","))
        }
      }
    }
  }

  test("dashboard verdicts follow the selected service") {
    harness.use { h =>
      get(h, s"/api/dashboard?serviceId=${id("service:checkout-web")}").flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(json.hcursor.downField("selectedService").get[String]("name").toOption, Some("checkout-web"))
          val deployedVersions = json.hcursor.downField("environments").as[List[Json]].getOrElse(Nil)
            .flatMap(_.hcursor.get[String]("deployedVersion").toOption)
          assert(deployedVersions.contains("1.4.2"), deployedVersions.mkString(","))
        }
      }
    }
  }

  test("production shows not_deployed for a service without a deployment there") {
    harness.use { h =>
      get(h, s"/api/dashboard?serviceId=${id("service:analytics-pipeline")}").flatMap { response =>
        bodyJson(response).map { json =>
          val productionStatus = json.hcursor.downField("environments").as[List[Json]].getOrElse(Nil)
            .find(_.hcursor.downField("environment").get[String]("name").toOption.contains("production"))
            .flatMap(_.hcursor.get[String]("status").toOption)
          assertEquals(productionStatus, Some("not_deployed"))
        }
      }
    }
  }
