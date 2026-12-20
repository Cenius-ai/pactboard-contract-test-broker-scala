package pactboard.http

import java.time.Instant

import io.circe.Json

import pactboard.domain.*
import pactboard.logic.{Integrations, Matrix}

/** Wire format for the documented JSON API. Field names are stable camelCase. */
object ApiJson:

  def instant(value: Instant): Json = Json.fromString(value.toString)

  def user(value: User): Json =
    Json.obj(
      "id" -> Json.fromString(value.id.toString),
      "email" -> Json.fromString(value.email),
      "displayName" -> Json.fromString(value.displayName),
      "createdAt" -> instant(value.createdAt)
    )

  def service(value: ServiceRow): Json =
    Json.obj(
      "id" -> Json.fromString(value.id.toString),
      "name" -> Json.fromString(value.name),
      "role" -> Json.fromString(value.role.dbValue),
      "repoUrl" -> value.repoUrl.fold(Json.Null)(Json.fromString),
      "description" -> value.description.fold(Json.Null)(Json.fromString),
      "createdAt" -> instant(value.createdAt),
      "updatedAt" -> instant(value.updatedAt)
    )

  def serviceSummary(value: ServiceSummary): Json =
    service(value.service).deepMerge(
      Json.obj(
        "consumerPacts" -> Json.fromInt(value.consumerPacts),
        "providerPacts" -> Json.fromInt(value.providerPacts),
        "deployments" -> Json.fromInt(value.deployments)
      )
    )

  def environment(value: EnvironmentRow): Json =
    Json.obj(
      "id" -> Json.fromString(value.id.toString),
      "name" -> Json.fromString(value.name),
      "displayOrder" -> Json.fromInt(value.displayOrder),
      "createdAt" -> instant(value.createdAt)
    )

  def verification(value: VerificationRow): Json =
    Json.obj(
      "id" -> Json.fromString(value.id.toString),
      "pactId" -> Json.fromString(value.pactId.toString),
      "providerVersion" -> Json.fromString(value.providerVersion),
      "success" -> Json.fromBoolean(value.success),
      "testResults" -> value.testResults.fold(Json.Null)(Json.fromString),
      "createdAt" -> instant(value.createdAt)
    )

  def pact(value: PactRow, withContent: Boolean = false): Json =
    val base = Json.obj(
      "id" -> Json.fromString(value.id.toString),
      "consumerServiceId" -> Json.fromString(value.consumerServiceId.toString),
      "providerServiceId" -> Json.fromString(value.providerServiceId.toString),
      "consumerVersion" -> Json.fromString(value.consumerVersion),
      "contentHash" -> Json.fromString(value.contentHash),
      "createdAt" -> instant(value.createdAt)
    )
    if withContent then base.deepMerge(Json.obj("contentJson" -> Json.fromString(value.contentJson))) else base

  def pactSummary(value: PactSummary, withContent: Boolean = false): Json =
    pact(value.pact, withContent).deepMerge(
      Json.obj(
        "consumerName" -> Json.fromString(value.consumerName),
        "providerName" -> Json.fromString(value.providerName),
        "active" -> Json.fromBoolean(value.active),
        "verificationCount" -> Json.fromInt(value.verificationCount),
        "latestVerification" -> value.latestVerification.fold(Json.Null)(verification)
      )
    )

  def deployment(value: DeploymentRow): Json =
    Json.obj(
      "id" -> Json.fromString(value.id.toString),
      "serviceId" -> Json.fromString(value.serviceId.toString),
      "environmentId" -> Json.fromString(value.environmentId.toString),
      "version" -> Json.fromString(value.version),
      "deployedAt" -> instant(value.deployedAt),
      "createdAt" -> instant(value.createdAt)
    )

  def integration(value: Integration): Json =
    Json.obj(
      "counterpartId" -> Json.fromString(value.counterpartId.toString),
      "counterpartName" -> Json.fromString(value.counterpartName),
      "direction" -> Json.fromString(value.direction match
        case IntegrationDirection.Consumes => "consumes-from"
        case IntegrationDirection.Provides => "provides-to"
      ),
      "latestConsumerVersion" -> Json.fromString(value.latestConsumerVersion),
      "pactCount" -> Json.fromInt(value.pactCount),
      "latestVerification" -> value.latestVerification.fold(Json.Null)(verification)
    )

  def integrations(value: ServiceIntegrations): Json =
    Json.obj(
      "consumesFrom" -> Json.fromValues(value.consumesFrom.map(integration)),
      "providesTo" -> Json.fromValues(value.providesTo.map(integration))
    )

  def deployCheck(value: DeployCheck): Json =
    Json.obj(
      "direction" -> Json.fromString(value.direction),
      "counterpartName" -> Json.fromString(value.counterpartName),
      "counterpartVersion" -> value.counterpartVersion.fold(Json.Null)(Json.fromString),
      "passed" -> Json.fromBoolean(value.passed),
      "detail" -> Json.fromString(value.detail),
      "verificationId" -> value.verificationId.fold(Json.Null)(id => Json.fromString(id.toString))
    )

  def canIDeploy(value: CanIDeployResult): Json =
    Json.obj(
      "serviceId" -> Json.fromString(value.serviceId.toString),
      "serviceName" -> Json.fromString(value.serviceName),
      "environmentId" -> Json.fromString(value.environmentId.toString),
      "environmentName" -> Json.fromString(value.environmentName),
      "version" -> Json.fromString(value.version),
      "allowed" -> Json.fromBoolean(value.allowed),
      "verdict" -> Json.fromString(if value.allowed then "pass" else "fail"),
      "blockingReasons" -> Json.fromValues(value.blockingReasons.map(Json.fromString)),
      "passingNotes" -> Json.fromValues(value.passingNotes.map(Json.fromString)),
      "consideredVerificationIds" -> Json.fromValues(value.verificationIds.map(id => Json.fromString(id.toString))),
      "checks" -> Json.fromValues(value.checks.map(deployCheck))
    )

  def matrix(value: MatrixData): Json =
    Json.obj(
      "provider" -> value.provider.fold(Json.Null)(service),
      "providerVersions" -> Json.fromValues(value.providerVersions.map(Json.fromString)),
      "rows" -> Json.fromValues(value.rows.map { row =>
        Json.obj(
          "consumerService" -> Json.fromString(row.consumerName),
          "consumerVersion" -> Json.fromString(row.consumerVersion),
          "pactId" -> Json.fromString(row.pactId.toString),
          "cells" -> Json.fromValues(row.cells.map { case (version, verificationRow) =>
            Json.obj(
              "providerVersion" -> Json.fromString(version),
              "verification" -> verificationRow.fold(Json.Null)(verification)
            )
          })
        )
      })
    )

  def dashboard(value: DashboardData): Json =
    Json.obj(
      "services" -> Json.fromValues(value.services.map(service)),
      "selectedService" -> value.selected.fold(Json.Null)(service),
      "stats" -> Json.obj(
        "services" -> Json.fromInt(value.stats.services),
        "pacts" -> Json.fromInt(value.stats.pacts),
        "activePacts" -> Json.fromInt(value.stats.activePacts),
        "verifications" -> Json.fromInt(value.stats.verifications),
        "environments" -> Json.fromInt(value.stats.environments),
        "allowedEnvironments" -> Json.fromInt(value.stats.allowedEnvironments),
        "blockedEnvironments" -> Json.fromInt(value.stats.blockedEnvironments)
      ),
      "environments" -> Json.fromValues(value.environments.map { row =>
        Json.obj(
          "environment" -> environment(row.environment),
          "status" -> Json.fromString(row.status match
            case DashboardStatus.Allowed     => "allowed"
            case DashboardStatus.Blocked     => "blocked"
            case DashboardStatus.NotDeployed => "not_deployed"
          ),
          "deployedVersion" -> row.latestDeployment.fold(Json.Null)(d => Json.fromString(d.version)),
          "deployedAt" -> row.latestDeployment.fold(Json.Null)(d => instant(d.deployedAt)),
          "verdict" -> row.check.fold(Json.Null)(canIDeploy)
        )
      }),
      "recentPacts" -> Json.fromValues(value.recentPacts.map(pactSummary(_))),
      "recentVerifications" -> Json.fromValues(value.recentVerifications.map { case (verificationRow, summary) =>
        verification(verificationRow).deepMerge(
          Json.obj(
            "consumerName" -> Json.fromString(summary.consumerName),
            "providerName" -> Json.fromString(summary.providerName),
            "consumerVersion" -> Json.fromString(summary.pact.consumerVersion)
          )
        )
      })
    )
