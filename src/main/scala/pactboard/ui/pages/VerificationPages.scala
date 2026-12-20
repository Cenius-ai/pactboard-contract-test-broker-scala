package pactboard.ui.pages

import scalatags.Text.all.*
import scalatags.Text.Frag

import pactboard.auth.AuthedSession
import pactboard.domain.*
import pactboard.ui.{Components, Layout, NavItem}
import pactboard.ui.Components.{emptyFrag, icon, Icon}
import pactboard.ui.Html.section
import pactboard.util.Format

final case class VerificationFormValues(
    pactId: String = "",
    providerVersion: String = "",
    success: String = "pass",
    testResults: String = ""
)

object VerificationFormPage:

  def render(
      session: AuthedSession,
      query: Map[String, String],
      pacts: List[PactSummary],
      values: VerificationFormValues,
      errors: Map[String, String],
      recent: List[(VerificationRow, PactSummary)]
  ): Frag =
    val pactOptions = pacts.map { summary =>
      summary.pact.id.toString -> s"${summary.consumerName} ${summary.pact.consumerVersion} → ${summary.providerName}"
    }

    Layout.app(
      session,
      NavItem.Verifications,
      "Record verification",
      "Record verification",
      lede = span("Provider teams record the result of running a pact against a provider version. Every run is kept."),
      eyebrow = "Verifications",
      actions = a(cls := "btn btn--ghost btn--sm", href := "/matrix")(icon(Icon.Matrix, 16), "Open the matrix")
    )(
      Components.noticeBanner(query),
      if pacts.isEmpty then
        Components.empty(
          "No eligible pacts",
          "Verifications can only be recorded for pacts whose provider has the provider or both role. Publish a pact first.",
          Some(("/pacts/new", "Publish a pact"))
        )
      else
        div(cls := "split")(
          Components.card("Verification result", Some("Only pacts whose provider can verify are listed"))(
            form(attr("method") := "post", attr("action") := "/verifications", cls := "form form--grid")(
              Components.csrfField(session),
              Components.selectField(
                "pactId",
                "Pact",
                pactOptions,
                selectedValue = values.pactId,
                error = errors.get("pactId"),
                placeholderText = Some("Choose a pact"),
                hint = Some("Consumer version on the left, provider on the right.")
              ),
              Components.textField(
                "providerVersion",
                "Provider version",
                value = values.providerVersion,
                error = errors.get("providerVersion"),
                placeholderText = "2.1.0",
                hint = Some("The provider build you ran the pact against."),
                autocompleteToken = Some("off")
              ),
              Components.radioGroup(
                "success",
                "Result",
                Seq("pass" -> "Passed", "fail" -> "Failed"),
                selectedValue = values.success,
                hint = Some("Failed results block can-i-deploy for the affected provider version."),
                error = errors.get("success")
              ),
              Components.textAreaField(
                "testResults",
                "Test results",
                value = values.testResults,
                rowsCount = 3,
                hint = Some("Optional summary shown in the pact history, for example \"3 interactions verified, 0 failed\"."),
                error = errors.get("testResults"),
                required = false
              ),
              div(cls := "form__actions")(
                Components.submitButton("Record verification", "Recording…"),
                a(cls := "btn btn--ghost", href := "/matrix")("Cancel")
              )
            )
          ),
          Components.card("Latest results", Some("Newest verifications across the broker"))(
            if recent.isEmpty then Components.empty("Nothing recorded yet", "The first verification you record appears here.", None)
            else
              ul(cls := "activity-list")(
                recent.map { case (verification, summary) =>
                  li(cls := "activity-list__item")(
                    span(cls := "activity-list__main")(
                      Components.verificationPill(Some(verification)),
                      span(cls := "activity-list__text")(
                        a(cls := "link", href := s"/pacts/${summary.pact.id}")(
                          s"${summary.providerName} ${verification.providerVersion}"
                        ),
                        span(s" against ${summary.consumerName} ${summary.pact.consumerVersion}")
                      )
                    ),
                    Components.timeCell(verification.createdAt)
                  )
                }*
              )
          )
        )
    )
