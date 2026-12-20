package pactboard.ui

import java.time.Instant

import scalatags.Text.all.*
import scalatags.Text.{Frag, StringFrag}

import pactboard.auth.AuthedSession
import pactboard.domain.*
import pactboard.ui.Html.{section, time, Mod}
import pactboard.util.Format

/** Reusable, density-first UI pieces. One icon set, one badge, one pill, one field. */
object Components:

  enum Icon:
    case Dashboard, Services, Pacts, Verifications, Matrix, Rocket, Environments
    case SignOut, Plus, External, Check, Alert, Layers, Clock

  val emptyFrag: Frag = StringFrag("")

  /** Static icon markup (no user data), inheriting currentColor at 16/20px. */
  def icon(name: Icon, size: Int = 16): Frag =
    val body = name match
      case Icon.Dashboard     => """<rect x="3.5" y="3.5" width="7" height="7" rx="1.4"/><rect x="13.5" y="3.5" width="7" height="7" rx="1.4"/><rect x="3.5" y="13.5" width="7" height="7" rx="1.4"/><rect x="13.5" y="13.5" width="7" height="7" rx="1.4"/>"""
      case Icon.Services      => """<path d="M12 3.2 4 7.1v9.8l8 3.9 8-3.9V7.1z"/><path d="M4 7.1l8 3.9 8-3.9"/><path d="M12 11v9.8"/>"""
      case Icon.Pacts         => """<path d="M6.5 3.4h7l4 4v13.2h-11z"/><path d="M13.2 3.4v4.2h4.3"/><path d="M9.2 13.4l1.9 1.9 3.8-3.9"/>"""
      case Icon.Verifications => """<path d="M12 3.2l7.2 2.9v6.2c0 4.1-3 6.7-7.2 8.4-4.2-1.7-7.2-4.3-7.2-8.4V6.1z"/><path d="M8.9 12.1l2 2.1 4.2-4.4"/>"""
      case Icon.Matrix        => """<rect x="3.5" y="4.5" width="17" height="15" rx="1.6"/><path d="M3.5 9.6h17M3.5 14.7h17M9.2 4.5v15M15 4.5v15"/>"""
      case Icon.Rocket        => """<path d="M14.4 4.2h5.4v5.4"/><path d="M19.4 4.6 11 13"/><path d="M17.6 13.6v4.8H5.6V6.4h4.8"/>"""
      case Icon.Environments  => """<path d="M12 3.3 21 8l-9 4.7L3 8z"/><path d="M3 13.2l9 4.7 9-4.7"/>"""
      case Icon.SignOut       => """<path d="M14.5 12H4"/><path d="M11 8.2 14.8 12 11 15.8"/><path d="M14.8 4.4h4.7v15.2h-4.7"/>"""
      case Icon.Plus          => """<path d="M12 5.2v13.6"/><path d="M5.2 12h13.6"/>"""
      case Icon.External      => """<path d="M13.6 4.2h6.2v6.2"/><path d="M19.4 4.6 10.8 13.2"/><path d="M17.4 13.8v5.6H4.6V6.6h5.6"/>"""
      case Icon.Check         => """<path d="M4.8 12.3l4.6 4.7 9.8-10"/>"""
      case Icon.Alert         => """<path d="M12 3.6 21 20H3z"/><path d="M12 9.4v4.8"/><path d="M12 17.1h.01"/>"""
      case Icon.Layers        => """<path d="M12 3.6 4.4 7.4 12 11.2l7.6-3.8z"/><path d="M4.4 12.2 12 16l7.6-3.8"/><path d="M4.4 16.6 12 20.4l7.6-3.8"/>"""
      case Icon.Clock         => """<circle cx="12" cy="12" r="8.4"/><path d="M12 7.4V12l3.2 2"/>"""
    raw(
      s"""<svg class="icon" width="$size" height="$size" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">$body</svg>"""
    )

  /** Product mark: a registry card with a verified contract line. */
  def brandMark(size: Int = 24): Frag =
    raw(
      s"""<svg class="brand-mark" width="$size" height="$size" viewBox="0 0 24 24" fill="none" aria-hidden="true" focusable="false"><rect x="2.4" y="3.2" width="19.2" height="17.6" rx="4" stroke="currentColor" stroke-width="1.5"/><path d="M7 9.4h10M7 12.6h6.4M7 15.8h3.2" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"/><circle cx="17.1" cy="15.6" r="2.1" fill="currentColor" opacity="0.85"/></svg>"""
    )

  def csrfField(session: AuthedSession): Frag =
    input(attr("type") := "hidden", attr("name") := "_csrf", attr("value") := session.session.csrfToken)

  // ------------------------------------------------------------- indicators

  def roleBadge(role: ServiceRole): Frag =
    span(cls := s"badge badge--${role.dbValue}")(role.label)

  def pill(kind: String, labelText: String, glyph: Option[String] = None): Frag =
    span(cls := s"pill pill--$kind")(
      glyph.fold(emptyFrag)(value => span(cls := "pill__glyph", attr("aria-hidden") := "true")(value)),
      span(cls := "pill__label")(labelText)
    )

  def verificationPill(verification: Option[VerificationRow]): Frag =
    verification match
      case Some(row) if row.success => pill("pass", "Passed", Some("●"))
      case Some(_)                  => pill("fail", "Failed", Some("✕"))
      case None                     => pill("idle", "Not verified", Some("—"))

  def statusPill(status: DashboardStatus): Frag =
    status match
      case DashboardStatus.Allowed     => pill("pass", "Allowed", Some("●"))
      case DashboardStatus.Blocked     => pill("fail", "Blocked", Some("✕"))
      case DashboardStatus.NotDeployed => pill("idle", "Not deployed", Some("—"))

  def countChip(labelText: String, value: String): Frag =
    span(cls := "chip")(span(cls := "chip__value")(value), span(cls := "chip__label")(labelText))

  // ------------------------------------------------------------------ cards

  def card(titleText: String, subtitle: Option[String] = None, actions: Frag = emptyFrag)(body: Frag): Frag =
    section(cls := "card")(
      div(cls := "card__head")(
        div(cls := "card__titles")(
          h2(cls := "card__title")(titleText),
          subtitle.fold(emptyFrag)(text => p(cls := "card__sub")(text))
        ),
        div(cls := "card__actions")(actions)
      ),
      div(cls := "card__body")(body)
    )

  def kpi(labelText: String, value: String, meta: Frag): Frag =
    div(cls := "kpi")(
      span(cls := "kpi__label")(labelText),
      span(cls := "kpi__value")(value),
      span(cls := "kpi__meta")(meta)
    )

  def kpiStrip(items: Frag*): Frag = div(cls := "kpis")(items*)

  /** The signature list: icons hang in the left margin so text stays flush-aligned. */
  def railList(items: Seq[Frag], iconFrag: Frag): Frag =
    ul(cls := "rail-list")(
      items.map(item => li(cls := "rail-list__item")(span(cls := "rail-list__icon")(iconFrag), span(cls := "rail-list__text")(item)))*
    )

  def empty(titleText: String, bodyText: String, cta: Option[(String, String)]): Frag =
    div(cls := "empty")(
      span(cls := "empty__icon")(icon(Icon.Layers, 20)),
      h3(cls := "empty__title")(titleText),
      p(cls := "empty__body")(bodyText),
      cta.fold(emptyFrag) { case (path, text) => a(cls := "btn btn--primary btn--sm", href := path)(text) }
    )

  def alert(kind: String, titleText: String, bodyText: Option[String] = None): Frag =
    val glyph = kind match
      case "success" => icon(Icon.Check, 16)
      case "error"   => icon(Icon.Alert, 16)
      case _         => icon(Icon.Clock, 16)
    div(cls := s"alert alert--$kind", attr("role") := (if kind == "error" then "alert" else "status"))(
      span(cls := "alert__icon")(glyph),
      div(cls := "alert__text")(
        strong(cls := "alert__title")(titleText),
        bodyText.fold(emptyFrag)(text => p(cls := "alert__body")(text))
      )
    )

  private val notices: Map[String, (String, String)] = Map(
    "service-created" -> ("Service created", "The new service is registered and ready for pacts."),
    "service-updated" -> ("Service updated", "The registry entry now shows the new values."),
    "service-deleted" -> ("Service deleted", "The registry entry was removed."),
    "pact-published" -> ("Pact published", "The immutable pact version is stored and marked active."),
    "verification-recorded" -> ("Verification recorded", "The result now counts toward the matrix and can-i-deploy."),
    "deployment-recorded" -> ("Deployment recorded", "The latest deployment now feeds can-i-deploy checks.")
  )

  def noticeBanner(query: Map[String, String]): Frag =
    query.get("notice").flatMap(notices.get) match
      case Some((title, text)) => alert("success", title, Some(text))
      case None                => emptyFrag

  // ----------------------------------------------------------------- fields

  private def errorModifiers(fieldId: String, hint: Option[String], error: Option[String]): Seq[Mod] =
    val described = List(Option.when(hint.isDefined)(s"$fieldId-hint"), Option.when(error.isDefined)(s"$fieldId-error")).flatten
    val describedAttr: Seq[Mod] =
      if described.isEmpty then Seq.empty else Seq(attr("aria-describedby") := described.mkString(" "))
    if error.isDefined then Seq(attr("aria-invalid") := "true", attr("autofocus") := "autofocus") else Seq.empty

  private def fieldShell(
      fieldId: String,
      labelText: String,
      required: Boolean,
      hint: Option[String],
      error: Option[String]
  )(control: Frag): Frag =
    div(cls := "field")(
      label(cls := "field__label", `for` := fieldId)(
        labelText,
        if required then span(cls := "field__req", attr("aria-hidden") := "true")("*") else emptyFrag
      ),
      control,
      hint.fold(emptyFrag)(text => p(cls := "field__hint", attr("id") := s"$fieldId-hint")(text)),
      error.fold(emptyFrag)(text => p(cls := "field__error", attr("id") := s"$fieldId-error")(icon(Icon.Alert, 14), text))
    )

  def textField(
      fieldId: String,
      labelText: String,
      value: String = "",
      hint: Option[String] = None,
      error: Option[String] = None,
      required: Boolean = true,
      inputType: String = "text",
      placeholderText: String = "",
      autocompleteToken: Option[String] = None,
      inputModeToken: Option[String] = None
  ): Frag =
    val base: Seq[Mod] = Seq(
      attr("id") := fieldId,
      attr("name") := fieldId,
      cls := (if error.isDefined then "input input--invalid" else "input"),
      attr("type") := inputType,
      attr("value") := value
    )
    val optional: Seq[Mod] =
      (if placeholderText.nonEmpty then Seq(attr("placeholder") := placeholderText) else Seq.empty) ++
        (if required then Seq(attr("required") := "required") else Seq.empty) ++
        autocompleteToken.map(token => attr("autocomplete") := token).toSeq ++
        inputModeToken.map(token => attr("inputmode") := token).toSeq
    fieldShell(fieldId, labelText, required, hint, error)(input((base ++ optional ++ errorModifiers(fieldId, hint, error))*))

  def passwordField(
      fieldId: String,
      labelText: String,
      hint: Option[String] = None,
      error: Option[String] = None,
      autocompleteToken: String = "current-password"
  ): Frag =
    val base: Seq[Mod] = Seq(
      attr("id") := fieldId,
      attr("name") := fieldId,
      cls := (if error.isDefined then "input input--invalid" else "input"),
      attr("type") := "password",
      attr("required") := "required",
      attr("autocomplete") := autocompleteToken
    )
    fieldShell(fieldId, labelText, required = true, hint, error)(
      div(cls := "input-with-action")(
        input((base ++ errorModifiers(fieldId, hint, error))*),
        button(
          cls := "btn btn--ghost btn--sm input-action",
          attr("type") := "button",
          attr("data-toggle-password") := fieldId,
          attr("aria-controls") := fieldId,
          attr("aria-pressed") := "false",
          attr("aria-label") := "Show password"
        )("Show")
      )
    )

  def selectField(
      fieldId: String,
      labelText: String,
      options: Seq[(String, String)],
      selectedValue: String = "",
      hint: Option[String] = None,
      error: Option[String] = None,
      placeholderText: Option[String] = None,
      required: Boolean = true
  ): Frag =
    val placeholderOption: Seq[Frag] = placeholderText
      .map(text =>
        Seq[Frag](
          option((Seq[Mod](attr("value") := "") ++ (if selectedValue.isEmpty then Seq[Mod](attr("selected") := "selected") else Seq.empty[Mod]))*)(text)
        )
      )
      .getOrElse(Seq.empty[Frag])
    val optionTags: Seq[Frag] = options.map { case (value, text) =>
      option((Seq[Mod](attr("value") := value) ++ (if value == selectedValue then Seq[Mod](attr("selected") := "selected") else Seq.empty[Mod]))*)(text)
    }
    val base: Seq[Mod] = Seq(
      attr("id") := fieldId,
      attr("name") := fieldId,
      cls := (if error.isDefined then "select select--invalid" else "select")
    )
    val requiredAttr: Seq[Mod] = if required then Seq(attr("required") := "required") else Seq.empty
    fieldShell(fieldId, labelText, required, hint, error)(
      select((base ++ requiredAttr ++ errorModifiers(fieldId, hint, error))*)((placeholderOption ++ optionTags)*)
    )

  def textAreaField(
      fieldId: String,
      labelText: String,
      value: String = "",
      rowsCount: Int = 6,
      hint: Option[String] = None,
      error: Option[String] = None,
      required: Boolean = true,
      code: Boolean = false
  ): Frag =
    val classes = (if code then "textarea textarea--code" else "textarea") + (if error.isDefined then " input--invalid" else "")
    val base: Seq[Mod] = Seq(
      attr("id") := fieldId,
      attr("name") := fieldId,
      attr("rows") := rowsCount.toString,
      cls := classes
    )
    val requiredAttr: Seq[Mod] = if required then Seq(attr("required") := "required") else Seq.empty
    fieldShell(fieldId, labelText, required, hint, error)(textarea((base ++ requiredAttr ++ errorModifiers(fieldId, hint, error))*)(value))

  def radioGroup(
      name: String,
      labelText: String,
      options: Seq[(String, String)],
      selectedValue: String,
      hint: Option[String] = None,
      error: Option[String] = None
  ): Frag =
    fieldset(cls := "field")(
      legend(cls := "field__label")(labelText),
      div(cls := "radio-group")(
        options.map { case (value, text) =>
          label(cls := "radio")(
            input((Seq[Mod](
              attr("type") := "radio",
              attr("name") := name,
              attr("id") := s"$name-$value",
              attr("value") := value
            ) ++ (if value == selectedValue then Seq[Mod](attr("checked") := "checked") else Seq.empty[Mod]))*),
            span(text)
          )
        }*
      ),
      hint.fold(emptyFrag)(text => p(cls := "field__hint", attr("id") := s"$name-hint")(text)),
      error.fold(emptyFrag)(text => p(cls := "field__error", attr("id") := s"$name-error")(icon(Icon.Alert, 14), text))
    )

  def submitButton(labelText: String, busyLabel: String, kind: String = "primary"): Frag =
    button(cls := s"btn btn--$kind", attr("type") := "submit", attr("data-busy-label") := busyLabel)(labelText)

  def deleteForm(action: String, session: AuthedSession, labelText: String, confirmText: String): Frag =
    form(attr("method") := "post", attr("action") := action, cls := "inline", attr("data-confirm") := confirmText)(
      csrfField(session),
      button(cls := "btn btn--danger btn--sm", attr("type") := "submit")(labelText)
    )

  // ---------------------------------------------------------------- tables

  def dataTable(headers: Seq[Frag], rows: Seq[Frag], modifier: String = ""): Frag =
    div(cls := "table-wrap")(
      table(cls := s"table $modifier".trim)(
        thead(tr(headers.map(cell => th(attr("scope") := "col")(cell))*))
        ,
        tbody(rows*)
      )
    )

  def metaList(items: Seq[(String, Frag)]): Frag =
    dl(cls := "meta-list")(
      items.flatMap { case (term, value) => Seq[Frag](dt(term), dd(value)) }*
    )

  def monospace(text: String): Frag = code(cls := "mono")(text)

  def serviceLink(id: java.util.UUID, name: String): Frag = a(cls := "link", href := s"/services/$id")(name)

  def timeCell(instant: Instant): Frag =
    time(attr("datetime") := instant.toString, attr("title") := Format.stamp(instant))(Format.relative(instant))
