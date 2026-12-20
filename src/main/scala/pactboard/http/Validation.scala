package pactboard.http

import java.util.UUID

import io.circe.{Json, parser}

import pactboard.domain.ServiceRole

final case class ServiceInput(name: String, role: ServiceRole, repoUrl: Option[String], description: Option[String])

final case class PactInput(consumerId: UUID, providerId: UUID, consumerVersion: String, content: String)

final case class VerificationInput(pactId: UUID, providerVersion: String, success: Boolean, testResults: Option[String])

final case class DeploymentInput(serviceId: UUID, environmentId: UUID, version: String)

final case class LoginInput(email: String, password: String)

/**
 * Server-side validation for every write (NFR: 422 with a field map). Both the
 * HTML forms and the JSON API go through these functions so the rules cannot drift.
 */
object Validation:

  private val NamePattern    = "^[A-Za-z0-9][A-Za-z0-9 ._-]{1,79}$".r
  private val VersionPattern = "^[A-Za-z0-9][A-Za-z0-9 ._+-]{0,79}$".r

  private val MaxDescription = 2000
  private val MaxRepoUrl     = 400
  private val MaxPactJson    = 200_000
  private val MaxResults     = 4000

  def login(emailRaw: String, passwordRaw: String): Either[Map[String, String], LoginInput] =
    var errors = Map.empty[String, String]
    val email = emailRaw.trim
    if email.isEmpty then errors += "email" -> "Email is required."
    else if email.length > 255 then errors += "email" -> "Email must be 255 characters or fewer."
    else if !email.contains("@") then errors += "email" -> "Enter a valid email address."
    val password = passwordRaw
    if password.isEmpty then errors += "password" -> "Password is required."
    if errors.isEmpty then Right(LoginInput(email, password)) else Left(errors)

  def service(nameRaw: String, roleRaw: String, repoRaw: String, descriptionRaw: String): Either[Map[String, String], ServiceInput] =
    var errors = Map.empty[String, String]

    val name = nameRaw.trim
    if name.isEmpty then errors += "name" -> "Service name is required."
    else if !NamePattern.matches(name) then
      errors += "name" -> "Use 2-80 characters: letters, numbers, spaces, dots, dashes or underscores."

    val role = ServiceRole.parse(roleRaw) match
      case Some(value) => value
      case None =>
        errors += "role" -> "Choose Consumer, Provider or Both."
        ServiceRole.Both

    val repo = Option(repoRaw.trim).filter(_.nonEmpty)
    repo.foreach { value =>
      if value.length > MaxRepoUrl then errors += "repoUrl" -> s"Repository URL must be $MaxRepoUrl characters or fewer."
      else if value.contains("://") && !value.startsWith("http://") && !value.startsWith("https://") then
        errors += "repoUrl" -> "Repository URL must start with http:// or https://."
      else if value.exists(_.isWhitespace) then errors += "repoUrl" -> "Repository URL cannot contain spaces."
    }

    val description = Option(descriptionRaw.trim).filter(_.nonEmpty)
    description.foreach { value =>
      if value.length > MaxDescription then errors += "description" -> s"Description must be $MaxDescription characters or fewer."
    }

    if errors.isEmpty then Right(ServiceInput(name, role, repo, description)) else Left(errors)

  def pact(consumerRaw: String, providerRaw: String, versionRaw: String, contentRaw: String): Either[Map[String, String], PactInput] =
    var errors = Map.empty[String, String]

    val consumerId = parseUuid(consumerRaw).getOrElse {
      errors += "consumerServiceId" -> "Choose the consumer service publishing this pact."
      UUID.fromString("00000000-0000-0000-0000-000000000000")
    }
    val providerId = parseUuid(providerRaw).getOrElse {
      errors += "providerServiceId" -> "Choose the provider service this pact targets."
      UUID.fromString("00000000-0000-0000-0000-000000000000")
    }
    if consumerId == providerId && errors.isEmpty then
      errors += "providerServiceId" -> "A pact needs two different services."

    val version = versionRaw.trim
    if version.isEmpty then errors += "consumerVersion" -> "Consumer version is required."
    else if !VersionPattern.matches(version) then
      errors += "consumerVersion" -> "Use 1-80 characters: letters, numbers, dots, dashes, plus signs or underscores."

    val content = contentRaw.trim
    if content.isEmpty then errors += "contentJson" -> "Paste the pact JSON document."
    else if content.length > MaxPactJson then errors += "contentJson" -> s"Pact JSON must be smaller than ${MaxPactJson / 1000} KB."
    else
      parser.parse(content) match
        case Left(_)          => errors += "contentJson" -> "That is not valid JSON."
        case Right(value) if !value.isObject => errors += "contentJson" -> "The pact document must be a JSON object."
        case Right(_)         => ()

    if errors.isEmpty then Right(PactInput(consumerId, providerId, version, content)) else Left(errors)

  def verification(pactRaw: String, versionRaw: String, successRaw: String, resultsRaw: String): Either[Map[String, String], VerificationInput] =
    var errors = Map.empty[String, String]

    val pactId = parseUuid(pactRaw).getOrElse {
      errors += "pactId" -> "Choose the pact being verified."
      UUID.fromString("00000000-0000-0000-0000-000000000000")
    }

    val version = versionRaw.trim
    if version.isEmpty then errors += "providerVersion" -> "Provider version is required."
    else if !VersionPattern.matches(version) then
      errors += "providerVersion" -> "Use 1-80 characters: letters, numbers, dots, dashes, plus signs or underscores."

    val success = successRaw.trim.toLowerCase match
      case "pass" | "passed" | "true" | "success" => true
      case "fail" | "failed" | "false"            => false
      case _ =>
        errors += "success" -> "Record the result as passed or failed."
        false

    val results = Option(resultsRaw.trim).filter(_.nonEmpty)
    results.foreach { value =>
      if value.length > MaxResults then errors += "testResults" -> s"Test results must be $MaxResults characters or fewer."
    }

    if errors.isEmpty then Right(VerificationInput(pactId, version, success, results)) else Left(errors)

  def deployment(serviceRaw: String, environmentRaw: String, versionRaw: String): Either[Map[String, String], DeploymentInput] =
    var errors = Map.empty[String, String]

    val serviceId = parseUuid(serviceRaw).getOrElse {
      errors += "serviceId" -> "Choose the service being deployed."
      UUID.fromString("00000000-0000-0000-0000-000000000000")
    }
    val environmentId = parseUuid(environmentRaw).getOrElse {
      errors += "environmentId" -> "Choose the environment."
      UUID.fromString("00000000-0000-0000-0000-000000000000")
    }

    val version = versionRaw.trim
    if version.isEmpty then errors += "version" -> "Version is required."
    else if !VersionPattern.matches(version) then
      errors += "version" -> "Use 1-80 characters: letters, numbers, dots, dashes, plus signs or underscores."

    if errors.isEmpty then Right(DeploymentInput(serviceId, environmentId, version)) else Left(errors)

  def parseUuid(raw: String): Option[UUID] =
    try Option(UUID.fromString(raw.trim)).filter(_.toString.nonEmpty)
    catch case _: IllegalArgumentException => None

  def jsonText(json: Json, field: String): String =
    json.hcursor.get[String](field).getOrElse("")
