package pactboard.logic

import java.sql.Connection
import java.util.UUID

import pactboard.domain.*
import pactboard.repo.{DeploymentRepository, PactRepository, ServiceRepository, VerificationRepository}
import pactboard.util.Format

/**
 * Role-aware can-i-deploy evaluation (D7).
 *
 * Consumer direction: for every active pact the service publishes for the
 * requested version, the provider deployed in the environment must have a
 * successful latest verification for that pact at the deployed version.
 * Provider direction: for every consumer that has an active pact against this
 * service and is deployed in the environment, the requested provider version
 * must have a successful latest verification.
 */
object CanIDeploy:

  def evaluate(conn: Connection, service: ServiceRow, environment: EnvironmentRow, version: String): CanIDeployResult =
    val names = ServiceRepository.list(conn).map(row => row.id -> row.name).toMap
    evaluate(conn, service, environment, version, names)

  def evaluate(
      conn: Connection,
      service: ServiceRow,
      environment: EnvironmentRow,
      version: String,
      names: Map[UUID, String]
  ): CanIDeployResult =
    val deployedHere = DeploymentRepository.latestInEnvironment(conn, environment.id)
    val checks = List.newBuilder[DeployCheck]

    if service.role.consumes then checks ++= consumerChecks(conn, service, environment, version, names, deployedHere)
    if service.role.provides then checks ++= providerChecks(conn, service, environment, version, names, deployedHere)

    CanIDeployResult(
      serviceId = service.id,
      serviceName = service.name,
      environmentId = environment.id,
      environmentName = environment.name,
      version = version,
      checks = checks.result()
    )

  private def consumerChecks(
      conn: Connection,
      service: ServiceRow,
      environment: EnvironmentRow,
      version: String,
      names: Map[UUID, String],
      deployedHere: Map[UUID, DeploymentRow]
  ): List[DeployCheck] =
    val pacts = PactRepository.activeForConsumerVersion(conn, service.id, version)
    if pacts.isEmpty then
      List(
        DeployCheck(
          direction = "consumer",
          counterpartName = service.name,
          counterpartVersion = Some(version),
          passed = true,
          detail = s"No pacts are published for ${service.name} $version, so no consumer verification applies.",
          verificationId = None
        )
      )
    else
      pacts.map { pact =>
        val providerName = names.getOrElse(pact.providerServiceId, "unknown provider")
        deployedHere.get(pact.providerServiceId) match
          case None =>
            DeployCheck(
              direction = "consumer",
              counterpartName = providerName,
              counterpartVersion = None,
              passed = true,
              detail = s"$providerName is not deployed in ${environment.name}; no verification required yet.",
              verificationId = None
            )
          case Some(deployment) =>
            VerificationRepository.latest(conn, pact.id, deployment.version) match
              case Some(verification) if verification.success =>
                DeployCheck(
                  direction = "consumer",
                  counterpartName = providerName,
                  counterpartVersion = Some(deployment.version),
                  passed = true,
                  detail = s"$providerName ${deployment.version} passed verification of ${service.name} $version (${Format.relative(verification.createdAt)}).",
                  verificationId = Some(verification.id)
                )
              case Some(verification) =>
                DeployCheck(
                  direction = "consumer",
                  counterpartName = providerName,
                  counterpartVersion = Some(deployment.version),
                  passed = false,
                  detail = s"Latest verification of $providerName ${deployment.version} against ${service.name} $version failed ${Format.relative(verification.createdAt)}.",
                  verificationId = Some(verification.id)
                )
              case None =>
                DeployCheck(
                  direction = "consumer",
                  counterpartName = providerName,
                  counterpartVersion = Some(deployment.version),
                  passed = false,
                  detail = s"No verification for $providerName ${deployment.version} against ${service.name} $version. Record one before deploying.",
                  verificationId = None
                )
      }

  private def providerChecks(
      conn: Connection,
      service: ServiceRow,
      environment: EnvironmentRow,
      version: String,
      names: Map[UUID, String],
      deployedHere: Map[UUID, DeploymentRow]
  ): List[DeployCheck] =
    val pacts = PactRepository.activeForProvider(conn, service.id)
    if pacts.isEmpty then
      List(
        DeployCheck(
          direction = "provider",
          counterpartName = service.name,
          counterpartVersion = Some(version),
          passed = true,
          detail = s"No consumer publishes a pact against ${service.name}, so no provider verification applies.",
          verificationId = None
        )
      )
    else
      pacts.groupBy(_.consumerServiceId).toList.sortBy { case (consumerId, _) => names.getOrElse(consumerId, "") }.flatMap {
        case (consumerId, consumerPacts) =>
          val consumerName = names.getOrElse(consumerId, "unknown consumer")
          deployedHere.get(consumerId) match
            case None =>
              List(
                DeployCheck(
                  direction = "provider",
                  counterpartName = consumerName,
                  counterpartVersion = None,
                  passed = true,
                  detail = s"$consumerName is not deployed in ${environment.name}; no verification required yet.",
                  verificationId = None
                )
              )
            case Some(deployment) =>
              consumerPacts.sortBy(_.consumerVersion).map { pact =>
                VerificationRepository.latest(conn, pact.id, version) match
                  case Some(verification) if verification.success =>
                    DeployCheck(
                      direction = "provider",
                      counterpartName = consumerName,
                      counterpartVersion = Some(deployment.version),
                      passed = true,
                      detail = s"$consumerName ${pact.consumerVersion} verified against ${service.name} $version (${Format.relative(verification.createdAt)}).",
                      verificationId = Some(verification.id)
                    )
                  case Some(verification) =>
                    DeployCheck(
                      direction = "provider",
                      counterpartName = consumerName,
                      counterpartVersion = Some(deployment.version),
                      passed = false,
                      detail = s"Latest verification of $consumerName ${pact.consumerVersion} against ${service.name} $version failed ${Format.relative(verification.createdAt)}.",
                      verificationId = Some(verification.id)
                    )
                  case None =>
                    DeployCheck(
                      direction = "provider",
                      counterpartName = consumerName,
                      counterpartVersion = Some(deployment.version),
                      passed = false,
                      detail = s"No verification of $consumerName ${pact.consumerVersion} against ${service.name} $version. Record one before deploying.",
                      verificationId = None
                    )
              }
      }
