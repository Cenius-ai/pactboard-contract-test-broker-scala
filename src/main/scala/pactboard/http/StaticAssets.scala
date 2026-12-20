package pactboard.http

import scala.util.Using

import cats.effect.IO
import org.http4s.*
import org.http4s.dsl.io.*
import org.typelevel.ci.CIString

/** Serves the committed CSS, JS, font and icon files from the application classpath. */
object StaticAssets:

  private val contentTypes: Map[String, String] = Map(
    "css" -> "text/css; charset=utf-8",
    "js" -> "application/javascript; charset=utf-8",
    "svg" -> "image/svg+xml",
    "woff2" -> "font/woff2",
    "png" -> "image/png"
  )

  def routes: HttpRoutes[IO] = HttpRoutes.of[IO] { case request @ GET -> path if path.renderString.startsWith("/static/") =>
    serve(path.renderString.stripPrefix("/static/")).flatMap {
      case Some((body, contentType)) => IO.pure(Response[IO](Status.Ok).withEntity(body).withHeaders(Headers(
          Header.Raw(CIString("Content-Type"), contentType),
          Header.Raw(CIString("Cache-Control"), "public, max-age=300"),
          Header.Raw(CIString("X-Content-Type-Options"), "nosniff")
        )))
      case None => IO.pure(Response[IO](Status.NotFound))
    }
  }

  private def serve(relativePath: String): IO[Option[(Array[Byte], String)]] =
    if relativePath.contains("..") then IO.pure(None)
    else
      IO.blocking {
        val extension = relativePath.split('.').lastOption.getOrElse("")
        val contentType = contentTypes.getOrElse(extension, "application/octet-stream")
        Option(getClass.getResourceAsStream(s"/public/$relativePath")).flatMap { stream =>
          Using.resource(stream)(input => Some((input.readAllBytes(), contentType)))
        }
      }
