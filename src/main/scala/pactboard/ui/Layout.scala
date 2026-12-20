package pactboard.ui

import scalatags.Text.all.*
import scalatags.Text.{Frag, StringFrag}

import pactboard.auth.AuthedSession
import pactboard.ui.Html.{aside, main, nav}

/** Primary navigation, in a fixed order so every screen is one click from every other. */
enum NavItem(val path: String, val label: String, val icon: Components.Icon):
  case Dashboard     extends NavItem("/dashboard", "Dashboard", Components.Icon.Dashboard)
  case Services      extends NavItem("/services", "Services", Components.Icon.Services)
  case Pacts         extends NavItem("/pacts", "Pacts", Components.Icon.Pacts)
  case Verifications extends NavItem("/verifications/new", "Verifications", Components.Icon.Verifications)
  case Matrix        extends NavItem("/matrix", "Matrix", Components.Icon.Matrix)
  case CanIDeploy    extends NavItem("/can-i-deploy", "Can-I-Deploy", Components.Icon.Rocket)
  case Environments  extends NavItem("/environments", "Environments", Components.Icon.Environments)

/**
 * Server-rendered document shell: persistent left rail (the committed data-dense
 * skeleton), one work surface, dense tables inside. Every screen consumes this.
 */
object Layout:

  val emptyFrag: Frag = StringFrag("")

  def document(page: Frag): String = "<!DOCTYPE html>" + page.render

  private def head(titleText: String): Frag =
    scalatags.Text.all.head(
      meta(charset := "utf-8"),
      meta(attr("name") := "viewport", attr("content") := "width=device-width, initial-scale=1"),
      tag("title")(s"$titleText · Pactboard Contract Test Broker"),
      meta(attr("name") := "application-name", attr("content") := "Pactboard Contract Test Broker"),
      meta(attr("name") := "description", attr("content") := "Pactboard Contract Test Broker - a broker for consumer-driven contract testing."),
      link(attr("rel") := "stylesheet", attr("href") := "/static/app.css"),
      link(attr("rel") := "icon", attr("href") := "/static/favicon.svg", attr("type") := "image/svg+xml"),
      script(attr("src") := "/static/app.js", attr("defer") := "defer")
    )

  def app(
      session: AuthedSession,
      active: NavItem,
      titleText: String,
      heading: String,
      lede: Frag = emptyFrag,
      eyebrow: String = "",
      actions: Frag = emptyFrag
  )(content: Frag*): Frag =
    html(lang := "en")(
      head(titleText),
      body(
        a(cls := "skip-link", href := "#main")("Skip to content"),
        div(cls := "shell")(
          sidebar(session, active),
          main(id := "main", cls := "surface", attr("tabindex") := "-1")(
            (Seq[Frag](
              header(cls := "page-head")(
                div(cls := "page-head__text")(
                  if eyebrow.nonEmpty then p(cls := "eyebrow")(eyebrow) else emptyFrag,
                  h1(cls := "page-head__title")(heading),
                  p(cls := "lede")(lede)
                ),
                div(cls := "page-head__actions")(actions)
              )
            ) ++ content)*
          )
        )
      )
    )

  private def sidebar(session: AuthedSession, active: NavItem): Frag =
    aside(cls := "rail")(
      a(cls := "rail__brand", href := "/dashboard", attr("aria-label") := "Pactboard Contract Test Broker dashboard")(
        Components.brandMark(24),
        span(cls := "rail__brand-text")(
          span(cls := "rail__title")("Pactboard Contract Test Broker"),
          span(cls := "rail__sub")("Consumer-driven contract testing")
        )
      ),
      nav(cls := "rail__nav", attr("aria-label") := "Primary")(
        NavItem.values.toList.map { item =>
          val current: Seq[Html.Mod] = if item == active then Seq(attr("aria-current") := "page") else Seq.empty
          a(cls := "nav-link", href := item.path)(
            (current ++ Seq[Html.Mod](Components.icon(item.icon, 16), span(cls := "nav-link__label")(item.label)))*
          )
        }*
      ),
      div(cls := "rail__foot")(
        div(cls := "identity")(
          span(cls := "identity__name")(session.user.displayName),
          span(cls := "identity__mail")(session.user.email)
        ),
        form(attr("method") := "post", attr("action") := "/logout", cls := "inline")(
          Components.csrfField(session),
          button(cls := "btn btn--ghost btn--sm", attr("type") := "submit")(Components.icon(Components.Icon.SignOut, 16), "Sign out")
        )
      )
    )

  /** Login uses a single centred card: there is no navigation before authentication. */
  def auth(titleText: String, content: Frag): Frag =
    html(lang := "en")(
      head(titleText),
      body(cls := "auth-body")(
        main(cls := "auth")(
          div(cls := "auth__brand")(
            Components.brandMark(28),
            div(
              span(cls := "auth__title")("Pactboard Contract Test Broker"),
              span(cls := "auth__sub")("Consumer-driven contract testing")
            )
          ),
          content
        )
      )
    )
