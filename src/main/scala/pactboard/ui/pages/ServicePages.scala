package pactboard.ui.pages

import scalatags.Text.all.*
import scalatags.Text.Frag

import pactboard.auth.AuthedSession
import pactboard.domain.*
import pactboard.ui.{Components, Layout, NavItem}
import pactboard.ui.Components.{emptyFrag, icon, Icon}
import pactboard.ui.Html.section
import pactboard.util.Format

/** Values round-tripped through the create/edit form so a failed submit keeps typed input. */
final case class ServiceFormValues(
    name: String = "",
    role: String = "both",
    repoUrl: String = "",
    description: String = ""
)

object ServiceFormValues:
  def from(service: ServiceRow): ServiceFormValues =
    ServiceFormValues(service.name, service.role.dbValue, service.repoUrl.getOrElse(""), service.description.getOrElse(""))

object ServiceListPage:

  def render(session: AuthedSession, query: Map[String, String], services: List[ServiceSummary]): Frag =
    Layout.app(
      session,
      NavItem.Services,
      "Services",
      "Services",
      lede = span("Every service that publishes a pact or verifies one, with its declared role in the contract."),
      eyebrow = "Registry",
      actions = div(cls := "action-row")(
        a(cls := "btn btn--ghost btn--sm", href := "/matrix")(icon(Icon.Matrix, 16), "Verification matrix"),
        a(cls := "btn btn--primary btn--sm", href := "/services/new")(icon(Icon.Plus, 16), "New service")
      )
    )(
      Components.noticeBanner(query),
      if services.isEmpty then
        Components.empty(
          "No services yet",
          "Register a consumer or provider service, then publish pacts between them.",
          Some(("/services/new", "Add the first service"))
        )
      else
        Components.dataTable(
          Seq[Frag](
            span("Service"),
            span("Role"),
            span(cls := "num")("Consumes"),
            span(cls := "num")("Provides"),
            span(cls := "num")("Deployments"),
            span("Repository"),
            span("Actions")
          ),
          services.map { summary =>
            val service = summary.service
            tr(
              td(a(cls := "link link--strong", href := s"/services/${service.id}")(service.name)),
              td(Components.roleBadge(service.role)),
              td(cls := "num")(summary.consumerPacts.toString),
              td(cls := "num")(summary.providerPacts.toString),
              td(cls := "num")(summary.deployments.toString),
              td(
                service.repoUrl match
                  case Some(url) if url.startsWith("http") =>
                    a(
                      cls := "link link--ext",
                      href := url,
                      attr("rel") := "noopener noreferrer",
                      attr("target") := "_blank",
                      attr("title") := url
                    )(icon(Icon.External, 14), span(PageSupport.repoSlug(url)))
                  case _ => span(cls := "muted")("—")
              ),
              td(cls := "row-actions")(
                a(cls := "btn btn--ghost btn--xs", href := s"/services/${service.id}")("View"),
                a(cls := "btn btn--ghost btn--xs", href := s"/services/${service.id}/edit")("Edit"),
                Components.deleteForm(
                  s"/services/${service.id}/delete",
                  session,
                  "Delete",
                  s"Delete ${service.name}? Pacts and deployments must be removed first."
                )
              )
            )
          }
        )
    )

object ServiceFormPage:

  def render(
      session: AuthedSession,
      existing: Option[ServiceRow],
      values: ServiceFormValues,
      errors: Map[String, String]
  ): Frag =
    val editing = existing.isDefined
    val action = existing.fold("/services")(service => s"/services/${service.id}/update")
    val title = if editing then s"Edit ${existing.map(_.name).getOrElse("service")}" else "New service"
    val heading = if editing then "Edit service" else "New service"

    Layout.app(
      session,
      NavItem.Services,
      title,
      heading,
      lede = span("Roles decide which side of a contract a service may take: consumers publish pacts, providers record verifications."),
      eyebrow = "Registry",
      actions = a(cls := "btn btn--ghost btn--sm", href := "/services")("Back to services")
    )(
      Components.card(title, Some("Name and role are required; the repository link and description are optional."))(
        form(attr("method") := "post", attr("action") := action, cls := "form form--grid")(
          Components.csrfField(session),
          Components.textField(
            "name",
            "Service name",
            value = values.name,
            error = errors.get("name"),
            hint = Some("Lowercase names read best in the matrix, for example orders-api."),
            placeholderText = "orders-api",
            autocompleteToken = Some("off")
          ),
          Components.selectField(
            "role",
            "Role in contracts",
            Seq("consumer" -> "Consumer (publishes pacts)", "provider" -> "Provider (verifies pacts)", "both" -> "Both (consumes and provides)"),
            selectedValue = values.role,
            hint = Some("Consumers publish pacts; providers record verification results. Choose Both for services that do both."),
            error = errors.get("role"),
            required = false
          ),
          Components.textField(
            "repoUrl",
            "Repository URL",
            value = values.repoUrl,
            error = errors.get("repoUrl"),
            hint = Some("Optional link shown on the service detail page."),
            placeholderText = "https://github.com/example/orders-api",
            required = false
          ),
          Components.textAreaField(
            "description",
            "Description",
            value = values.description,
            rowsCount = 3,
            hint = Some("What does this service do, and what does it depend on?"),
            error = errors.get("description"),
            required = false
          ),
          div(cls := "form__actions")(
            Components.submitButton(if editing then "Save changes" else "Create service", "Saving…"),
            a(cls := "btn btn--ghost", href := existing.fold("/services")(service => s"/services/${service.id}"))("Cancel")
          )
        )
      )
    )

object ServiceDetailPage:

  def render(
      session: AuthedSession,
      query: Map[String, String],
      service: ServiceRow,
      summary: ServiceSummary,
      deployments: List[(DeploymentRow, String)],
      integrations: ServiceIntegrations,
      environments: List[EnvironmentRow],
      deployValues: ServiceDeployValues,
      deployErrors: Map[String, String]
  ): Frag =
    Layout.app(
      session,
      NavItem.Services,
      service.name,
      service.name,
      lede = span(service.description.getOrElse("No description recorded for this service yet.")),
      eyebrow = "Service",
      actions = div(cls := "action-row")(
        a(cls := "btn btn--ghost btn--sm", href := s"/services/${service.id}/edit")("Edit"),
        a(cls := "btn btn--ghost btn--sm", href := s"/can-i-deploy?serviceId=${service.id}")(
          icon(Icon.Rocket, 16),
          "Check can-i-deploy"
        ),
        Components.deleteForm(s"/services/${service.id}/delete", session, "Delete service", s"Delete ${service.name}? This cannot be undone.")
      )
    )(
      Components.noticeBanner(query),
      query.get("blocked").fold(Components.emptyFrag)(message => Components.alert("error", "Deletion blocked", Some(message))),
      div(cls := "stack")(
        section(cls := "card card--flush")(
          div(cls := "card__body")(
            Components.metaList(
              Seq(
                "Role" -> Components.roleBadge(service.role),
                "Repository" -> service.repoUrl.fold(span(cls := "muted")("Not set")) { url =>
                  if url.startsWith("http") then
                    a(cls := "link link--ext", href := url, attr("rel") := "noopener noreferrer", attr("target") := "_blank")(icon(Icon.External, 14), span(url))
                  else span(url)
                },
                "Consumes from" -> span(s"${summary.consumerPacts} pact versions"),
                "Provides to" -> span(s"${summary.providerPacts} pact versions"),
                "Deployments" -> span(s"${summary.deployments} recorded"),
                "Registered" -> span(Format.day(service.createdAt)),
                "Updated" -> span(Format.relative(service.updatedAt))
              )
            )
          )
        ),
        div(cls := "split")(
          Components.card("Deployments", Some("Newest first. The latest row per environment feeds can-i-deploy."))(
            div(cls := "stack")(
              if deployments.isEmpty then
                Components.empty("No deployments recorded", "Record the version running in an environment to enable can-i-deploy checks.", None)
              else
                Components.dataTable(
                  Seq[Frag](span("Environment"), span("Version"), span("Deployed")),
                  deployments.map { case (deployment, environmentName) =>
                    tr(
                      td(span(cls := "badge badge--env")(environmentName)),
                      td(cls := "mono")(deployment.version),
                      td(cls := "nowrap")(Components.timeCell(deployment.deployedAt))
                    )
                  },
                  modifier = "table--compact"
                ),
              form(attr("method") := "post", attr("action") := s"/services/${service.id}/deployments", cls := "form form--inline")(
                Components.csrfField(session),
                Components.textField(
                  "version",
                  "Version",
                  value = deployValues.version,
                  error = deployErrors.get("version"),
                  placeholderText = "2.1.0",
                  autocompleteToken = Some("off")
                ),
                Components.selectField(
                  "environmentId",
                  "Environment",
                  PageSupport.environmentOptions(environments),
                  selectedValue = deployValues.environmentId,
                  error = deployErrors.get("environmentId"),
                  placeholderText = Some("Choose environment"),
                  required = true
                ),
                div(cls := "form__actions")(
                  Components.submitButton("Record deployment", "Recording…")
                )
              )
            )
          ),
          Components.card("Integrations", Some("Derived from active pacts; nothing to maintain by hand."))(
            if integrations.isEmpty then
              Components.empty(
                if service.role.consumes then "No active pacts yet" else "No consumers yet",
                if service.role.consumes then "Publish a pact from this service to a provider to create an integration."
                else "No consumer has published a pact against this service yet.",
                Some(("/pacts/new", "Publish a pact"))
              )
            else
              div(cls := "stack")(
                integrationGroup("Consumes from", integrations.consumesFrom, Icon.Layers),
                integrationGroup("Provides to", integrations.providesTo, Icon.Verifications)
              )
          )
        )
      )
    )

  private def integrationGroup(title: String, rows: List[Integration], groupIcon: Icon): Frag =
    section(cls := "integration-group")(
      h3(cls := "integration-group__title")(icon(groupIcon, 14), title),
      if rows.isEmpty then p(cls := "muted integration-group__empty")("None yet.")
      else
        Components.railList(
          rows.map { integration =>
            span(cls := "integration")(
              Components.serviceLink(integration.counterpartId, integration.counterpartName),
              span(cls := "integration__meta")(
                span(cls := "mono")(s"consumer ${integration.latestConsumerVersion}"),
                span(" · "),
                a(cls := "link", href := s"/pacts?providerId=${integration.counterpartId}")(s"${integration.pactCount} pact${if integration.pactCount == 1 then "" else "s"}")
              ),
              Components.verificationPill(integration.latestVerification)
            )
          },
          icon(groupIcon, 14)
        )
    )

final case class ServiceDeployValues(version: String = "", environmentId: String = "")
