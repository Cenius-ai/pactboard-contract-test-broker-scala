package pactboard.ui.pages

import scalatags.Text.all.*
import scalatags.Text.Frag

import pactboard.auth.AuthedSession
import pactboard.domain.*
import pactboard.ui.{Components, Layout, NavItem}
import pactboard.ui.Components.{emptyFrag, icon, Icon}
import pactboard.ui.Html.section
import pactboard.util.Format

object CanIDeployPage:

  def render(
      session: AuthedSession,
      query: Map[String, String],
      services: List[ServiceRow],
      environments: List[EnvironmentRow],
      selectedService: Option[ServiceRow],
      selectedEnvironment: Option[EnvironmentRow],
      version: String,
      result: Option[CanIDeployResult],
      errors: Map[String, String]
  ): Frag =
    val formBlock =
      form(attr("method") := "get", attr("action") := "/can-i-deploy", cls := "form form--check")(
        Components.selectField(
          "serviceId",
          "Service",
          PageSupport.serviceOptions(services),
          selectedValue = selectedService.map(_.id.toString).getOrElse(""),
          error = errors.get("serviceId"),
          placeholderText = Some("Choose a service")
        ),
        Components.selectField(
          "environmentId",
          "Environment",
          PageSupport.environmentOptions(environments),
          selectedValue = selectedEnvironment.map(_.id.toString).getOrElse(""),
          error = errors.get("environmentId"),
          placeholderText = Some("Choose an environment"),
          hint = Some("Environments are listed in deployment order.")
        ),
        Components.textField(
          "version",
          "Version",
          value = version,
          error = errors.get("version"),
          placeholderText = "2.1.0",
          hint = Some("Prefilled from the latest deployment when a service and environment are chosen."),
          autocompleteToken = Some("off")
        ),
        div(cls := "form__actions")(
          Components.submitButton("Check deployment", "Checking…")
        )
      )

    Layout.app(
      session,
      NavItem.CanIDeploy,
      "Can-I-Deploy",
      "Can-I-Deploy",
      lede = span("Role-aware check: consumers need verified deployed providers, providers need verified deployed consumers."),
      eyebrow = "Release gate",
      actions = selectedService.fold(emptyFrag) { service =>
        a(cls := "btn btn--ghost btn--sm", href := s"/services/${service.id}")(icon(Icon.Services, 16), "Service detail")
      }
    )(
      Components.noticeBanner(query),
      if services.isEmpty then
        Components.empty("No services to check", "Register a service and record its deployments before running a release check.", Some(("/services/new", "Add a service")))
      else
        div(cls := "stack")(
          Components.card("Check a version", Some("The verdict is computed on demand from current deployments and verifications."))(formBlock),
          result match
            case None =>
              Components.card("Verdict")(
                Components.empty(
                  "No verdict yet",
                  "Choose a service, environment and version, then run the check. Blocking reasons list exactly which verification is missing.",
                  None
                )
              )
            case Some(check) => verdictPanel(check)
        )
    )

  private def verdictPanel(check: CanIDeployResult): Frag =
    val kind = if check.allowed then "allowed" else "blocked"
    section(cls := s"verdict-panel verdict-panel--$kind", attr("aria-live") := "polite")(
      header(cls := "verdict-panel__head")(
        div(cls := "verdict-panel__title")(
          span(cls := "verdict-panel__env")(s"${check.environmentName} · ${check.version}"),
          h2(cls := "verdict-panel__verdict")(
            icon(if check.allowed then Icon.Check else Icon.Alert, 20),
            if check.allowed then "Allowed to deploy" else "Blocked"
          ),
          p(cls := "verdict-panel__sub")(
            if check.allowed then s"${check.serviceName} ${check.version} satisfies every contract rule for ${check.environmentName}."
            else s"${check.blockingReasons.size} blocking ${if check.blockingReasons.size == 1 then "reason" else "reasons"} for ${check.serviceName} ${check.version}."
          )
        ),
        Components.pill(if check.allowed then "pass" else "fail", if check.allowed then "Pass" else "Fail", Some(if check.allowed then "●" else "✕"))
      ),
      div(cls := "verdict-panel__body")(
        div(cls := "verdict-panel__section")(
          h3(cls := "verdict-panel__heading")("Blocking reasons"),
          if check.blockingReasons.isEmpty then p(cls := "muted")("Nothing blocks this deployment.")
          else Components.railList(check.blockingReasons.map(text => span(text)), icon(Icon.Alert, 14))
        ),
        div(cls := "verdict-panel__section")(
          h3(cls := "verdict-panel__heading")("Passing evidence"),
          if check.passingNotes.isEmpty then p(cls := "muted")("No passing evidence recorded.")
          else Components.railList(check.passingNotes.map(text => span(text)), icon(Icon.Check, 14))
        )
      ),
      div(cls := "verdict-panel__body")(
        div(cls := "verdict-panel__section verdict-panel__section--wide")(
          h3(cls := "verdict-panel__heading")("Considered verifications"),
          if check.verificationIds.isEmpty then p(cls := "muted")("No verification ids were used for this verdict.")
          else
            div(cls := "chips")(
              check.verificationIds.map(id => code(cls := "chip chip--mono")(id.toString.take(8)))*
            )
        )
      ),
      div(cls := "verdict-panel__table")(
        Components.dataTable(
          Seq[Frag](span("Direction"), span("Counterpart"), span("Version"), span("Outcome"), span("Verification")),
          check.checks.map { item =>
            tr(
              td(span(cls := "badge badge--env")(if item.direction == "consumer" then "Consumes" else "Provides")),
              td(item.counterpartName),
              td(cls := "mono")(item.counterpartVersion.getOrElse("—")),
              td(
                if item.passed then Components.pill("pass", "Passed", Some("●"))
                else Components.pill("fail", "Blocked", Some("✕"))
              ),
              td(cls := "mono muted")(item.verificationId.map(_.toString.take(8)).getOrElse("—"))
            )
          },
          modifier = "table--compact"
        )
      )
    )

object EnvironmentPage:

  def render(
      session: AuthedSession,
      query: Map[String, String],
      environments: List[EnvironmentRow],
      serviceCounts: Map[java.util.UUID, Int],
      latestDeployments: List[(EnvironmentRow, DeploymentRow, String)]
  ): Frag =
    val latestByEnvironment = latestDeployments.map { case (environment, deployment, serviceName) => environment.id -> (deployment, serviceName) }.toMap

    Layout.app(
      session,
      NavItem.Environments,
      "Environments",
      "Environments",
      lede = span("Fixed deployment stages, always ordered by display order. Every selector and verdict list follows the same order."),
      eyebrow = "Deployment stages",
      actions = a(cls := "btn btn--ghost btn--sm", href := "/can-i-deploy")(icon(Icon.Rocket, 16), "Check can-i-deploy")
    )(
      Components.noticeBanner(query),
      if environments.isEmpty then
        Components.empty("No environments configured", "The seed step creates dev, staging, canary and production.", None)
      else
        div(cls := "stack")(
          Components.dataTable(
            Seq[Frag](
              span(cls := "num")("Order"),
              span("Environment"),
              span(cls := "num")("Services deployed"),
              span("Most recent deployment")
            ),
            environments.map { environment =>
              val latest = latestByEnvironment.get(environment.id)
              tr(
                td(cls := "num mono")(environment.displayOrder.toString),
                td(span(cls := "badge badge--env")(environment.name)),
                td(cls := "num")(serviceCounts.getOrElse(environment.id, 0).toString),
                td(
                  latest match
                    case Some((deployment, serviceName)) =>
                      span(
                        Components.serviceLink(deployment.serviceId, serviceName),
                        span(" "),
                        span(cls := "mono")(deployment.version),
                        span(" · "),
                        Components.timeCell(deployment.deployedAt)
                      )
                    case None => span(cls := "muted")("No deployments recorded")
                )
              )
            }
          ),
          p(cls := "muted page-note")("Environments are seeded for this MVP; ordering is stored as display_order and cannot be edited in the UI.")
        )
    )

object ErrorPage:

  def notFound(session: AuthedSession, path: String): Frag =
    Layout.app(
      session,
      NavItem.Dashboard,
      "Not found",
      "Page not found",
      lede = span("That page does not exist in this broker."),
      eyebrow = "404"
    )(
      Components.empty(
        "Nothing here",
        s"The path ${path} does not match any screen. The dashboard shows the current release state of every service.",
        Some(("/dashboard", "Back to the dashboard"))
      )
    )

object ForbiddenPage:

  def render(session: AuthedSession, message: String): Frag =
    Layout.app(
      session,
      NavItem.Dashboard,
      "Request blocked",
      "Request blocked",
      lede = span("Pactboard rejected that form submission."),
      eyebrow = "403"
    )(
      Components.alert("error", "Security check failed", Some(message))
    )

object ServerErrorPage:

  /** Standalone page for a failed HTML request: branded, with a retry that re-runs the same URL. */
  def render(path: String): Frag =
    Layout.auth(
      "Something went wrong",
      div(cls := "auth__card")(
        h1(cls := "auth__heading")("Something went wrong"),
        p(cls := "auth__lede")("Pactboard could not complete that request. The failure has been logged on the server."),
        Components.alert("error", "Request failed", Some(s"The page $path could not be rendered.")),
        div(cls := "form__actions")(
          a(cls := "btn btn--primary btn--sm", href := path)("Retry"),
          a(cls := "btn btn--ghost btn--sm", href := "/dashboard")("Back to the dashboard")
        )
      )
    )
