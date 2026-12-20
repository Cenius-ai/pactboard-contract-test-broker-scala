package pactboard.http

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

import cats.effect.IO
import io.circe.Json
import org.http4s.*
import org.typelevel.ci.CIString
import scalatags.Text.all.Frag

/** Shared response construction: security headers, cookies, redirects, HTML and JSON envelopes. */
object HttpSupport:

  val SessionCookie: String = "pactboard_session"

  private val Doctype: String = "<!DOCTYPE html>"

  private val csp: String =
    "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; " +
      "font-src 'self'; connect-src 'self'; form-action 'self'; base-uri 'none'; " +
      "frame-ancestors 'none'; object-src 'none'"

  private def securityHeaders: List[Header.Raw] = List(
    Header.Raw(CIString("X-Content-Type-Options"), "nosniff"),
    Header.Raw(CIString("X-Frame-Options"), "DENY"),
    Header.Raw(CIString("Referrer-Policy"), "strict-origin-when-cross-origin"),
    Header.Raw(CIString("Content-Security-Policy"), csp),
    Header.Raw(CIString("Permissions-Policy"), "camera=(), microphone=(), geolocation=()"),
    Header.Raw(CIString("Cache-Control"), "no-store")
  )

  private def build(status: Status, body: String, contentType: String, extra: List[Header.Raw]): Response[IO] =
    Response[IO](status)
      .withEntity(body)
      .withHeaders(Headers(Header.Raw(CIString("Content-Type"), contentType) :: securityHeaders ++ extra))

  def html(status: Status, content: Frag, extra: List[Header.Raw] = Nil): IO[Response[IO]] =
    IO.pure(build(status, Doctype + content.render, "text/html; charset=utf-8", extra))

  def htmlString(status: Status, content: String, extra: List[Header.Raw] = Nil): IO[Response[IO]] =
    IO.pure(build(status, content, "text/html; charset=utf-8", extra))

  def json(status: Status, body: Json, extra: List[Header.Raw] = Nil): IO[Response[IO]] =
    IO.pure(build(status, body.spaces2, "application/json; charset=utf-8", extra))

  def empty(status: Status, extra: List[Header.Raw] = Nil): IO[Response[IO]] =
    IO.pure(Response[IO](status).withHeaders(Headers(securityHeaders ++ extra)))

  /** The single project-wide error envelope. */
  def errorJson(
      status: Status,
      code: String,
      message: String,
      fields: Map[String, String] = Map.empty,
      extra: List[Header.Raw] = Nil
  ): IO[Response[IO]] =
    val payload = Json.obj(
      "error" -> Json.fromString(code),
      "message" -> Json.fromString(message),
      "fields" -> Json.fromFields(fields.toList.sortBy(_._1).map { case (key, value) => key -> Json.fromString(value) })
    )
    json(status, payload, extra)

  def redirect(location: String, extra: List[Header.Raw] = Nil): IO[Response[IO]] =
    IO.pure(
      Response[IO](Status.SeeOther)
        .withHeaders(Headers(Header.Raw(CIString("Location"), location) :: securityHeaders ++ extra))
    )

  def sessionCookie(token: String, ttlHours: Long, secure: Boolean): Header.Raw =
    val flags = new StringBuilder(s"$SessionCookie=$token; Path=/; Max-Age=${ttlHours * 3600}; HttpOnly; SameSite=Lax")
    if secure then flags.append("; Secure")
    Header.Raw(CIString("Set-Cookie"), flags.toString)

  def clearedSessionCookie: Header.Raw =
    Header.Raw(CIString("Set-Cookie"), s"$SessionCookie=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax")

  def sessionToken(req: Request[IO]): Option[String] =
    req.cookies.find(_.name == SessionCookie).map(_.content).filter(_.nonEmpty)

  /** Reads an application/x-www-form-urlencoded body into a first-value map. */
  def formData(req: Request[IO]): IO[Map[String, String]] =
    req.bodyText.compile.string.map(parseForm)

  def parseForm(body: String): Map[String, String] =
    body
      .split("&")
      .iterator
      .filter(_.nonEmpty)
      .flatMap { pair =>
        pair.split("=", 2) match
          case Array(key, value) => Some(decode(key) -> decode(value))
          case Array(key)        => Some(decode(key) -> "")
          case _                 => None
      }
      .toMap

  def encodeQuery(value: String): String =
    java.net.URLEncoder.encode(value, StandardCharsets.UTF_8)

  /** Only same-site relative paths are accepted as a post-login destination. */
  def safeNextPath(candidate: Option[String]): Option[String] =
    candidate.map(_.trim).filter(value => value.startsWith("/") && !value.startsWith("//"))

  private def decode(value: String): String =
    try URLDecoder.decode(value, StandardCharsets.UTF_8)
    catch case _: IllegalArgumentException => value
