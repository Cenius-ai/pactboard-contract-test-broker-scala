package pactboard

import io.circe.Json
import org.http4s.Status

import pactboard.TestSupport.*

/** Service registry CRUD, role validation and delete safety (F2 / D8). */
class ServiceSpec extends munit.CatsEffectSuite:

  private def payload(name: String, role: String, repo: String = "", description: String = ""): Json =
    Json.obj(
      "name" -> Json.fromString(name),
      "role" -> Json.fromString(role),
      "repoUrl" -> Json.fromString(repo),
      "description" -> Json.fromString(description)
    )

  test("creating a service stores it and it appears in the list") {
    harness.use { h =>
      for
        created <- postJson(h, "/api/services", payload("ledger-service", "provider", "https://example.com/ledger", "Ledger"))
        createdBody <- bodyJson(created)
        listed <- get(h, "/api/services")
        listedBody <- bodyJson(listed)
      yield
        assertEquals(created.status, Status.Created)
        val name = createdBody.hcursor.downField("service").get[String]("name").toOption
        assertEquals(name, Some("ledger-service"))
        val names = listedBody.hcursor.downField("services").as[List[Json]].getOrElse(Nil).flatMap(_.hcursor.get[String]("name").toOption)
        assert(names.contains("ledger-service"), names.mkString(","))
    }
  }

  test("blank names are rejected with a 422 field map and no row is inserted") {
    harness.use { h =>
      for
        response <- postJson(h, "/api/services", payload("", "consumer"))
        responseBody <- bodyJson(response)
        listed <- get(h, "/api/services")
        listedBody <- bodyJson(listed)
      yield
        assertEquals(response.status, Status.UnprocessableEntity)
        assert(responseBody.hcursor.downField("fields").get[String]("name").toOption.isDefined)
        assertEquals(listedBody.hcursor.downField("services").as[List[Json]].getOrElse(Nil).size, 10)
    }
  }

  test("duplicate names are rejected with 409") {
    harness.use { h =>
      postJson(h, "/api/services", payload("orders-api", "both")).map(response => assertEquals(response.status, Status.Conflict))
    }
  }

  test("a referenced service cannot be deleted (409) but a fresh one can (204)") {
    harness.use { h =>
      val orders = id("service:orders-api")
      for
        blocked <- delete(h, s"/api/services/$orders")
        blockedBody <- bodyJson(blocked)
        created <- postJson(h, "/api/services", payload("temp-service", "consumer"))
        createdBody <- bodyJson(created)
        freshId = createdBody.hcursor.downField("service").get[String]("id").toOption.getOrElse("")
        removed <- delete(h, s"/api/services/$freshId")
        missing <- get(h, s"/api/services/$freshId")
      yield
        assertEquals(blocked.status, Status.Conflict)
        assert(blockedBody.hcursor.get[String]("message").toOption.exists(_.contains("referenced")))
        assertEquals(created.status, Status.Created)
        assertEquals(removed.status, Status.NoContent)
        assertEquals(missing.status, Status.NotFound)
    }
  }

  test("updating a service persists the new values") {
    harness.use { h =>
      val ledger = id("service:legacy-sync-bridge")
      for
        updated <- putJson(h, s"/api/services/$ledger", payload("legacy-sync-bridge", "consumer", "", "Updated description"))
        updatedBody <- bodyJson(updated)
        fetched <- get(h, s"/api/services/$ledger")
        fetchedBody <- bodyJson(fetched)
      yield
        assertEquals(updated.status, Status.Ok)
        assertEquals(updatedBody.hcursor.downField("service").get[String]("role").toOption, Some("consumer"))
        assertEquals(fetchedBody.hcursor.downField("service").get[String]("role").toOption, Some("consumer"))
        assertEquals(
          fetchedBody.hcursor.downField("service").get[String]("description").toOption,
          Some("Updated description")
        )
    }
  }

  test("HTML create form persists the service and redirects to its detail page") {
    harness.use { h =>
      for
        csrf <- formBody(h, "/services/new")
        created <- postForm(
          h,
          "/services",
          csrf ++ Map("name" -> "reports-service", "role" -> "provider", "repoUrl" -> "", "description" -> "Daily reports")
        )
        listed <- get(h, "/services")
        html <- body(listed)
      yield
        assertEquals(created.status, Status.SeeOther)
        val location = created.headers.get(org.typelevel.ci.CIString("Location")).map(_.head.value).getOrElse("")
        assert(location.contains("/services/"), location)
        assert(html.contains("reports-service"), "created service must render in the list after redirect")
    }
  }

  test("HTML delete of a referenced service explains the block inline") {
    harness.use { h =>
      val orders = id("service:orders-api")
      for
        csrf <- formBody(h, s"/services/$orders")
        response <- postForm(h, s"/services/$orders/delete", csrf)
        html <- body(response)
      yield
        assertEquals(response.status, Status.Conflict)
        assert(html.contains("Deletion blocked"), html.take(400))
        assert(html.contains("referenced by"), html.take(2000))
    }
  }

  test("unknown service ids answer 404") {
    harness.use { h =>
      get(h, "/api/services/00000000-0000-0000-0000-000000000000").map(response => assertEquals(response.status, Status.NotFound))
    }
  }
