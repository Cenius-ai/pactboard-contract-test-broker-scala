package pactboard.ui.pages

import scalatags.Text.all.*
import scalatags.Text.Frag

import pactboard.auth.AuthedSession
import pactboard.domain.*
import pactboard.ui.{Components, Layout, NavItem}
import pactboard.ui.Components.{emptyFrag, icon, Icon}
import pactboard.ui.Html.section
import pactboard.util.Format

final case class PactFormValues(
    consumerServiceId: String = "",
    providerServiceId: String = "",
    consumerVersion: String = "",
    contentJson: String = ""
)

object PactFormValues:
  val sample: String =
    """{
      |  "consumer": { "name": "checkout-web" },
      |  "provider": { "name": "orders-api" },
      |  "interactions": [
      |    {
      |      "description": "a request for the order summary",
      |      "request": { "method": "GET", "path": "/orders/ord_5211/summary" },
      |      "response": {
      |        "status": 200,
      |        "headers": { "Content-Type": "application/json" },
      |        "body": { "id": "ord_5211", "totalCents": 12999, "status": "confirmed" }
      |      }
      |    }
      |  ],
      |  "metadata": { "pactSpecification": { "version": "3.0.0" } }
      |}""".stripMargin

  def blank: PactFormValues = PactFormValues(contentJson = sample)

object PactListPage:

  def render(
      session: AuthedSession,
      query: Map[String, String],
      pacts: List[PactSummary],
      services: List[ServiceRow],
      consumerId: String,
      providerId: String
  ): Frag =
    val filters = PageSupport.toolbar(
      "/pacts",
      Seq(
        PageSupport.toolbarSelect("consumerId", "Consumer", "consumerId", ("", "All consumers") +: PageSupport.serviceOptions(services), consumerId),
        PageSupport.toolbarSelect("providerId", "Provider", "providerId", ("", "All providers") +: PageSupport.serviceOptions(services), providerId)
      ),
      "Apply filters",
      resetHref = Some("/pacts"),
      autoSubmit = false
    )

    Layout.app(
      session,
      NavItem.Pacts,
      "Pacts",
      "Pacts",
      lede = span("Every published pact version is immutable. The newest version of a consumer + provider + version triple is the active one."),
      eyebrow = "Contracts",
      actions = div(cls := "action-row")(
        a(cls := "btn btn--ghost btn--sm", href := "/verifications/new")(icon(Icon.Verifications, 16), "Record verification"),
        a(cls := "btn btn--primary btn--sm", href := "/pacts/new")(icon(Icon.Plus, 16), "Publish pact")
      )
    )(
      Components.noticeBanner(query),
      if pacts.isEmpty then
        Components.empty(
          "No pacts match",
          if consumerId.nonEmpty || providerId.nonEmpty then "No pact versions match those filters. Clear the filters to see the whole registry."
          else "Publish a consumer pact to start tracking verification results.",
          Some(if consumerId.nonEmpty || providerId.nonEmpty then "/pacts" else "/pacts/new").map(path => path -> (if consumerId.nonEmpty || providerId.nonEmpty then "Clear filters" else "Publish the first pact"))
        )
      else
        div(cls := "stack")(
          filters,
          Components.dataTable(
            Seq[Frag](
              span("Consumer"),
              span("Version"),
              span("Provider"),
              span("Content hash"),
              span("Published"),
              span("State"),
              span(cls := "num")("Verifications")
            ),
            pacts.map { summary =>
              val pact = summary.pact
              tr(
                td(Components.serviceLink(pact.consumerServiceId, summary.consumerName)),
                td(cls := "mono")(a(cls := "link", href := s"/pacts/${pact.id}")(pact.consumerVersion)),
                td(Components.serviceLink(pact.providerServiceId, summary.providerName)),
                td(cls := "mono muted")(attr("title") := pact.contentHash)(Format.shortHash(pact.contentHash)),
                td(cls := "nowrap")(Components.timeCell(pact.createdAt)),
                td(if summary.active then Components.pill("pass", "Active", Some("●")) else Components.pill("idle", "Superseded", Some("—"))),
                td(cls := "num")(
                  a(cls := "link", href := s"/pacts/${pact.id}")(summary.verificationCount.toString)
                )
              )
            }
          ),
          p(cls := "muted page-note")(s"${pacts.size} pact versions shown, newest first.")
        )
    )

object PactPublishPage:

  def render(
      session: AuthedSession,
      services: List[ServiceRow],
      values: PactFormValues,
      errors: Map[String, String]
  ): Frag =
    val consumers = PageSupport.serviceOptions(services, _.role.consumes)
    val providers = PageSupport.serviceOptions(services, _.role.provides)
    val noConsumers = consumers.isEmpty
    val noProviders = providers.isEmpty

    Layout.app(
      session,
      NavItem.Pacts,
      "Publish pact",
      "Publish pact",
      lede = span("Publishing stores an immutable version with a SHA-256 content hash. Publishing again keeps the previous row."),
      eyebrow = "Contracts",
      actions = a(cls := "btn btn--ghost btn--sm", href := "/pacts")("Back to pacts")
    )(
      if noConsumers || noProviders then
        Components.empty(
          "Publishing needs a consumer and a provider",
          "Register at least one service with the consumer or both role and one with the provider or both role before publishing a pact.",
          Some(("/services/new", "Add a service"))
        )
      else
        div(cls := "split")(
          Components.card("Pact document", Some("Consumer version plus the pact JSON document"))(
            form(attr("method") := "post", attr("action") := "/pacts", cls := "form form--grid")(
              Components.csrfField(session),
              Components.selectField(
                "consumerServiceId",
                "Consumer service",
                consumers,
                selectedValue = values.consumerServiceId,
                error = errors.get("consumerServiceId"),
                placeholderText = Some("Choose a consumer"),
                hint = Some("Only services with the consumer or both role can publish.")
              ),
              Components.selectField(
                "providerServiceId",
                "Provider service",
                providers,
                selectedValue = values.providerServiceId,
                error = errors.get("providerServiceId"),
                placeholderText = Some("Choose a provider"),
                hint = Some("Only services with the provider or both role can be a pact provider.")
              ),
              Components.textField(
                "consumerVersion",
                "Consumer version",
                value = values.consumerVersion,
                error = errors.get("consumerVersion"),
                placeholderText = "1.4.2",
                hint = Some("The consumer build this pact belongs to, for example 1.4.2."),
                autocompleteToken = Some("off")
              ),
              Components.textAreaField(
                "contentJson",
                "Pact JSON",
                value = values.contentJson,
                rowsCount = 16,
                error = errors.get("contentJson"),
                code = true,
                hint = Some("Any JSON object is accepted; the broker computes its SHA-256 content hash.")
              ),
              div(cls := "form__actions")(
                Components.submitButton("Publish pact", "Publishing…"),
                div(cls := "hash-preview", attr("data-hash-source") := "contentJson")(
                  span(cls := "hash-preview__label")("SHA-256"),
                  code(cls := "mono", attr("id") := "pact-hash")("computed on publish")
                )
              )
            )
          ),
          Components.card("How versions work")(
            div(cls := "prose")(
              Components.railList(
                Seq(
                  span("Every publish inserts a new immutable row — nothing is overwritten."),
                  span("The active pact for a consumer, provider and consumer version is the newest row."),
                  span("Matrix and can-i-deploy only read active pacts, so stale versions stay historical."),
                  span("Verifications are recorded per pact row against a provider version.")
                ),
                icon(Icon.Pacts, 14)
              )
            )
          )
        )
    )

object PactDetailPage:

  def render(
      session: AuthedSession,
      query: Map[String, String],
      summary: PactSummary,
      verifications: List[VerificationRow]
  ): Frag =
    val pact = summary.pact
    Layout.app(
      session,
      NavItem.Pacts,
      s"${summary.consumerName} → ${summary.providerName}",
      s"${summary.consumerName} ${pact.consumerVersion} → ${summary.providerName}",
      lede = span("Immutable pact version with its verification history."),
      eyebrow = "Pact version",
      actions = div(cls := "action-row")(
        a(cls := "btn btn--ghost btn--sm", href := s"/pacts?consumerId=${pact.consumerServiceId}")("All versions"),
        a(cls := "btn btn--primary btn--sm", href := s"/verifications/new?pactId=${pact.id}")(
          icon(Icon.Verifications, 16),
          "Record verification"
        )
      )
    )(
      Components.noticeBanner(query),
      div(cls := "stack")(
        section(cls := "card card--flush")(
          div(cls := "card__body")(
            Components.metaList(
              Seq(
                "Consumer" -> span(Components.serviceLink(pact.consumerServiceId, summary.consumerName), span(" "), span(cls := "mono")(pact.consumerVersion)),
                "Provider" -> Components.serviceLink(pact.providerServiceId, summary.providerName),
                "State" -> (if summary.active then Components.pill("pass", "Active", Some("●")) else Components.pill("idle", "Superseded", Some("—"))),
                "Content hash" -> code(cls := "mono hash-full")(pact.contentHash),
                "Published" -> span(s"${Format.stamp(pact.createdAt)} · ${Format.relative(pact.createdAt)}"),
                "Pact id" -> code(cls := "mono muted")(pact.id.toString)
              )
            )
          )
        ),
        div(cls := "split")(
          Components.card("Pact document", Some("Stored exactly as published"))(
            pre(cls := "code code--block", attr("tabindex") := "0")(pact.contentJson)
          ),
          Components.card("Verification history", Some("Newest first. The latest row per provider version feeds the matrix."))(
            if verifications.isEmpty then
              Components.empty(
                "Not verified yet",
                s"Record a verification of ${summary.providerName} against this pact to clear can-i-deploy.",
                Some((s"/verifications/new?pactId=${pact.id}", "Record verification"))
              )
            else
              Components.dataTable(
                Seq[Frag](span("Result"), span("Provider version"), span("Test results"), span("Recorded")),
                verifications.map { verification =>
                  tr(
                    td(Components.verificationPill(Some(verification))),
                    td(cls := "mono")(verification.providerVersion),
                    td(verification.testResults.getOrElse("—")),
                    td(cls := "nowrap")(Components.timeCell(verification.createdAt))
                  )
                },
                modifier = "table--compact"
              )
          )
        )
      )
    )
