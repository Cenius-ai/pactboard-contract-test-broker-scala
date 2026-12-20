package pactboard

import cats.effect.IO
import cats.syntax.semigroupk.*
import org.http4s.HttpRoutes

import pactboard.auth.AuthService
import pactboard.db.Db
import pactboard.http.{ApiRoutes, PageRoutes, StaticAssets}

/**
 * Wires the database, auth service and the three route families together.
 *
 * Order matters: committed static assets first, then the JSON API (which owns
 * `/api`), then the server-rendered pages.
 */
final class App(val db: Db, val auth: AuthService, val config: AppConfig):

  private val apiRoutes = new ApiRoutes(db, auth, config)
  private val pageRoutes = new PageRoutes(db, auth, config)

  val httpRoutes: HttpRoutes[IO] = StaticAssets.routes <+> apiRoutes.routes <+> pageRoutes.routes
