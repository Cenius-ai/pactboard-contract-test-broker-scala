package pactboard

import java.util.UUID

import cats.effect.{IO, Resource}
import cats.effect.unsafe.implicits.global
import io.circe.Json
import org.http4s.*
import org.typelevel.ci.CIString

import pactboard.auth.AuthService
import pactboard.db.{Db, Seed}

/** Boots the real application against a private in-memory H2 database. */
object TestSupport:

  final case class Harness(app: App, db: Db, config: AppConfig, token: String):
    def cookie: Header.Raw = Header.Raw(CIString("Cookie"), s"pactboard_session=$token")

  def id(key: String): UUID = UUID.nameUUIDFromBytes(s"pactboard:$key".getBytes("UTF-8"))

  def harness: Resource[IO, Harness] =
    Resource.make {
      IO.blocking {
        val config = AppConfig
          .fromEnv(Map("PORT" -> "8080", "COOKIE_SECURE" -> "false"))
          .copy(
            dbUrl =
              s"jdbc:h2:mem:pactboard_${UUID.randomUUID()};DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;LOCK_TIMEOUT=10000"
          )
        val db = Db.open(config)
        val auth = new AuthService(db, config)
        Seed.run(db, auth)
        val token = auth.login("cenius@cenius.ai", "cenius").unsafeRunSync() match
          case pactboard.auth.LoginOutcome.Success(_, value) => value
          case _                                            => throw new IllegalStateException("demo user could not sign in")
        Harness(new App(db, auth, config), db, config, token)
      }
    }(h => IO.blocking(h.db.close()))

  def request(
      h: Harness,
      method: Method,
      path: String,
      authenticated: Boolean = true,
      body: Option[String] = None,
      contentType: Option[String] = None
  ): IO[Response[IO]] =
    val headers = Headers(
      List(
        Option.when(authenticated)(h.cookie),
        contentType.map(value => Header.Raw(CIString("Content-Type"), value))
      ).flatten
    )
    val base = Request[IO](method, Uri.unsafeFromString(path)).withHeaders(headers)
    h.app.httpRoutes.orNotFound.run(body.fold(base)(text => base.withEntity(text)))

  def get(h: Harness, path: String, authenticated: Boolean = true): IO[Response[IO]] =
    request(h, Method.GET, path, authenticated)

  def postJson(h: Harness, path: String, payload: Json, authenticated: Boolean = true): IO[Response[IO]] =
    request(h, Method.POST, path, authenticated, Some(payload.spaces2), Some("application/json"))

  def postForm(h: Harness, path: String, fields: Map[String, String], authenticated: Boolean = true): IO[Response[IO]] =
    val encoded = fields.map { case (key, value) => s"${encode(key)}=${encode(value)}" }.mkString("&")
    request(h, Method.POST, path, authenticated, Some(encoded), Some("application/x-www-form-urlencoded"))

  def putJson(h: Harness, path: String, payload: Json, authenticated: Boolean = true): IO[Response[IO]] =
    request(h, Method.PUT, path, authenticated, Some(payload.spaces2), Some("application/json"))

  def delete(h: Harness, path: String, authenticated: Boolean = true): IO[Response[IO]] =
    request(h, Method.DELETE, path, authenticated)

  def body(response: Response[IO]): IO[String] = response.bodyText.compile.string

  def bodyJson(response: Response[IO]): IO[Json] =
    body(response).map(text => io.circe.parser.parse(text).getOrElse(Json.Null))

  /** Extracts the per-session CSRF token from a rendered form. */
  def csrfOf(html: String): String =
    """name="_csrf" value="([^"]+)"""".r.findFirstMatchIn(html).map(_.group(1)).getOrElse("")

  def formBody(h: Harness, path: String): IO[Map[String, String]] =
    get(h, path).flatMap(body).map(html => Map("_csrf" -> csrfOf(html)))

  private def encode(value: String): String =
    java.net.URLEncoder.encode(value, "UTF-8")
