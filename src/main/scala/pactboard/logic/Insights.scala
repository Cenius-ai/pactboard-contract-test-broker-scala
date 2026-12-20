package pactboard.logic

import java.sql.Connection
import java.util.UUID

import pactboard.domain.*
import pactboard.repo.{EnvironmentRepository, PactRepository, ServiceRepository, VerificationRepository}
import pactboard.util.VersionOrdering

/** Integration lists derived from active pacts only (D14 / F9). */
object Integrations:

  def forService(conn: Connection, service: ServiceRow): ServiceIntegrations =
    val names = ServiceRepository.list(conn).map(row => row.id -> row.name).toMap
    val consumesPacts = PactRepository.activeForConsumer(conn, service.id)
    val providesPacts = PactRepository.activeForProvider(conn, service.id)
    val latest = VerificationRepository.latestForPacts(conn, (consumesPacts ++ providesPacts).map(_.id))

    ServiceIntegrations(
      consumesFrom = group(consumesPacts, _.providerServiceId, IntegrationDirection.Consumes, names, latest),
      providesTo = group(providesPacts, _.consumerServiceId, IntegrationDirection.Provides, names, latest)
    )

  private def group(
      pacts: List[PactRow],
      counterpartOf: PactRow => UUID,
      direction: IntegrationDirection,
      names: Map[UUID, String],
      latest: Map[UUID, VerificationRow]
  ): List[Integration] =
    pacts
      .groupBy(counterpartOf)
      .toList
      .map { case (counterpartId, group) =>
        val newest = group.maxBy(pact => (pact.createdAt, pact.id.toString))
        Integration(
          counterpartId = counterpartId,
          counterpartName = names.getOrElse(counterpartId, "unknown service"),
          direction = direction,
          latestConsumerVersion = group.map(_.consumerVersion).sorted(using VersionOrdering).lastOption.getOrElse(newest.consumerVersion),
          pactCount = group.map(_.consumerVersion).distinct.size,
          latestVerification = group.flatMap(pact => latest.get(pact.id)).maxByOption(v => (v.createdAt, v.id.toString))
        )
      }
      .sortBy(_.counterpartName.toLowerCase)

/** Provider-centric verification matrix (D6 / F5). */
object Matrix:

  def build(conn: Connection, provider: Option[ServiceRow]): MatrixData =
    provider match
      case None => MatrixData(None, Nil, Nil, 0)
      case Some(service) =>
        val names = ServiceRepository.list(conn).map(row => row.id -> row.name).toMap
        val active = PactRepository.activeForProvider(conn, service.id)
        val verifications = VerificationRepository.listForPacts(conn, active.map(_.id))
        val providerVersions = verifications.map(_.providerVersion).distinct.sorted(using VersionOrdering)
        val latestByCell: Map[(UUID, String), VerificationRow] =
          verifications
            .groupBy(v => (v.pactId, v.providerVersion))
            .view
            .mapValues(rows => rows.maxBy(v => (v.createdAt, v.id.toString)))
            .toMap
        val rows = active
          .sortBy(pact => (names.getOrElse(pact.consumerServiceId, "").toLowerCase, pact.consumerVersion))(using
            Ordering.Tuple2(Ordering.String, VersionOrdering)
          )
          .map { pact =>
            MatrixRow(
              consumerName = names.getOrElse(pact.consumerServiceId, "unknown consumer"),
              consumerVersion = pact.consumerVersion,
              pactId = pact.id,
              cells = providerVersions.map(version => version -> latestByCell.get((pact.id, version)))
            )
          }
        MatrixData(Some(service), providerVersions, rows, latestByCell.size)

/** Dashboard: selected service, ordered environments, computed verdicts (D13 / F8). */
object Dashboard:

  def load(conn: Connection, serviceId: Option[UUID]): DashboardData =
    val services = ServiceRepository.list(conn)
    val selected = serviceId.flatMap(id => services.find(_.id == id)).orElse(services.headOption)
    val environments = EnvironmentRepository.list(conn)
    val names = services.map(service => service.id -> service.name).toMap
    val latestDeployments = pactboard.repo.DeploymentRepository.allLatest(conn)

    val environmentRows = environments.map { environment =>
      selected match
        case None => DashboardEnvironment(environment, None, None)
        case Some(service) =>
          val deployment = latestDeployments.get((service.id, environment.id))
          val check = deployment.map(row => CanIDeploy.evaluate(conn, service, environment, row.version, names))
          DashboardEnvironment(environment, deployment, check)
    }

    val summaries = PactRepository.summaries(conn, None, None, 200)
    val summaryByPact = summaries.map(summary => summary.pact.id -> summary).toMap
    val recentVerifications = VerificationRepository
      .recent(conn, 6)
      .flatMap(verification => summaryByPact.get(verification.pactId).map(summary => verification -> summary))

    DashboardData(
      services = services,
      selected = selected,
      environments = environmentRows,
      recentPacts = summaries.take(6),
      recentVerifications = recentVerifications,
      stats = DashboardStats(
        services = services.size,
        activePacts = PactRepository.activeIds(conn).size,
        pacts = PactRepository.count(conn),
        verifications = VerificationRepository.count(conn),
        environments = environments.size,
        allowedEnvironments = environmentRows.count(_.status == DashboardStatus.Allowed),
        blockedEnvironments = environmentRows.count(_.status == DashboardStatus.Blocked)
      )
    )
