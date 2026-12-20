package pactboard.ui.pages

import scalatags.Text.all.*
import scalatags.Text.Frag

import pactboard.domain.{EnvironmentRow, ServiceRow}
import pactboard.ui.Components
import pactboard.ui.Html.Mod

/** Small shared helpers for the server-rendered pages. */
object PageSupport:

  val empty: Frag = Components.emptyFrag

  def serviceOptions(services: Seq[ServiceRow]): Seq[(String, String)] =
    services.map(service => service.id.toString -> service.name)

  def serviceOptions(services: Seq[ServiceRow], predicate: ServiceRow => Boolean): Seq[(String, String)] =
    services.filter(predicate).map(service => service.id.toString -> service.name)

  def environmentOptions(environments: Seq[EnvironmentRow]): Seq[(String, String)] =
    environments.map(environment => environment.id.toString -> environment.name)

  /** GET toolbar: native selects plus a submit button, no JavaScript required. */
  def toolbar(action: String, fields: Seq[Frag], submitLabel: String, resetHref: Option[String] = None, autoSubmit: Boolean = true): Frag =
    form(
      (Seq[Mod](
        attr("method") := "get",
        attr("action") := action,
        cls := "toolbar"
      ) ++ (if autoSubmit then Seq[Mod](attr("data-auto-submit") := "true") else Seq.empty[Mod]))*
    )(
      (fields ++ Seq[Frag](
        button(cls := "btn btn--primary btn--sm", attr("type") := "submit")(submitLabel)
      ) ++ resetHref.map(target => a(cls := "btn btn--ghost btn--sm", href := target)("Reset")).toSeq)*
    )

  /** Compact label + select used inside toolbars (visually hidden label keeps it accessible). */
  def toolbarSelect(id: String, labelText: String, name: String, options: Seq[(String, String)], selected: String): Frag =
    div(cls := "toolbar__field")(
      label(cls := "toolbar__label", `for` := id)(labelText),
      select(
        attr("id") := id,
        attr("name") := name,
        cls := "select select--sm"
      )(
        options.map { case (value, text) =>
          option(
            (Seq[Mod](attr("value") := value) ++ (if value == selected then Seq[Mod](attr("selected") := "selected") else Seq.empty[Mod]))*
          )(text)
        }*
      )
    )

  /** Repository URLs are shown as an org/repo slug; the full URL stays in the title attribute. */
  def repoSlug(url: String): String =
    val slug = url.replaceFirst("^https?://[^/]+/?", "")
    val trimmed = slug.stripSuffix("/")
    if trimmed.nonEmpty then trimmed else url
