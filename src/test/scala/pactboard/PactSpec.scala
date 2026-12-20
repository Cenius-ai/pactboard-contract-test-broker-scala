package pactboard

import cats.effect.IO
import io.circe.Json
import org.http4s.Status

import pactboard.TestSupport.*

/** Immutable pact publishing, verification recording and the latest-verification matrix (F3, F4, F5). */
class PactSpec extends munit.CatsEffectSuite:

  private val pactJson: String =
    """{"consumer":{"name":"checkout-web"},"provider":{"name":"ledger-service"},"interactions":[]}"""

  private def publish(consumer: java.util.UUID, provider: java.util.UUID, version: String, content: String = pactJson): Json =
    Json.obj(
      "consumerServiceId" -> Json.fromString(consumer.toString),
      "providerServiceId" -> Json.fromString(provider.toString),
      "consumerVersion" -> Json.fromString(version),
      "contentJson" -> Json.fromString(content)
    )

  test("publishing stores a SHA-256 content hash and marks the newest row active") {
    harness.use { h =>
      val consumer = id("service:checkout-web")
      val provider = id("service:orders-api")
      val content = """{"consumer":{"name":"checkout-web"},"provider":{"name":"orders-api"},"interactions":[]}"""
      val expectedHash = pactboard.db.Seed.sha256(content)
      for
        first <- postJson(h, "/api/pacts", publish(consumer, provider, "9.9.9", content))
        firstBody <- bodyJson(first)
        second <- postJson(h, "/api/pacts", publish(consumer, provider, "9.9.9", content))
        secondBody <- bodyJson(second)
        listed <- get(h, s"/api/pacts?consumerId=$consumer")
        listedBody <- bodyJson(listed)
      yield
        assertEquals(first.status, Status.Created)
        assertEquals(firstBody.hcursor.downField("pact").get[String]("contentHash").toOption, Some(expectedHash))
        assertEquals(second.status, Status.Created)
        val firstId = firstBody.hcursor.downField("pact").get[String]("id").toOption.getOrElse("")
        val secondId = secondBody.hcursor.downField("pact").get[String]("id").toOption.getOrElse("")
        assertNotEquals(firstId, secondId)
        val rows = listedBody.hcursor.downField("pacts").as[List[Json]].getOrElse(Nil)
        val sameVersion = rows.filter(_.hcursor.get[String]("consumerVersion").toOption.contains("9.9.9"))
        assertEquals(sameVersion.size, 2, "every publish keeps an immutable row")
        assertEquals(sameVersion.count(_.hcursor.get[Boolean]("active").toOption.contains(true)), 1)
    }
  }

  test("publishing rejects a consumer that does not have the consumer role") {
    harness.use { h =>
      val pricing = id("service:pricing-service") // provider only
      val orders = id("service:orders-api")
      postJson(h, "/api/pacts", publish(pricing, orders, "1.0.0")).flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(response.status, Status.UnprocessableEntity)
          assert(json.hcursor.downField("fields").get[String]("consumerServiceId").toOption.isDefined)
        }
      }
    }
  }

  test("invalid pact JSON is rejected with a field error") {
    harness.use { h =>
      val consumer = id("service:checkout-web")
      val provider = id("service:orders-api")
      postJson(h, "/api/pacts", publish(consumer, provider, "1.0.0", "{not json")).flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(response.status, Status.UnprocessableEntity)
          assert(json.hcursor.downField("fields").get[String]("contentJson").toOption.isDefined)
        }
      }
    }
  }

  test("verifications are stored with a timestamp and listed newest first") {
    harness.use { h =>
      val pact = id("pact:checkout-orders-142")
      def record(version: String, success: Boolean, results: String): Json =
        Json.obj(
          "pactId" -> Json.fromString(pact.toString),
          "providerVersion" -> Json.fromString(version),
          "success" -> Json.fromBoolean(success),
          "testResults" -> Json.fromString(results)
        )
      for
        _ <- postJson(h, "/api/verifications", record("3.0.0", success = true, "all green"))
        _ <- IO.sleep(scala.concurrent.duration.DurationInt(5).millis)
        second <- postJson(h, "/api/verifications", record("3.1.0", success = false, "one failure"))
        detail <- get(h, s"/api/pacts/$pact")
        detailBody <- bodyJson(detail)
      yield
        assertEquals(second.status, Status.Created)
        val verifications = detailBody.hcursor.downField("verifications").as[List[Json]].getOrElse(Nil)
        assert(verifications.nonEmpty)
        val newest = verifications.head
        assertEquals(newest.hcursor.get[String]("providerVersion").toOption, Some("3.1.0"))
        assert(verifications.forall(_.hcursor.get[String]("createdAt").toOption.isDefined))
    }
  }

  test("verification is rejected once the provider loses its provider role") {
    harness.use { h =>
      val consumer = id("service:analytics-pipeline")
      val provider = id("service:payments-api")
      for
        pact <- postJson(h, "/api/pacts", publish(consumer, provider, "7.0.0"))
        pactBody <- bodyJson(pact)
        pactId = pactBody.hcursor.downField("pact").get[String]("id").toOption.getOrElse("")
        _ <- putJson(
          h,
          s"/api/services/$provider",
          Json.obj(
            "name" -> Json.fromString("payments-api"),
            "role" -> Json.fromString("consumer"),
            "repoUrl" -> Json.fromString(""),
            "description" -> Json.fromString("Role changed after publishing")
          )
        )
        response <- postJson(
          h,
          "/api/verifications",
          Json.obj(
            "pactId" -> Json.fromString(pactId),
            "providerVersion" -> Json.fromString("1.0.0"),
            "success" -> Json.fromBoolean(true)
          )
        )
        responseBody <- bodyJson(response)
      yield
        assertEquals(response.status, Status.UnprocessableEntity)
        assert(responseBody.hcursor.downField("fields").get[String]("pactId").toOption.exists(_.contains("consumer role only")))
    }
  }

  test("matrix rows are distinct by consumer version and cells use the latest verification") {
    harness.use { h =>
      val orders = id("service:orders-api")
      val pact = id("pact:checkout-orders-142")
      def record(version: String, success: Boolean): Json =
        Json.obj(
          "pactId" -> Json.fromString(pact.toString),
          "providerVersion" -> Json.fromString(version),
          "success" -> Json.fromBoolean(success),
          "testResults" -> Json.fromString(if success then "passed" else "failed")
        )
      for
        _ <- postJson(h, "/api/verifications", record("9.0.0", success = false))
        _ <- IO.sleep(scala.concurrent.duration.DurationInt(5).millis)
        _ <- postJson(h, "/api/verifications", record("9.0.0", success = true))
        matrix <- get(h, s"/api/matrix?providerId=$orders")
        matrixBody <- bodyJson(matrix)
      yield
        assertEquals(matrix.status, Status.Ok)
        val rows = matrixBody.hcursor.downField("rows").as[List[Json]].getOrElse(Nil)
        val keys = rows.flatMap { row =>
          for
            consumer <- row.hcursor.get[String]("consumerService").toOption
            version <- row.hcursor.get[String]("consumerVersion").toOption
          yield (consumer, version)
        }
        assertEquals(keys.distinct.size, keys.size, "matrix rows must be unique per consumer version")
        val versions = matrixBody.hcursor.downField("providerVersions").as[List[String]].getOrElse(Nil)
        assert(versions.contains("9.0.0"), versions.mkString(","))
        val checkoutRow = rows.find(_.hcursor.get[String]("consumerVersion").toOption.contains("1.4.2")).getOrElse(Json.Null)
        val cell = checkoutRow.hcursor.downField("cells").as[List[Json]].getOrElse(Nil)
          .find(_.hcursor.get[String]("providerVersion").toOption.contains("9.0.0"))
        val success = cell.flatMap(_.hcursor.downField("verification").get[Boolean]("success").toOption)
        assertEquals(success, Some(true), "the cell must show the newest verification only")
    }
  }

  test("matrix page renders pills for a provider with verifications") {
    harness.use { h =>
      val orders = id("service:orders-api")
      get(h, s"/matrix?providerId=$orders").flatMap(response => body(response).map { html =>
        assertEquals(response.status, Status.Ok)
        assert(html.contains("pill--pass"), "expected a passing pill in the matrix")
        assert(html.contains("matrix__consumer"), "expected matrix rows")
      })
    }
  }
