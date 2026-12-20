package pactboard.ui.pages

import scalatags.Text.all.*
import scalatags.Text.Frag

import pactboard.auth.AuthedSession
import pactboard.domain.*
import pactboard.ui.{Components, Layout, NavItem}
import pactboard.ui.Components.{emptyFrag, icon, Icon}
import pactboard.ui.Html.section

object MatrixPage:

  def render(
      session: AuthedSession,
      query: Map[String, String],
      data: MatrixData,
      providers: List[ServiceRow]
  ): Frag =
    val selectedId = data.provider.map(_.id.toString).getOrElse("")
    val selector = form(attr("method") := "get", attr("action") := "/matrix", cls := "toolbar", attr("data-auto-submit") := "true")(
      PageSupport.toolbarSelect(
        "providerId",
        "Provider",
        "providerId",
        PageSupport.serviceOptions(providers),
        selectedId
      ),
      button(cls := "btn btn--ghost btn--sm", attr("type") := "submit")("Show matrix")
    )

    val matrixBlock =
      if data.isEmpty then
        Components.empty(
          "No active pacts for this provider",
          s"No consumer publishes an active pact against ${data.provider.map(_.name).getOrElse("this provider")} yet, so there is nothing to verify.",
          Some(("/pacts/new", "Publish a pact"))
        )
      else if data.providerVersions.isEmpty then
        Components.empty(
          "No verifications yet",
          s"${data.provider.map(_.name).getOrElse("This provider")} has active pacts but no recorded provider versions. Record a verification to fill the matrix.",
          Some(("/verifications/new", "Record a verification"))
        )
      else
        div(cls := "table-wrap table-wrap--matrix")(
          table(cls := "table table--matrix")(
            thead(
              tr((Seq[Frag](th(attr("scope") := "col", cls := "matrix__corner")("Consumer version")) ++
                data.providerVersions.map(version => th(attr("scope") := "col", cls := "num matrix__version")(version)))*)
            ),
            tbody(
              data.rows.map { row =>
                tr(
                  (Seq[Frag](
                    th(attr("scope") := "row", cls := "matrix__row-head")(
                      span(cls := "matrix__consumer")(row.consumerName),
                      span(cls := "mono muted")(row.consumerVersion)
                    )
                  ) ++ row.cells.map { case (_, verification) =>
                    td(cls := "matrix__cell")(Components.verificationPill(verification))
                  })*
                )
              }*
            )
          )
        )

    Layout.app(
      session,
      NavItem.Matrix,
      "Verification matrix",
      "Verification matrix",
      lede = span("Rows are consumer versions, columns are provider versions. Each cell shows the latest verification of the active pact."),
      eyebrow = "Compatibility",
      actions = a(cls := "btn btn--ghost btn--sm", href := "/verifications/new")(icon(Icon.Plus, 16), "Record verification")
    )(
      Components.noticeBanner(query),
      div(cls := "stack")(
        selector,
        Components.kpiStrip(
          Components.kpi("Provider", data.provider.map(_.name).getOrElse("—"), span("selected provider")),
          Components.kpi("Consumer versions", data.rows.size.toString, span("active pact rows")),
          Components.kpi("Provider versions", data.providerVersions.size.toString, span("columns with results")),
          Components.kpi("Verified cells", data.verifiedCells.toString, span("latest verification per cell"))
        ),
        matrixBlock,
        p(cls := "muted page-note")("Empty cells mean no verification has been recorded for that pact and provider version.")
      )
    )
