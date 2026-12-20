package pactboard.http

import java.time.Instant
import java.util.UUID

import cats.effect.IO
import io.circe.{Decoder, Json}
import io.circe.generic.semiauto.deriveDecoder
import io.circe.syntax.*
import org.http4s.*
import org.http4s.circe.*
import org.http4s.dsl.io.*

import pactboard.AppConfig
import org.typelevel.ci.CIString

import pactboard.auth.{AuthedSession, AuthService, LoginOutcome}
import pactboard.db.{Db, Seed}
import pactboard.domain.*
import pactboard.logic.{CanIDeploy, Dashboard, Integrations, Matrix}
import pactboard.repo.*

/** Payloads accepted by the JSON API. Every field is optional so validation owns the error map. */
final case class LoginPayload(email: Option[String], password: Option[String])
final case class ServicePayload(name: Option[String], role: Option[String], repoUrl: Option[String], description: Option[String])
final case class PactPayload(
    consumerServiceId: Option[String],
    providerServiceId: Option[String],
    consumerVersion: Option[String],
    contentJson: Option[String]
)
final case class VerificationPayload(pactId: Option[String], providerVersion: Option[String], success: Option[Boolean], testResults: Option[String])
final case class DeploymentPayload(serviceId: Option[String], environmentId: Option[String], version: Option[String])

object PayloadDecoders:
  given LoginPayload: Decoder[LoginPayload] = deriveDecoder
  given ServicePayload: Decoder[ServicePayload] = deriveDecoder
  given PactPayload: Decoder[PactPayload] = deriveDecoder
  given VerificationPayload: Decoder[VerificationPayload] = deriveDecoder
  given DeploymentPayload: Decoder[DeploymentPayload] = deriveDecoder

final class ApiRoutes(db: Db, auth: AuthService, config: AppConfig):

  import PayloadDecoders.given

  def routes: HttpRoutes[IO] = HttpRoutes.of[IO] {

    case req @ GET -> Root / "api" / "health" =>
      HttpSupport.json(Status.Ok, Json.obj("status" -> Json.fromString("ok")))

    // ------------------------------------------------------------------ auth

    case req @ POST -> Root / "api" / "auth" / "login" =>
      withJson[LoginPayload](req) { payload =>
        Validation.login(payload.email.getOrElse(""), payload.password.getOrElse("")) match
          case Left(errors) =>
            HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the email and password fields.", errors)
          case Right(input) =>
            auth.login(input.email, input.password).flatMap {
              case LoginOutcome.InvalidCredentials =>
                HttpSupport.errorJson(Status.Unauthorized, "unauthorized", "Email or password is incorrect.")
              case LoginOutcome.Throttled(seconds) =>
                val minutes = math.max(1L, seconds / 60L)
                HttpSupport.errorJson(
                  Status.TooManyRequests,
                  "too_many_attempts",
                  s"Too many sign-in attempts. Try again in $minutes minutes.",
                  Map.empty,
                  List(Header.Raw(CIString("Retry-After"), seconds.toString))
                )
              case LoginOutcome.Success(session, token) =>
                HttpSupport.json(
                  Status.Ok,
                  Json.obj("user" -> ApiJson.user(session.user)),
                  List(HttpSupport.sessionCookie(token, config.sessionTtlHours, config.cookieSecure))
                )
            }
      }

    case req @ POST -> Root / "api" / "auth" / "logout" =>
      withSession(req) { _ =>
        HttpSupport.sessionToken(req) match
          case Some(token) =>
            auth.logout(token) *> HttpSupport.empty(Status.NoContent, List(HttpSupport.clearedSessionCookie))
          case None => HttpSupport.empty(Status.NoContent, List(HttpSupport.clearedSessionCookie))
      }

    case req @ GET -> Root / "api" / "auth" / "me" =>
      withSession(req) { session =>
        HttpSupport.json(Status.Ok, Json.obj("user" -> ApiJson.user(session.user)))
      }

    // -------------------------------------------------------------- services

    case req @ GET -> Root / "api" / "services" =>
      withSession(req) { _ =>
        withConnection(ServiceRepository.summaries).flatMap { rows =>
          HttpSupport.json(Status.Ok, Json.obj("services" -> Json.fromValues(rows.map(ApiJson.serviceSummary))))
        }
      }

    case req @ POST -> Root / "api" / "services" =>
      withSession(req) { _ =>
        withJson[ServicePayload](req) { payload =>
          Validation.service(
            payload.name.getOrElse(""),
            payload.role.getOrElse(""),
            payload.repoUrl.getOrElse(""),
            payload.description.getOrElse("")
          ) match
            case Left(errors) =>
              HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the highlighted fields.", errors)
            case Right(input) =>
              createService(input).flatMap {
                case Left(response) => response
                case Right(row)     => HttpSupport.json(Status.Created, Json.obj("service" -> ApiJson.service(row)))
              }
        }
      }

    case req @ GET -> Root / "api" / "services" / UUIDVar(id) =>
      withSession(req) { _ =>
        withConnection { conn =>
          ServiceRepository.summaries(conn).find(_.service.id == id)
        }.flatMap {
          case None => serviceNotFound
          case Some(summary) =>
            HttpSupport.json(Status.Ok, Json.obj("service" -> ApiJson.serviceSummary(summary)))
        }
      }

    case req @ PUT -> Root / "api" / "services" / UUIDVar(id) =>
      withSession(req) { _ =>
        withJson[ServicePayload](req) { payload =>
          Validation.service(
            payload.name.getOrElse(""),
            payload.role.getOrElse(""),
            payload.repoUrl.getOrElse(""),
            payload.description.getOrElse("")
          ) match
            case Left(errors) =>
              HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the highlighted fields.", errors)
            case Right(input) =>
              IO.blocking(db.transaction { conn =>
                ServiceRepository.find(conn, id) match
                  case None => Left(Status.NotFound)
                  case Some(_) =>
                    ServiceRepository.findByName(conn, input.name) match
                      case Some(existing) if existing.id != id => Left(Status.Conflict)
                      case _ =>
                        ServiceRepository.update(conn, id, input.name, input.role, input.repoUrl, input.description, Instant.now())
                        Right(())
              }).flatMap {
                case Left(Status.Conflict) =>
                  HttpSupport.errorJson(Status.Conflict, "conflict", "A service with that name already exists.", Map("name" -> "A service with that name already exists."))
                case Left(_) => serviceNotFound
                case Right(_) =>
                  withConnection(conn => ServiceRepository.find(conn, id)).flatMap {
                    case Some(row) => HttpSupport.json(Status.Ok, Json.obj("service" -> ApiJson.service(row)))
                    case None      => serviceNotFound
                  }
              }
        }
      }

    case req @ DELETE -> Root / "api" / "services" / UUIDVar(id) =>
      withSession(req) { _ =>
        deleteService(id).flatMap {
          case Left(response) => response
          case Right(_)       => HttpSupport.empty(Status.NoContent)
        }
      }

    case req @ GET -> Root / "api" / "services" / UUIDVar(id) / "integrations" =>
      withSession(req) { _ =>
        withConnection { conn =>
          ServiceRepository.find(conn, id).map(service => Integrations.forService(conn, service))
        }.flatMap {
          case None        => serviceNotFound
          case Some(value) => HttpSupport.json(Status.Ok, ApiJson.integrations(value))
        }
      }

    case req @ GET -> Root / "api" / "services" / UUIDVar(id) / "deployments" =>
      withSession(req) { _ =>
        withConnection { conn =>
          ServiceRepository.find(conn, id).map { service =>
            val history = DeploymentRepository.listForService(conn, id)
            val latest = DeploymentRepository.latestPerEnvironment(conn, id)
            (service, history, latest)
          }
        }.flatMap {
          case None => serviceNotFound
          case Some((service, history, latest)) =>
            val latestJson = Json.fromFields(latest.toList.map { case (environmentId, deployment) =>
              environmentId.toString -> Json.fromString(deployment.version)
            })
            HttpSupport.json(
              Status.Ok,
              Json.obj(
                "service" -> ApiJson.service(service),
                "deployments" -> Json.fromValues(history.map { case (deployment, environmentName) =>
                  ApiJson.deployment(deployment).deepMerge(Json.obj("environmentName" -> Json.fromString(environmentName)))
                }),
                "latestByEnvironment" -> latestJson
              )
            )
        }
      }

    // ---------------------------------------------------------- environments

    case req @ GET -> Root / "api" / "environments" =>
      withSession(req) { _ =>
        withConnection(EnvironmentRepository.list).flatMap { rows =>
          HttpSupport.json(Status.Ok, Json.obj("environments" -> Json.fromValues(rows.map(ApiJson.environment))))
        }
      }

    // ------------------------------------------------------------ deployments

    case req @ POST -> Root / "api" / "deployments" =>
      withSession(req) { _ =>
        withJson[DeploymentPayload](req) { payload =>
          Validation.deployment(
            payload.serviceId.getOrElse(""),
            payload.environmentId.getOrElse(""),
            payload.version.getOrElse("")
          ) match
            case Left(errors) =>
              HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the highlighted fields.", errors)
            case Right(input) =>
              IO.blocking(db.transaction { conn =>
                (ServiceRepository.find(conn, input.serviceId), EnvironmentRepository.find(conn, input.environmentId)) match
                  case (None, _) => Left("serviceId")
                  case (_, None) => Left("environmentId")
                  case (Some(_), Some(_)) =>
                    val now = Instant.now()
                    val row = DeploymentRow(UUID.randomUUID(), input.serviceId, input.environmentId, input.version, now, now)
                    DeploymentRepository.insert(conn, row)
                    Right(row)
              }).flatMap {
                case Left(field) =>
                  HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the highlighted fields.", Map(field -> s"Unknown ${if field == "serviceId" then "service" else "environment"}."))
                case Right(row) => HttpSupport.json(Status.Created, Json.obj("deployment" -> ApiJson.deployment(row)))
              }
        }
      }

    // ----------------------------------------------------------------- pacts

    case req @ GET -> Root / "api" / "pacts" =>
      withSession(req) { _ =>
        val params = req.uri.query.params
        val consumerId = params.get("consumerId").flatMap(Validation.parseUuid)
        val providerId = params.get("providerId").flatMap(Validation.parseUuid)
        withConnection(conn => PactRepository.summaries(conn, consumerId, providerId)).flatMap { rows =>
          HttpSupport.json(Status.Ok, Json.obj("pacts" -> Json.fromValues(rows.map(ApiJson.pactSummary(_)))))
        }
      }

    case req @ POST -> Root / "api" / "pacts" =>
      withSession(req) { _ =>
        withJson[PactPayload](req) { payload =>
          Validation.pact(
            payload.consumerServiceId.getOrElse(""),
            payload.providerServiceId.getOrElse(""),
            payload.consumerVersion.getOrElse(""),
            payload.contentJson.getOrElse("")
          ) match
            case Left(errors) =>
              HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the highlighted fields.", errors)
            case Right(input) =>
              publishPact(input).flatMap {
                case Left(response) => response
                case Right(pact) =>
                  HttpSupport.json(
                    Status.Created,
                    Json.obj("pact" -> ApiJson.pact(pact, withContent = true).deepMerge(Json.obj("active" -> Json.fromBoolean(true))))
                  )
              }
        }
      }

    case req @ GET -> Root / "api" / "pacts" / UUIDVar(id) =>
      withSession(req) { _ =>
        withConnection { conn =>
          PactRepository.find(conn, id).map { pact =>
            val active = PactRepository.activeIds(conn).contains(pact.id)
            val verificationRows = VerificationRepository.listForPact(conn, pact.id)
            (pact, active, verificationRows)
          }
        }.flatMap {
          case None => HttpSupport.errorJson(Status.NotFound, "not_found", "No pact with that id.")
          case Some((pact, active, verificationRows)) =>
            HttpSupport.json(
              Status.Ok,
              Json.obj(
                "pact" -> ApiJson.pact(pact, withContent = true).deepMerge(Json.obj("active" -> Json.fromBoolean(active))),
                "verifications" -> Json.fromValues(verificationRows.map(ApiJson.verification))
              )
            )
        }
      }

    // --------------------------------------------------------- verifications

    case req @ GET -> Root / "api" / "verifications" =>
      withSession(req) { _ =>
        val params = req.uri.query.params
        val pactId = params.get("pactId").flatMap(Validation.parseUuid)
        val providerVersion = params.get("providerVersion")
        withConnection(conn => VerificationRepository.list(conn, pactId, providerVersion)).flatMap { rows =>
          HttpSupport.json(Status.Ok, Json.obj("verifications" -> Json.fromValues(rows.map(ApiJson.verification))))
        }
      }

    case req @ POST -> Root / "api" / "verifications" =>
      withSession(req) { _ =>
        withJson[VerificationPayload](req) { payload =>
          Validation.verification(
            payload.pactId.getOrElse(""),
            payload.providerVersion.getOrElse(""),
            payload.success.map(_.toString).getOrElse(""),
            payload.testResults.getOrElse("")
          ) match
            case Left(errors) =>
              HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the highlighted fields.", errors)
            case Right(input) =>
              recordVerification(input).flatMap {
                case Left(response) => response
                case Right(row)     => HttpSupport.json(Status.Created, Json.obj("verification" -> ApiJson.verification(row)))
              }
        }
      }

    // ---------------------------------------------------------------- matrix

    case req @ GET -> Root / "api" / "matrix" =>
      withSession(req) { _ =>
        val providerId = req.uri.query.params.get("providerId").flatMap(Validation.parseUuid)
        withConnection { conn =>
          providerId.flatMap(id => ServiceRepository.find(conn, id)) match
            case Some(provider) => Some(Matrix.build(conn, Some(provider)))
            case None           => None
        }.flatMap {
          case None => HttpSupport.errorJson(Status.NotFound, "not_found", "No provider service with that id.")
          case Some(data) => HttpSupport.json(Status.Ok, ApiJson.matrix(data))
        }
      }

    // --------------------------------------------------------- can-i-deploy

    case req @ GET -> Root / "api" / "can-i-deploy" =>
      withSession(req) { _ =>
        val params = req.uri.query.params
        val serviceId = params.get("serviceId").flatMap(Validation.parseUuid)
        val environmentId = params.get("environmentId").flatMap(Validation.parseUuid)
        (serviceId, environmentId) match
          case (Some(sid), Some(eid)) =>
            withConnection { conn =>
              for
                service <- ServiceRepository.find(conn, sid)
                environment <- EnvironmentRepository.find(conn, eid)
              yield (service, environment)
            }.flatMap {
              case None =>
                HttpSupport.errorJson(
                  Status.UnprocessableEntity,
                  "validation_failed",
                  "Check the highlighted fields.",
                  Map("serviceId" -> "Choose a valid service.", "environmentId" -> "Choose a valid environment.")
                )
              case Some((service, environment)) =>
                val requested = params.get("version").map(_.trim).filter(_.nonEmpty)
                val version = requested.orElse(
                  db.withConnection(conn => DeploymentRepository.latestForServiceEnvironment(conn, service.id, environment.id)).map(_.version)
                )
                version match
                  case None =>
                    HttpSupport.errorJson(
                      Status.UnprocessableEntity,
                      "validation_failed",
                      "A version is required.",
                      Map("version" -> "Provide the version to check, or deploy the service first.")
                    )
                  case Some(value) =>
                    if value.length > 80 || !value.forall(ch => ch.isLetterOrDigit || " ._+-".contains(ch)) then
                      HttpSupport.errorJson(
                        Status.UnprocessableEntity,
                        "validation_failed",
                        "A version is required.",
                        Map("version" -> "Use 1-80 characters: letters, numbers, dots, dashes, plus signs or underscores.")
                      )
                    else
                      withConnection(conn => CanIDeploy.evaluate(conn, service, environment, value)).flatMap { result =>
                        HttpSupport.json(Status.Ok, ApiJson.canIDeploy(result))
                      }
            }
          case _ =>
            HttpSupport.errorJson(
              Status.UnprocessableEntity,
              "validation_failed",
              "serviceId and environmentId are required.",
              Map("serviceId" -> "serviceId is required.", "environmentId" -> "environmentId is required.")
            )
      }

    // ------------------------------------------------------------- dashboard

    case req @ GET -> Root / "api" / "dashboard" =>
      withSession(req) { _ =>
        val serviceId = req.uri.query.params.get("serviceId").flatMap(Validation.parseUuid)
        withConnection(conn => Dashboard.load(conn, serviceId)).flatMap { data =>
          HttpSupport.json(Status.Ok, ApiJson.dashboard(data))
        }
      }

    // ------------------------------------------------- method-not-allowed

    case req if req.uri.path.renderString.startsWith("/api") =>
      if ApiRoutes.isKnownApiPath(req.uri.path.renderString) then
        HttpSupport.errorJson(Status.MethodNotAllowed, "method_not_allowed", s"${req.method.name} is not supported on this path.")
      else HttpSupport.errorJson(Status.NotFound, "not_found", "No API route matches that path.")
  }

  // ------------------------------------------------------------------ helpers

  private def withSession(req: Request[IO])(handler: AuthedSession => IO[Response[IO]]): IO[Response[IO]] =
    HttpSupport.sessionToken(req) match
      case None => HttpSupport.errorJson(Status.Unauthorized, "unauthorized", "Authentication required.")
      case Some(token) =>
        auth.authenticate(token).flatMap {
          case Some(session) => handler(session)
          case None          => HttpSupport.errorJson(Status.Unauthorized, "unauthorized", "Authentication required.")
        }

  private def withJson[A: Decoder](req: Request[IO])(handler: A => IO[Response[IO]]): IO[Response[IO]] =
    req.as[Json].attempt.flatMap {
      case Left(_) =>
        HttpSupport.errorJson(
          Status.UnprocessableEntity,
          "validation_failed",
          "Request body must be a JSON object.",
          Map("body" -> "Send a JSON object body with Content-Type: application/json.")
        )
      case Right(json) =>
        json.as[A] match
          case Left(failure) =>
            HttpSupport.errorJson(
              Status.UnprocessableEntity,
              "validation_failed",
              "Request body is invalid.",
              Map("body" -> failure.message)
            )
          case Right(value) => handler(value)
    }

  private def withConnection[A](f: java.sql.Connection => A): IO[A] = IO.blocking(db.withConnection(f))

  private def serviceNotFound: IO[Response[IO]] =
    HttpSupport.errorJson(Status.NotFound, "not_found", "No service with that id.")

  private def createService(input: ServiceInput): IO[Either[IO[Response[IO]], ServiceRow]] =
    IO.blocking(db.transaction { conn =>
      ServiceRepository.findByName(conn, input.name) match
        case Some(_) => Left(())
        case None =>
          val now = Instant.now()
          val row = ServiceRow(UUID.randomUUID(), input.name, input.role, input.repoUrl, input.description, now, now)
          ServiceRepository.create(conn, row)
          Right(row)
    }).flatMap {
      case Left(_) =>
        IO.pure(
          Left(
            HttpSupport.errorJson(
              Status.Conflict,
              "conflict",
              "A service with that name already exists.",
              Map("name" -> "A service with that name already exists.")
            )
          )
        )
      case Right(row) => IO.pure(Right(row))
    }

  private def deleteService(id: UUID): IO[Either[IO[Response[IO]], Unit]] =
    IO.blocking(db.transaction { conn =>
      ServiceRepository.find(conn, id) match
        case None => Left(Nil)
        case Some(_) =>
          val references = ServiceRepository.references(conn, id)
          if references.nonEmpty then Left(references)
          else
            ServiceRepository.delete(conn, id)
            Right(())
    }).flatMap {
      case Right(()) => IO.pure(Right(()))
      case Left(Nil) => IO.pure(Left(serviceNotFound))
      case Left(references) =>
        IO.pure(
          Left(
            HttpSupport.errorJson(
              Status.Conflict,
              "conflict",
              s"Service is referenced by ${references.mkString(" and ")} and cannot be deleted.",
              Map("service" -> s"Remove the ${references.mkString(" and ")} first.")
            )
          )
        )
    }

  private def publishPact(input: PactInput): IO[Either[IO[Response[IO]], PactRow]] =
    IO.blocking(db.transaction { conn =>
      (ServiceRepository.find(conn, input.consumerId), ServiceRepository.find(conn, input.providerId)) match
        case (None, _) => Left(("consumerServiceId", "Choose an existing consumer service."))
        case (_, None) => Left(("providerServiceId", "Choose an existing provider service."))
        case (Some(consumer), Some(provider)) =>
          if !consumer.role.consumes then
            Left(("consumerServiceId", s"${consumer.name} has the provider role only; consumers need the consumer or both role."))
          else if !provider.role.provides then
            Left(("providerServiceId", s"${provider.name} has the consumer role only; providers need the provider or both role."))
          else
            val pact = PactRow(
              id = UUID.randomUUID(),
              consumerServiceId = consumer.id,
              providerServiceId = provider.id,
              consumerVersion = input.consumerVersion,
              contentHash = Seed.sha256(input.content),
              contentJson = input.content,
              createdAt = Instant.now()
            )
            PactRepository.insert(conn, pact)
            Right(pact)
    }).flatMap {
      case Right(pact) => IO.pure(Right(pact))
      case Left((field, message)) =>
        IO.pure(Left(HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the highlighted fields.", Map(field -> message))))
    }

  private def recordVerification(input: VerificationInput): IO[Either[IO[Response[IO]], VerificationRow]] =
    IO.blocking(db.transaction { conn =>
      PactRepository.find(conn, input.pactId) match
        case None => Left(("pactId", "Choose an existing pact."))
        case Some(pact) =>
          ServiceRepository.find(conn, pact.providerServiceId) match
            case None => Left(("pactId", "The pact provider no longer exists."))
            case Some(provider) =>
              if !provider.role.provides then
                Left(("pactId", s"${provider.name} has the consumer role only, so it cannot record verifications."))
              else
                val row = VerificationRow(
                  id = UUID.randomUUID(),
                  pactId = pact.id,
                  providerVersion = input.providerVersion,
                  success = input.success,
                  testResults = input.testResults,
                  createdAt = Instant.now()
                )
                VerificationRepository.insert(conn, row)
                Right(row)
    }).flatMap {
      case Right(row) => IO.pure(Right(row))
      case Left((field, message)) =>
        IO.pure(Left(HttpSupport.errorJson(Status.UnprocessableEntity, "validation_failed", "Check the highlighted fields.", Map(field -> message))))
    }

object ApiRoutes:

  private val fixedPaths: Set[String] = Set(
    "/api/health",
    "/api/auth/login",
    "/api/auth/logout",
    "/api/auth/me",
    "/api/services",
    "/api/environments",
    "/api/deployments",
    "/api/pacts",
    "/api/verifications",
    "/api/matrix",
    "/api/can-i-deploy",
    "/api/dashboard"
  )

  /** Distinguishes "wrong method on a real route" (405) from an unknown path (404). */
  def isKnownApiPath(path: String): Boolean =
    val normalized = if path.endsWith("/") && path.length > 1 then path.dropRight(1) else path
    if fixedPaths.contains(normalized) then true
    else
      val segments = normalized.stripPrefix("/").split("/").toList
      segments match
        case "api" :: "services" :: _ :: Nil                 => isUuid(segments(2))
        case "api" :: "services" :: _ :: ("integrations" | "deployments") :: Nil => isUuid(segments(2))
        case "api" :: "pacts" :: _ :: Nil                    => isUuid(segments(2))
        case _                                               => false

  private def isUuid(value: String): Boolean = Validation.parseUuid(value).isDefined
