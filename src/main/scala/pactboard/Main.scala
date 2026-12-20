package pactboard

import cats.effect.{IO, IOApp}
import com.comcast.ip4s.{Host, Port}
import io.circe.Json
import org.http4s.{HttpApp, Request, Response, Status}
import org.http4s.ember.server.EmberServerBuilder
import org.http4s.server.middleware.Logger

import pactboard.auth.AuthService
import pactboard.db.{Db, Seed}
import pactboard.http.HttpSupport
import pactboard.ui.pages.ServerErrorPage

/** Boots the server: schema bootstrap, demo seed, then Ember on 0.0.0.0:$PORT. */
object Main extends IOApp.Simple:

  def run: IO[Unit] =
    val config = AppConfig.fromEnv()
    IO.blocking {
      val db = Db.open(config)
      val auth = new AuthService(db, config)
      val outcome =
        if config.seedOnBoot then Seed.run(db, auth)
        else Seed.Outcome(demoUserCreated = false, registrySeeded = false)
      (db, auth, outcome)
    }.flatMap { case (db, auth, outcome) =>
      val app = new App(db, auth, config)
      val host = Host.fromString(config.host).getOrElse(Host.fromString("0.0.0.0").get)
      val port = Port.fromInt(config.port).getOrElse(Port.fromInt(8080).get)
      val guarded = withErrorHandling(app, config)
      val logged = Logger.httpApp[IO](logHeaders = false, logBody = false)(guarded)

      IO.println(s"[pactboard] database ready at ${config.dbUrl}") *>
        IO.println(s"[pactboard] demo user created=${outcome.demoUserCreated} registry seeded=${outcome.registrySeeded}") *>
        EmberServerBuilder
          .default[IO]
          .withHost(host)
          .withPort(port)
          .withHttpApp(logged)
          .build
          .use(server =>
            IO.println(s"[pactboard] listening on http://${config.host}:${config.port}") *> IO.never
          )
    }

  /** Internal failures are logged in full and answered with a generic 500 (no stack traces to clients). */
  private def withErrorHandling(app: App, config: AppConfig): HttpApp[IO] =
    HttpApp[IO] { (request: Request[IO]) =>
      app.httpRoutes.orNotFound.run(request).handleErrorWith { error =>
        val path = request.uri.path.renderString
        IO.println(s"[pactboard] ERROR ${request.method.name} ${request.uri}: ${error.getClass.getName}: ${error.getMessage}") *>
          IO.delay(error.printStackTrace()) *>
          (if path.startsWith("/api") || path.startsWith("/static") then
             HttpSupport.json(
               Status.InternalServerError,
               Json.obj(
                 "error" -> Json.fromString("internal_error"),
                 "message" -> Json.fromString("Something went wrong handling that request.")
               )
             )
           else HttpSupport.html(Status.InternalServerError, ServerErrorPage.render(path)))
      }
    }
