package pactboard

import cats.effect.IO
import io.circe.Json
import org.http4s.Status

import pactboard.TestSupport.*

/** Authentication, session lifecycle and HTML route protection (F1 / NFR). */
class AuthSpec extends munit.CatsEffectSuite:

  private def loginPayload(email: String, password: String): Json =
    Json.obj("email" -> Json.fromString(email), "password" -> Json.fromString(password))

  test("login page renders the demo credential hint") {
    harness.use { h =>
      get(h, "/login", authenticated = false).flatMap { response =>
        body(response).map { html =>
          assertEquals(response.status, Status.Ok)
          assert(html.contains("Demo: cenius@cenius.ai / cenius"), "demo hint must be visible on the login screen")
          assert(html.contains("data-toggle-password"), "password reveal control must be present")
        }
      }
    }
  }

  test("valid demo credentials return the user and set an HttpOnly session cookie") {
    harness.use { h =>
      postJson(h, "/api/auth/login", loginPayload("cenius@cenius.ai", "cenius"), authenticated = false).flatMap { response =>
        bodyJson(response).map { json =>
          assertEquals(response.status, Status.Ok)
          assertEquals(json.hcursor.downField("user").get[String]("email").toOption, Some("cenius@cenius.ai"))
          val cookie = response.headers.get(org.typelevel.ci.CIString("Set-Cookie")).map(_.head.value).getOrElse("")
          assert(cookie.contains("pactboard_session="), cookie)
          assert(cookie.contains("HttpOnly"), cookie)
          assert(cookie.contains("SameSite=Lax"), cookie)
        }
      }
    }
  }

  test("wrong password and unknown email return the same generic 401 message") {
    harness.use { h =>
      for
        wrongPassword <- postJson(h, "/api/auth/login", loginPayload("cenius@cenius.ai", "nope"), authenticated = false)
        unknownEmail <- postJson(h, "/api/auth/login", loginPayload("stranger@example.com", "cenius"), authenticated = false)
        wrongBody <- bodyJson(wrongPassword)
        unknownBody <- bodyJson(unknownEmail)
      yield
        assertEquals(wrongPassword.status, Status.Unauthorized)
        assertEquals(unknownEmail.status, Status.Unauthorized)
        assertEquals(wrongBody.hcursor.get[String]("message"), unknownBody.hcursor.get[String]("message"))
    }
  }

  test("protected API routes answer 401 JSON without a session") {
    harness.use { h =>
      for
        services <- get(h, "/api/services", authenticated = false)
        servicesBody <- bodyJson(services)
        matrix <- get(h, "/api/matrix", authenticated = false)
        dashboard <- get(h, "/api/dashboard", authenticated = false)
      yield
        assertEquals(services.status, Status.Unauthorized)
        assertEquals(servicesBody.hcursor.get[String]("error").toOption, Some("unauthorized"))
        assertEquals(matrix.status, Status.Unauthorized)
        assertEquals(dashboard.status, Status.Unauthorized)
    }
  }

  test("protected HTML routes redirect to the login page with a next target") {
    harness.use { h =>
      get(h, "/dashboard", authenticated = false).map { response =>
        assertEquals(response.status, Status.SeeOther)
        val location = response.headers.get(org.typelevel.ci.CIString("Location")).map(_.head.value).getOrElse("")
        assert(location.startsWith("/login?next="), location)
        assert(location.contains("%2Fdashboard"), location)
      }
    }
  }

  test("logout invalidates the session server-side") {
    harness.use { h =>
      for
        before <- get(h, "/api/auth/me")
        logout <- request(h, org.http4s.Method.POST, "/api/auth/logout")
        after <- get(h, "/api/auth/me")
      yield
        assertEquals(before.status, Status.Ok)
        assertEquals(logout.status, Status.NoContent)
        assertEquals(after.status, Status.Unauthorized)
    }
  }

  test("every navigation route renders for the signed-in demo user") {
    harness.use { h =>
      val routes = List("/dashboard", "/services", "/services/new", "/pacts", "/pacts/new", "/verifications/new", "/matrix", "/can-i-deploy", "/environments")
      routes.foldLeft(IO.pure(List.empty[(String, Status, String)])) { (acc, path) =>
        acc.flatMap { results =>
          get(h, path).flatMap(response => body(response).map(html => results :+ ((path, response.status, html))))
        }
      }.map { results =>
        results.foreach { case (path, status, html) =>
          assertEquals(status, Status.Ok, s"$path returned $status")
          assert(html.contains("</html>"), s"$path did not render a full document")
          assert(html.length > 2000, s"$path rendered too little content")
        }
      }
    }
  }

  test("static assets are served with the right content types") {
    harness.use { h =>
      for
        css <- get(h, "/static/app.css", authenticated = false)
        js <- get(h, "/static/app.js", authenticated = false)
        font <- get(h, "/static/fonts/atkinson-hyperlegible-400.woff2", authenticated = false)
        favicon <- get(h, "/static/favicon.svg", authenticated = false)
      yield
        assertEquals(css.status, Status.Ok)
        assertEquals(css.headers.get(org.typelevel.ci.CIString("Content-Type")).map(_.head.value), Some("text/css; charset=utf-8"))
        assertEquals(js.status, Status.Ok)
        assertEquals(font.status, Status.Ok)
        assertEquals(favicon.status, Status.Ok)
    }
  }

  test("security headers are set on HTML responses") {
    harness.use { h =>
      get(h, "/login", authenticated = false).map { response =>
        val headers = response.headers
        assert(headers.get(org.typelevel.ci.CIString("X-Content-Type-Options")).isDefined)
        assert(headers.get(org.typelevel.ci.CIString("X-Frame-Options")).isDefined)
        val csp = headers.get(org.typelevel.ci.CIString("Content-Security-Policy")).map(_.head.value).getOrElse("")
        assert(csp.contains("default-src 'self'"), csp)
        assert(!csp.contains("unsafe-inline"), csp)
      }
    }
  }

  test("HTML form posts without a valid CSRF token are rejected") {
    harness.use { h =>
      postForm(h, "/services", Map("_csrf" -> "forged", "name" -> "sneaky-service", "role" -> "consumer")).map { response =>
        assertEquals(response.status, Status.Forbidden)
      }
    }
  }

  test("repeated wrong passwords are throttled with 429 and a Retry-After header") {
    harness.use { h =>
      val attempts = (1 to 11).toList.foldLeft(IO.pure(List.empty[org.http4s.Status])) { (acc, _) =>
        acc.flatMap { statuses =>
          postJson(h, "/api/auth/login", loginPayload("cenius@cenius.ai", "wrong"), authenticated = false)
            .map(response => statuses :+ response.status)
        }
      }
      attempts.map { statuses =>
        assert(statuses.take(10).forall(_ == Status.Unauthorized), statuses.mkString(","))
        assertEquals(statuses.last, Status.TooManyRequests)
      }
    }
  }

  test("the health endpoints answer 200 without a session") {
    harness.use { h =>
      for
        health <- get(h, "/health", authenticated = false)
        healthz <- get(h, "/healthz", authenticated = false)
        healthzBody <- body(healthz)
      yield
        assertEquals(health.status, Status.Ok)
        assertEquals(healthz.status, Status.Ok)
        assertEquals(healthzBody.trim, "ok")
    }
  }
