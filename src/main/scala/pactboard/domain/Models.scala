package pactboard.domain

import java.time.Instant
import java.util.UUID

/** Which side of a contract a registered service participates on. */
enum ServiceRole(val dbValue: String, val label: String):
  case Consumer extends ServiceRole("consumer", "Consumer")
  case Provider extends ServiceRole("provider", "Provider")
  case Both     extends ServiceRole("both", "Both")

  def consumes: Boolean = this match
    case Consumer | Both => true
    case Provider        => false

  def provides: Boolean = this match
    case Provider | Both => true
    case Consumer        => false

object ServiceRole:
  val all: List[ServiceRole] = List(Consumer, Provider, Both)

  def parse(value: String): Option[ServiceRole] =
    val normalized = value.trim.toLowerCase
    all.find(_.dbValue == normalized)

  def fromDb(value: String): ServiceRole =
    parse(value).getOrElse(Both)

final case class User(id: UUID, email: String, displayName: String, createdAt: Instant)

final case class SessionRow(
    id: UUID,
    csrfToken: String,
    userId: UUID,
    expiresAt: Instant,
    createdAt: Instant
)

final case class ServiceRow(
    id: UUID,
    name: String,
    role: ServiceRole,
    repoUrl: Option[String],
    description: Option[String],
    createdAt: Instant,
    updatedAt: Instant
)

final case class EnvironmentRow(
    id: UUID,
    name: String,
    displayOrder: Int,
    createdAt: Instant
)

final case class PactRow(
    id: UUID,
    consumerServiceId: UUID,
    providerServiceId: UUID,
    consumerVersion: String,
    contentHash: String,
    contentJson: String,
    createdAt: Instant
)

final case class VerificationRow(
    id: UUID,
    pactId: UUID,
    providerVersion: String,
    success: Boolean,
    testResults: Option[String],
    createdAt: Instant
)

final case class DeploymentRow(
    id: UUID,
    serviceId: UUID,
    environmentId: UUID,
    version: String,
    deployedAt: Instant,
    createdAt: Instant
)

/** A service plus the reference counts shown in the registry table. */
final case class ServiceSummary(
    service: ServiceRow,
    consumerPacts: Int,
    providerPacts: Int,
    deployments: Int
)

/** A pact row enriched with the names and latest verification the UI/API needs. */
final case class PactSummary(
    pact: PactRow,
    consumerName: String,
    providerName: String,
    active: Boolean,
    verificationCount: Int,
    latestVerification: Option[VerificationRow]
)

/** One endpoint of a service's integration list, derived from active pacts. */
final case class Integration(
    counterpartId: UUID,
    counterpartName: String,
    direction: IntegrationDirection,
    latestConsumerVersion: String,
    pactCount: Int,
    latestVerification: Option[VerificationRow]
)

enum IntegrationDirection(val label: String):
  case Consumes extends IntegrationDirection("Consumes from")
  case Provides extends IntegrationDirection("Provides to")

final case class ServiceIntegrations(consumesFrom: List[Integration], providesTo: List[Integration]):
  def isEmpty: Boolean = consumesFrom.isEmpty && providesTo.isEmpty

/** Outcome of one direction of a can-i-deploy evaluation. */
final case class DeployCheck(
    direction: String,
    counterpartName: String,
    counterpartVersion: Option[String],
    passed: Boolean,
    detail: String,
    verificationId: Option[UUID]
)

final case class CanIDeployResult(
    serviceId: UUID,
    serviceName: String,
    environmentId: UUID,
    environmentName: String,
    version: String,
    checks: List[DeployCheck]
):
  def blockingReasons: List[String] = checks.filterNot(_.passed).map(_.detail)
  def passingNotes: List[String]   = checks.filter(_.passed).map(_.detail)
  def allowed: Boolean             = blockingReasons.isEmpty
  def verificationIds: List[UUID]  = checks.flatMap(_.verificationId)

/** One environment row on the dashboard: deployment plus computed verdict. */
final case class DashboardEnvironment(
    environment: EnvironmentRow,
    latestDeployment: Option[DeploymentRow],
    check: Option[CanIDeployResult]
):
  def status: DashboardStatus = (latestDeployment, check) match
    case (None, _)                       => DashboardStatus.NotDeployed
    case (Some(_), Some(result)) if result.allowed => DashboardStatus.Allowed
    case (Some(_), Some(_))              => DashboardStatus.Blocked
    case (Some(_), None)                 => DashboardStatus.NotDeployed

enum DashboardStatus(val label: String):
  case Allowed     extends DashboardStatus("Allowed")
  case Blocked     extends DashboardStatus("Blocked")
  case NotDeployed extends DashboardStatus("Not deployed")

final case class DashboardStats(
    services: Int,
    activePacts: Int,
    pacts: Int,
    verifications: Int,
    environments: Int,
    allowedEnvironments: Int,
    blockedEnvironments: Int
)

final case class DashboardData(
    services: List[ServiceRow],
    selected: Option[ServiceRow],
    environments: List[DashboardEnvironment],
    recentPacts: List[PactSummary],
    recentVerifications: List[(VerificationRow, PactSummary)],
    stats: DashboardStats
)

final case class MatrixRow(
    consumerName: String,
    consumerVersion: String,
    pactId: UUID,
    cells: List[(String, Option[VerificationRow])]
)

final case class MatrixData(
    provider: Option[ServiceRow],
    providerVersions: List[String],
    rows: List[MatrixRow],
    verifiedCells: Int
):
  def isEmpty: Boolean = rows.isEmpty
