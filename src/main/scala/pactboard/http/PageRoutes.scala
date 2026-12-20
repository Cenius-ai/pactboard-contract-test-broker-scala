package pactboard.http

import java.time.Instant
import java.util.UUID

import cats.effect.IO
import org.http4s.*
import org.http4s.dsl.io.*

import pactboard.AppConfig
import pactboard.auth.{AuthedSession, AuthService, LoginOutcome}
import pactboard.db.{Db, Seed}
import pactboard.domain.*
import pactboard.logic.{CanIDeploy, Dashboard, Integrations, Matrix}
import pactboard.repo.*
import pactboard.ui.NavItem
import pactboard.ui.pages.*

/** Server-rendered HTML routes plus the form posts that back them. */
final class PageRoutes(db: Db, auth: AuthService, config: AppConfig):

  def routes: HttpRoutes[IO] = HttpRoutes.of[IO] {

    case req @ GET -> Root =>
      HttpSupport.sessionToken(req) match
        case Some(token) => auth.authenticate(token).flatMap {
            case Some(_) => HttpSupport.redirect("/dashboard")
            case None    => HttpSupport.redirect("/login")
          }
        case None => HttpSupport.redirect("/login")

    case GET -> Root / "health" => HttpSupport.htmlString(Status.Ok, "ok")
    case GET -> Root / "healthz" => HttpSupport.htmlString(Status.Ok, "ok")

    case req @ GET -> Root / "login" =>
      HttpSupport.sessionToken(req) match
        case Some(token) =>
          auth.authenticate(token).flatMap {
            case Some(_) =>
              val next = HttpSupport.safeNextPath(req.uri.query.params.get("next")).getOrElse("/dashboard")
              HttpSupport.redirect(next)
            case None => renderLogin(req, "", Map.empty, None)
          }
        case None => renderLogin(req, "", Map.empty, None)

    case req @ POST -> Root / "login" =>
      HttpSupport.formData(req).flatMap { form =>
        val email = form.getOrElse("email", "")
        val password = form.getOrElse("password", "")
        val next = HttpSupport.safeNextPath(form.get("next").orElse(req.uri.query.params.get("next")))
        Validation.login(email, password) match
          case Left(errors) =>
            HttpSupport.html(Status.UnprocessableEntity, LoginPage.render(next, email, errors, None))
          case Right(input) =>
            auth.login(input.email, input.password).flatMap {
              case LoginOutcome.InvalidCredentials =>
                HttpSupport.html(
                  Status.Unauthorized,
                  LoginPage.render(next, email, Map.empty, Some("Email or password is incorrect."))
                )
              case LoginOutcome.Throttled(seconds) =>
                val minutes = math.max(1L, seconds / 60L)
                HttpSupport.html(
                  Status.TooManyRequests,
                  LoginPage.render(
                    next,
                    email,
                    Map.empty,
                    Some(s"Too many sign-in attempts. Try again in $minutes minutes.")
                  )
                )
              case LoginOutcome.Success(_, token) =>
                HttpSupport.redirect(
                  next.getOrElse("/dashboard"),
                  List(HttpSupport.sessionCookie(token, config.sessionTtlHours, config.cookieSecure))
                )
            }
      }

    case req @ POST -> Root / "logout" =>
      val cleared = List(HttpSupport.clearedSessionCookie)
      HttpSupport.sessionToken(req) match
        case Some(token) => auth.logout(token) *> HttpSupport.redirect("/login", cleared)
        case None        => HttpSupport.redirect("/login", cleared)

    // ------------------------------------------------------------- dashboard

    case req @ GET -> Root / "dashboard" =>
      withPage(req) { (session, query) =>
        val serviceId = query.get("serviceId").flatMap(Validation.parseUuid)
        withConnection(conn => Dashboard.load(conn, serviceId)).flatMap { data =>
          HttpSupport.html(Status.Ok, DashboardPage.render(session, query, data))
        }
      }

    // -------------------------------------------------------------- services

    case req @ GET -> Root / "services" =>
      withPage(req) { (session, query) =>
        withConnection(ServiceRepository.summaries).flatMap { services =>
          HttpSupport.html(Status.Ok, ServiceListPage.render(session, query, services))
        }
      }

    case req @ GET -> Root / "services" / "new" =>
      withPage(req) { (session, _) =>
        HttpSupport.html(Status.Ok, ServiceFormPage.render(session, None, ServiceFormValues(), Map.empty))
      }

    case req @ POST -> Root / "services" =>
      withForm(req) { (session, form) =>
        Validation.service(formString(form, "name"), formString(form, "role"), formString(form, "repoUrl"), formString(form, "description")) match
          case Left(errors) =>
            HttpSupport.html(
              Status.UnprocessableEntity,
              ServiceFormPage.render(session, None, serviceValues(form), errors)
            )
          case Right(input) =>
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
                HttpSupport.html(
                  Status.Conflict,
                  ServiceFormPage.render(session, None, serviceValues(form), Map("name" -> "A service with that name already exists."))
                )
              case Right(row) => HttpSupport.redirect(s"/services/${row.id}?notice=service-created")
            }
        }

    case req @ GET -> Root / "services" / UUIDVar(id) =>
      withPage(req) { (session, query) =>
        renderServiceDetail(session, query, id, ServiceDeployValues(), Map.empty, Status.Ok)
      }

    case req @ GET -> Root / "services" / UUIDVar(id) / "edit" =>
      withPage(req) { (session, _) =>
        withConnection(conn => ServiceRepository.find(conn, id)).flatMap {
          case None        => notFound(session, s"/services/$id/edit")
          case Some(service) => HttpSupport.html(Status.Ok, ServiceFormPage.render(session, Some(service), ServiceFormValues.from(service), Map.empty))
        }
      }

    case req @ POST -> Root / "services" / UUIDVar(id) / "update" =>
      withForm(req) { (session, form) =>
        withConnection(conn => ServiceRepository.find(conn, id)).flatMap {
          case None => notFound(session, s"/services/$id/edit")
          case Some(existing) =>
            Validation.service(formString(form, "name"), formString(form, "role"), formString(form, "repoUrl"), formString(form, "description")) match
              case Left(errors) =>
                HttpSupport.html(Status.UnprocessableEntity, ServiceFormPage.render(session, Some(existing), serviceValues(form), errors))
              case Right(input) =>
                IO.blocking(db.transaction { conn =>
                  ServiceRepository.findByName(conn, input.name) match
                    case Some(other) if other.id != id => Left("duplicate")
                    case _ =>
                      ServiceRepository.update(conn, id, input.name, input.role, input.repoUrl, input.description, Instant.now())
                      Right(())
                }).flatMap {
                  case Left(_) =>
                    HttpSupport.html(
                      Status.Conflict,
                      ServiceFormPage.render(session, Some(existing), serviceValues(form), Map("name" -> "A service with that name already exists."))
                    )
                  case Right(_) => HttpSupport.redirect(s"/services/$id?notice=service-updated")
                }
        }
      }

    case req @ POST -> Root / "services" / UUIDVar(id) / "delete" =>
      withForm(req) { (session, _) =>
        IO.blocking(db.transaction { conn =>
          ServiceRepository.find(conn, id) match
            case None => Some(Nil)
            case Some(_) =>
              val references = ServiceRepository.references(conn, id)
              if references.nonEmpty then Some(references)
              else
                ServiceRepository.delete(conn, id)
                None
        }).flatMap {
          case None => HttpSupport.redirect("/services?notice=service-deleted")
          case Some(Nil) => notFound(session, s"/services/$id")
          case Some(references) =>
            renderServiceDetail(
              session,
              Map("notice" -> "blocked"),
              id,
              ServiceDeployValues(),
              Map.empty,
              Status.Conflict,
              blockedNotice = Some(
                s"That service is referenced by ${references.mkString(" and ")}. Remove those records before deleting it."
              )
            )
        }
      }

    case req @ POST -> Root / "services" / UUIDVar(id) / "deployments" =>
      withForm(req) { (session, form) =>
        Validation.deployment(id.toString, formString(form, "environmentId"), formString(form, "version")) match
          case Left(errors) =>
            renderServiceDetail(
              session,
              Map.empty,
              id,
              ServiceDeployValues(formString(form, "version"), formString(form, "environmentId")),
              errors,
              Status.UnprocessableEntity
            )
          case Right(input) =>
            IO.blocking(db.transaction { conn =>
              (ServiceRepository.find(conn, id), EnvironmentRepository.find(conn, input.environmentId)) match
                case (None, _) => false
                case (_, None) => false
                case (Some(_), Some(_)) =>
                  val now = Instant.now()
                  DeploymentRepository.insert(conn, DeploymentRow(UUID.randomUUID(), id, input.environmentId, input.version, now, now))
                  true
            }).flatMap {
              case true  => HttpSupport.redirect(s"/services/$id?notice=deployment-recorded")
              case false => notFound(session, s"/services/$id")
            }
        }

    // ----------------------------------------------------------------- pacts

    case req @ GET -> Root / "pacts" =>
      withPage(req) { (session, query) =>
        val consumerId = query.get("consumerId").flatMap(Validation.parseUuid)
        val providerId = query.get("providerId").flatMap(Validation.parseUuid)
        IO.blocking(db.withConnection { conn =>
          (ServiceRepository.list(conn), PactRepository.summaries(conn, consumerId, providerId))
        }).flatMap { case (services, pacts) =>
          HttpSupport.html(
            Status.Ok,
            PactListPage.render(session, query, pacts, services, query.getOrElse("consumerId", ""), query.getOrElse("providerId", ""))
          )
        }
      }

    case req @ GET -> Root / "pacts" / "new" =>
      withPage(req) { (session, _) =>
        withConnection(ServiceRepository.list).flatMap { services =>
          HttpSupport.html(Status.Ok, PactPublishPage.render(session, services, PactFormValues.blank, Map.empty))
        }
      }

    case req @ POST -> Root / "pacts" =>
      withForm(req) { (session, form) =>
        val values = PactFormValues(
          consumerServiceId = formString(form, "consumerServiceId"),
          providerServiceId = formString(form, "providerServiceId"),
          consumerVersion = formString(form, "consumerVersion"),
          contentJson = formString(form, "contentJson")
        )
        Validation.pact(values.consumerServiceId, values.providerServiceId, values.consumerVersion, values.contentJson) match
          case Left(errors) =>
            withConnection(ServiceRepository.list).flatMap { services =>
              HttpSupport.html(Status.UnprocessableEntity, PactPublishPage.render(session, services, values, errors))
            }
          case Right(input) =>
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
                      UUID.randomUUID(),
                      consumer.id,
                      provider.id,
                      input.consumerVersion,
                      Seed.sha256(input.content),
                      input.content,
                      Instant.now()
                    )
                    PactRepository.insert(conn, pact)
                    Right(pact)
            }).flatMap {
              case Right(pact) => HttpSupport.redirect(s"/pacts/${pact.id}?notice=pact-published")
              case Left((field, message)) =>
                withConnection(ServiceRepository.list).flatMap { services =>
                  HttpSupport.html(Status.UnprocessableEntity, PactPublishPage.render(session, services, values, Map(field -> message)))
                }
            }
        }

    case req @ GET -> Root / "pacts" / UUIDVar(id) =>
      withPage(req) { (session, query) =>
        IO.blocking(db.withConnection { conn =>
          PactRepository.find(conn, id).map(pact => (pact, PactRepository.activeIds(conn).contains(pact.id), VerificationRepository.listForPact(conn, id)))
        }).flatMap {
          case None => notFound(session, s"/pacts/$id")
          case Some((pact, active, verifications)) =>
            IO.blocking(db.withConnection { conn =>
              (
                ServiceRepository.find(conn, pact.consumerServiceId).map(_.name).getOrElse("unknown consumer"),
                ServiceRepository.find(conn, pact.providerServiceId).map(_.name).getOrElse("unknown provider")
              )
            }).flatMap { case (consumerName, providerName) =>
              val summary = PactSummary(pact, consumerName, providerName, active, verifications.size, verifications.headOption)
              HttpSupport.html(Status.Ok, PactDetailPage.render(session, query, summary, verifications))
            }
        }
      }

    // --------------------------------------------------------- verifications

    case req @ GET -> Root / "verifications" / "new" =>
      withPage(req) { (session, query) =>
        renderVerificationForm(
          session,
          query,
          VerificationFormValues(pactId = query.getOrElse("pactId", "")),
          Map.empty,
          Status.Ok
        )
      }

    case req @ POST -> Root / "verifications" =>
      withForm(req) { (session, form) =>
        val values = VerificationFormValues(
          pactId = formString(form, "pactId"),
          providerVersion = formString(form, "providerVersion"),
          success = formString(form, "success"),
          testResults = formString(form, "testResults")
        )
        Validation.verification(values.pactId, values.providerVersion, values.success, values.testResults) match
          case Left(errors) => renderVerificationForm(session, Map.empty, values, errors, Status.UnprocessableEntity)
          case Right(input) =>
            IO.blocking(db.transaction { conn =>
              PactRepository.find(conn, input.pactId) match
                case None => Left(("pactId", "Choose an existing pact."))
                case Some(pact) =>
                  ServiceRepository.find(conn, pact.providerServiceId) match
                    case None => Left(("pactId", "The pact provider no longer exists."))
                    case Some(provider) =>
                      if !provider.role.provides then Left(("pactId", s"${provider.name} has the consumer role only, so it cannot record verifications."))
                      else
                        VerificationRepository.insert(
                          conn,
                          VerificationRow(UUID.randomUUID(), pact.id, input.providerVersion, input.success, input.testResults, Instant.now())
                        )
                        Right(pact)
            }).flatMap {
              case Right(pact) => HttpSupport.redirect(s"/pacts/${pact.id}?notice=verification-recorded")
              case Left((field, message)) =>
                renderVerificationForm(session, Map.empty, values, Map(field -> message), Status.UnprocessableEntity)
            }
        }

    // ---------------------------------------------------------------- matrix

    case req @ GET -> Root / "matrix" =>
      withPage(req) { (session, query) =>
        val providerId = query.get("providerId").flatMap(Validation.parseUuid)
        IO.blocking(db.withConnection { conn =>
          val services = ServiceRepository.list(conn)
          val providers = services.filter(_.role.provides)
          val pactCounts = PactRepository.activePacts(conn).groupBy(_.providerServiceId).view.mapValues(_.size).toMap
          val busiestProvider = providers.sortBy(service => (-pactCounts.getOrElse(service.id, 0), service.name)).headOption
          val provider = providerId.flatMap(id => services.find(_.id == id)).orElse(busiestProvider.orElse(services.headOption))
          (Matrix.build(conn, provider), providers)
        }).flatMap { case (data, providers) =>
          HttpSupport.html(Status.Ok, MatrixPage.render(session, query, data, providers))
        }
      }

    // ---------------------------------------------------------- can-i-deploy

    case req @ GET -> Root / "can-i-deploy" =>
      withPage(req) { (session, query) =>
        val serviceId = query.get("serviceId").flatMap(Validation.parseUuid)
        val environmentId = query.get("environmentId").flatMap(Validation.parseUuid)
        IO.blocking(db.withConnection { conn =>
          val services = ServiceRepository.list(conn)
          val environments = EnvironmentRepository.list(conn)
          val service = serviceId.flatMap(id => services.find(_.id == id)).orElse(services.headOption)
          val environment = environmentId.flatMap(id => environments.find(_.id == id))
          val latestVersion = for
            svc <- service
            env <- environment
            deployment <- DeploymentRepository.latestForServiceEnvironment(conn, svc.id, env.id)
          yield deployment.version
          (services, environments, service, environment, latestVersion)
        }).flatMap { case (services, environments, service, environment, latestVersion) =>
          val requestedVersion = query.get("version").map(_.trim).filter(_.nonEmpty)
          val version = requestedVersion.orElse(latestVersion).getOrElse("")
          val errors =
            if requestedVersion.exists(value => !isVersionLike(value)) then
              Map("version" -> "Use 1-80 characters: letters, numbers, dots, dashes, plus signs or underscores.")
            else Map.empty[String, String]
          val result =
            (service, environment) match
              case (Some(svc), Some(env)) if requestedVersion.isDefined && errors.isEmpty =>
                Some(db.withConnection(conn => CanIDeploy.evaluate(conn, svc, env, requestedVersion.get)))
              case _ => None
          HttpSupport.html(
            Status.Ok,
            CanIDeployPage.render(session, query, services, environments, service, environment, version, result, errors)
          )
        }
      }

    // ----------------------------------------------------------- environments

    case req @ GET -> Root / "environments" =>
      withPage(req) { (session, query) =>
        IO.blocking(db.withConnection { conn =>
          val environments = EnvironmentRepository.list(conn)
          val counts = DeploymentRepository.distinctServiceCounts(conn)
          val latest = environments.flatMap { environment =>
            DeploymentRepository
              .listForEnvironment(conn, environment.id)
              .headOption
              .map { case (deployment, serviceName) => (environment, deployment, serviceName) }
          }
          (environments, counts, latest)
        }).flatMap { case (environments, counts, latest) =>
          HttpSupport.html(Status.Ok, EnvironmentPage.render(session, query, environments, counts, latest))
        }
      }

    // ------------------------------------------------------------------- 404

    case req @ GET -> _ =>
      withPage(req) { (session, _) => notFound(session, req.uri.path.renderString) }

    case req => withPage(req) { (session, _) => notFound(session, req.uri.path.renderString) }
  }

  // ------------------------------------------------------------------ helpers

  private def formString(form: Map[String, String], key: String): String =
    form.getOrElse(key, "")

  private def serviceValues(form: Map[String, String]): ServiceFormValues =
    ServiceFormValues(
      formString(form, "name"),
      if formString(form, "role").nonEmpty then formString(form, "role") else "both",
      formString(form, "repoUrl"),
      formString(form, "description")
    )

  private def isVersionLike(value: String): Boolean =
    value.nonEmpty && value.length <= 80 && value.forall(ch => ch.isLetterOrDigit || " ._+-".contains(ch))

  private def withConnection[A](f: java.sql.Connection => A): IO[A] = IO.blocking(db.withConnection(f))

  private def renderLogin(req: Request[IO], email: String, errors: Map[String, String], generic: Option[String]): IO[Response[IO]] =
    HttpSupport.html(
      if errors.isEmpty && generic.isEmpty then Status.Ok else Status.UnprocessableEntity,
      LoginPage.render(HttpSupport.safeNextPath(req.uri.query.params.get("next")), email, errors, generic)
    )

  private def loginRedirect(req: Request[IO]): IO[Response[IO]] =
    val target = req.uri.path.renderString + req.uri.query.renderString
    HttpSupport.redirect(s"/login?next=${HttpSupport.encodeQuery(target)}")

  private def notFound(session: AuthedSession, path: String): IO[Response[IO]] =
    HttpSupport.html(Status.NotFound, ErrorPage.notFound(session, path))

  private def withPage(req: Request[IO])(
      handler: (AuthedSession, Map[String, String]) => IO[Response[IO]]
  ): IO[Response[IO]] =
    HttpSupport.sessionToken(req) match
      case None => loginRedirect(req)
      case Some(token) =>
        auth.authenticate(token).flatMap {
          case None          => loginRedirect(req)
          case Some(session) => handler(session, req.uri.query.params)
        }

  private def withForm(req: Request[IO])(
      handler: (AuthedSession, Map[String, String]) => IO[Response[IO]]
  ): IO[Response[IO]] =
    withPage(req) { (session, _) =>
      HttpSupport.formData(req).flatMap { form =>
        if auth.csrfValid(session, formString(form, "_csrf")) then handler(session, form)
        else
          HttpSupport.html(
            Status.Forbidden,
            ForbiddenPage.render(session, "The form session expired. Reload the page and try again.")
          )
      }
    }

  private def renderServiceDetail(
      session: AuthedSession,
      query: Map[String, String],
      serviceId: UUID,
      deployValues: ServiceDeployValues,
      deployErrors: Map[String, String],
      status: Status,
      blockedNotice: Option[String] = None
  ): IO[Response[IO]] =
    IO.blocking(db.withConnection { conn =>
      ServiceRepository.find(conn, serviceId).map { service =>
        val summary = ServiceRepository.summaries(conn).find(_.service.id == serviceId).getOrElse(ServiceSummary(service, 0, 0, 0))
        val deployments = DeploymentRepository.listForService(conn, serviceId)
        val integrations = Integrations.forService(conn, service)
        val environments = EnvironmentRepository.list(conn)
        (service, summary, deployments, integrations, environments)
      }
    }).flatMap {
      case None => notFound(session, s"/services/$serviceId")
      case Some((service, summary, deployments, integrations, environments)) =>
        val mergedQuery = blockedNotice match
          case Some(message) => query + ("blocked" -> message)
          case None          => query
        HttpSupport.html(
          status,
          ServiceDetailPage.render(
            session,
            mergedQuery,
            service,
            summary,
            deployments,
            integrations,
            environments,
            deployValues,
            deployErrors
          )
        )
    }

  private def renderVerificationForm(
      session: AuthedSession,
      query: Map[String, String],
      values: VerificationFormValues,
      errors: Map[String, String],
      status: Status
  ): IO[Response[IO]] =
    IO.blocking(db.withConnection { conn =>
      val services = ServiceRepository.list(conn)
      val roleById = services.map(service => service.id -> service.role).toMap
      val pacts = PactRepository.summaries(conn, None, None).filter(summary => roleById.get(summary.pact.providerServiceId).exists(_.provides))
      val summaryByPact = PactRepository.summaries(conn, None, None).map(summary => summary.pact.id -> summary).toMap
      val recent = VerificationRepository.recent(conn, 6).flatMap(verification => summaryByPact.get(verification.pactId).map(summary => verification -> summary))
      (pacts, recent)
    }).flatMap { case (pacts, recent) =>
      HttpSupport.html(status, VerificationFormPage.render(session, query, pacts, values, errors, recent))
    }
