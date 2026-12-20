package pactboard.ui.pages

import scalatags.Text.all.*
import scalatags.Text.Frag

import pactboard.domain.DashboardData
import pactboard.util.Format
import pactboard.auth.AuthedSession
import pactboard.ui.{Components, Layout, NavItem}
import pactboard.ui.Html.{article, section}
import pactboard.ui.Components.{emptyFrag, icon, Icon}

object LoginPage:

  /**
   * Sign-in card. The demo credential is shown verbatim because this is an
   * evaluation build; the same hash path verifies it as any other password.
   */
  def render(next: Option[String], email: String, errors: Map[String, String], genericError: Option[String]): Frag =
    Layout.auth(
      "Sign in",
      div(cls := "auth__card")(
          h1(cls := "auth__heading")("Sign in"),
          p(cls := "auth__lede")("Publish consumer pacts, record provider verifications and check whether a version can deploy to an environment."),
          genericError.fold(emptyFrag)(message => Components.alert("error", message)),
          form(attr("method") := "post", attr("action") := "/login", cls := "form")(
            next.fold(emptyFrag)(value => input(attr("type") := "hidden", attr("name") := "next", attr("value") := value)),
            Components.textField(
              "email",
              "Work email",
              value = email,
              error = errors.get("email"),
              inputType = "email",
              placeholderText = "you@company.com",
              autocompleteToken = Some("username"),
              inputModeToken = Some("email")
            ),
            Components.passwordField("password", "Password", error = errors.get("password")),
            Components.submitButton("Sign in", "Signing in…")
          ),
          div(cls := "auth__demo")(
            p(cls := "auth__demo-label")("Demo account"),
            p(cls := "auth__demo-cred")("Demo: cenius@cenius.ai / cenius"),
            button(
              cls := "btn btn--ghost btn--sm",
              attr("type") := "button",
              attr("data-demo-fill") := "true",
              attr("data-demo-email") := "cenius@cenius.ai",
              attr("data-demo-password") := "cenius"
            )("Use demo credentials")
          ),
          p(cls := "auth__foot")("Pactboard is an open-source broker for consumer-driven contract tests.")
        )
    )

object DashboardPage:

  def render(session: AuthedSession, query: Map[String, String], data: DashboardData): Frag =
    val selected = data.selected
    val serviceName = selected.map(_.name).getOrElse("your services")
    val selector = form(attr("method") := "get", attr("action") := "/dashboard", cls := "toolbar", attr("data-auto-submit") := "true")(
      PageSupport.toolbarSelect(
        "serviceId",
        "Service",
        "serviceId",
        PageSupport.serviceOptions(data.services),
        selected.map(_.id.toString).getOrElse("")
      ),
      button(cls := "btn btn--ghost btn--sm", attr("type") := "submit")("Show")
    )

    Layout.app(
      session,
      NavItem.Dashboard,
      "Dashboard",
      "Dashboard",
      lede = span(s"Release readiness for ", strong(serviceName), " across every environment, computed from the registry on load."),
      eyebrow = "Contract test broker",
      actions = div(cls := "action-row")(
        selector,
        a(cls := "btn btn--ghost btn--sm", href := "/services/new")(icon(Icon.Plus, 16), "New service"),
        a(cls := "btn btn--primary btn--sm", href := s"/can-i-deploy${selected.fold("")(s => s"?serviceId=${s.id}")}") (
          icon(Icon.Rocket, 16),
          "Check can-i-deploy"
        )
      )
    )(
      Components.noticeBanner(query),
      if data.services.isEmpty then
        Components.empty(
          "No services registered yet",
          "Pactboard brokers contracts between services. Register your first consumer or provider to start publishing pacts.",
          Some(("/services/new", "Add a service"))
        )
      else
        div(cls := "stack")(
          Components.kpiStrip(
            Components.kpi("Services", data.stats.services.toString, span("registered in the registry")),
            Components.kpi("Active pacts", data.stats.activePacts.toString, span(s"of ${data.stats.pacts} published versions")),
            Components.kpi("Verifications", data.stats.verifications.toString, span("provider results recorded")),
            Components.kpi("Environments", data.stats.environments.toString, span("ordered by deployment stage")),
            Components.kpi(
              "Allowed now",
              s"${data.stats.allowedEnvironments}/${data.stats.environments}",
              span(s"${data.stats.blockedEnvironments} blocked for $serviceName")
            )
          ),
          section(cls := "verdict-grid", attr("aria-label") := "Can-i-deploy per environment")(
            data.environments.map(environmentCard) *
          ),
          div(cls := "split")(
            Components.card("Recent pacts", Some("Newest immutable pact versions in the broker"))(
              if data.recentPacts.isEmpty then
                Components.empty("No pacts published", "Publish a consumer pact to start tracking verification results.", Some(("/pacts/new", "Publish a pact")))
              else
                Components.dataTable(
                  Seq[Frag](span("Consumer"), span("Version"), span("Provider"), span("State"), span("Published")),
                  data.recentPacts.map { summary =>
                    tr(
                      td(Components.serviceLink(summary.pact.consumerServiceId, summary.consumerName)),
                      td(cls := "mono")(summary.pact.consumerVersion),
                      td(Components.serviceLink(summary.pact.providerServiceId, summary.providerName)),
                      td(if summary.active then Components.pill("pass", "Active", Some("●")) else Components.pill("idle", "Superseded", Some("—"))),
                      td(cls := "nowrap")(Components.timeCell(summary.pact.createdAt))
                    )
                  },
                  modifier = "table--compact"
                )
            ),
            Components.card("Latest verifications", Some("Provider results as they arrive"))(
              if data.recentVerifications.isEmpty then
                Components.empty("No verifications yet", "Record a provider verification to fill the matrix.", Some(("/verifications/new", "Record a verification")))
              else
                ul(cls := "activity-list")(
                  data.recentVerifications.map { case (verification, summary) =>
                    li(cls := "activity-list__item")(
                      span(cls := "activity-list__main")(
                        Components.verificationPill(Some(verification)),
                        span(cls := "activity-list__text")(
                          strong(summary.providerName),
                          span(s" ${verification.providerVersion} verified against "),
                          a(cls := "link", href := s"/pacts/${summary.pact.id}")(s"${summary.consumerName} ${summary.pact.consumerVersion}")
                        )
                      ),
                      Components.timeCell(verification.createdAt)
                    )
                  }*
                )
            )
          )
        )
    )

  private def environmentCard(row: pactboard.domain.DashboardEnvironment): Frag =
    val statusClass = row.status match
      case pactboard.domain.DashboardStatus.Allowed     => "verdict--allowed"
      case pactboard.domain.DashboardStatus.Blocked     => "verdict--blocked"
      case pactboard.domain.DashboardStatus.NotDeployed => "verdict--idle"
    val reasons = row.check match
      case Some(check) if check.blockingReasons.nonEmpty =>
        Components.railList(check.blockingReasons.map(text => span(cls := "verdict__reason")(text)), icon(Icon.Alert, 14))
      case Some(check) =>
        Components.railList(
          (if check.passingNotes.isEmpty then List(span(cls := "verdict__note")("All required verifications are present.")) else check.passingNotes.map(text => span(cls := "verdict__note")(text))),
          icon(Icon.Check, 14)
        )
      case None => emptyFrag

    val checkHref =
      row.latestDeployment.map(deployment =>
        s"/can-i-deploy?serviceId=${deployment.serviceId}&environmentId=${deployment.environmentId}&version=${deployment.version}"
      )

    article(cls := s"verdict $statusClass")(
      header(cls := "verdict__head")(
        div(cls := "verdict__title")(
          span(cls := "verdict__env")(row.environment.name),
          row.latestDeployment.fold(emptyFrag)(deployment => span(cls := "verdict__version")(s"v${deployment.version}"))
        ),
        Components.statusPill(row.status)
      ),
      p(cls := "verdict__meta")(
        row.latestDeployment.fold("No deployment recorded.")(deployment =>
          s"Deployed ${Format.relative(deployment.deployedAt)} · ${Format.stamp(deployment.deployedAt)}"
        )
      ),
      reasons,
      footer(cls := "verdict__foot")(
        checkHref match
          case Some(target) => a(cls := "link", href := target)("Open the full check")
          case None       => a(cls := "link", href := "/services")(s"Record a deployment first")
      )
    )
