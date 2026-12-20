package pactboard.db

import java.security.MessageDigest
import java.sql.Connection
import java.time.temporal.ChronoUnit
import java.time.Instant
import java.util.UUID

import pactboard.auth.AuthService
import pactboard.domain.*
import pactboard.repo.*

/**
 * Deterministic demo data. The seed is idempotent: the demo user is ensured on
 * every boot, and the contract fixtures are inserted only when the registry is
 * empty. Every timestamp is relative to boot time so the data always looks recent.
 */
object Seed:

  final case class Outcome(demoUserCreated: Boolean, registrySeeded: Boolean)

  private val demoEmail = "cenius@cenius.ai"
  private val demoPassword = "cenius"
  private val demoDisplayName = "Cenius Demo"

  private def id(key: String): UUID = UUID.nameUUIDFromBytes(s"pactboard:$key".getBytes("UTF-8"))

  def run(db: Db, auth: AuthService, now: Instant = Instant.now()): Outcome =
    db.transaction { conn =>
      val userCreated = ensureDemoUser(conn, auth, now)
      val seeded = if ServiceRepository.list(conn).isEmpty then
        seedRegistry(conn, now)
        true
      else false
      Outcome(userCreated, seeded)
    }

  private def ensureDemoUser(conn: Connection, auth: AuthService, now: Instant): Boolean =
    UserRepository.findByEmail(conn, demoEmail) match
      case Some(_) => false
      case None =>
        UserRepository.create(
          conn,
          User(id("user:cenius"), demoEmail, demoDisplayName, now.minus(90, ChronoUnit.DAYS)),
          auth.hashPassword(demoPassword)
        )
        true

  // ---------------------------------------------------------------- services

  private final case class ServiceSeed(name: String, role: ServiceRole, repo: String, description: String)

  private val services: List[ServiceSeed] = List(
    ServiceSeed(
      "analytics-pipeline",
      ServiceRole.Consumer,
      "https://github.com/pactboard-demo/analytics-pipeline",
      "Streams order and payment events into the warehouse, so every consumer contract it relies on must be verified before a release."
    ),
    ServiceSeed(
      "checkout-web",
      ServiceRole.Consumer,
      "https://github.com/pactboard-demo/checkout-web",
      "Storefront checkout experience. Depends on orders, pricing and payments over HTTP."
    ),
    ServiceSeed(
      "identity-service",
      ServiceRole.Provider,
      "https://github.com/pactboard-demo/identity-service",
      "Token issuance and session introspection for the platform."
    ),
    ServiceSeed(
      "inventory-service",
      ServiceRole.Both,
      "https://github.com/pactboard-demo/inventory-service",
      "Stock levels and reservations; consumes payments webhooks and serves shipments."
    ),
    ServiceSeed(
      "legacy-sync-bridge",
      ServiceRole.Both,
      "https://github.com/pactboard-demo/legacy-sync-bridge",
      "Bridges the legacy ERP feed into the modern orders API."
    ),
    ServiceSeed(
      "notification-worker",
      ServiceRole.Consumer,
      "https://github.com/pactboard-demo/notification-worker",
      "Sends shipment and delivery notifications from queued events."
    ),
    ServiceSeed(
      "orders-api",
      ServiceRole.Both,
      "https://github.com/pactboard-demo/orders-api",
      "Order lifecycle service. Consumers: storefront and analytics. Providers: payments and inventory."
    ),
    ServiceSeed(
      "payments-api",
      ServiceRole.Both,
      "https://github.com/pactboard-demo/payments-api",
      "Card authorisation and refunds; calls inventory to reserve stock."
    ),
    ServiceSeed(
      "pricing-service",
      ServiceRole.Provider,
      "https://github.com/pactboard-demo/pricing-service",
      "Price books, promotions and tax calculation."
    ),
    ServiceSeed(
      "shipments-api",
      ServiceRole.Both,
      "https://github.com/pactboard-demo/shipments-api",
      "Carrier booking and tracking; consumes inventory availability."
    )
  )

  // ------------------------------------------------------------ environments

  private val environments: List[(String, Int)] =
    List("dev" -> 10, "staging" -> 20, "canary" -> 25, "production" -> 30)

  // -------------------------------------------------------------------- pacts

  private final case class Interaction(description: String, method: String, path: String, status: Int, body: String)

  private def pactJson(consumer: String, provider: String, interactions: List[Interaction]): String =
    val rendered = interactions
      .map { interaction =>
        s"""    {
           |      "description": "${interaction.description}",
           |      "request": { "method": "${interaction.method}", "path": "${interaction.path}" },
           |      "response": {
           |        "status": ${interaction.status},
           |        "headers": { "Content-Type": "application/json" },
           |        "body": ${interaction.body}
           |      }
           |    }""".stripMargin
      }
      .mkString(",\n")
    s"""{
       |  "consumer": { "name": "$consumer" },
       |  "provider": { "name": "$provider" },
       |  "interactions": [
       |$rendered
       |  ],
       |  "metadata": { "pactSpecification": { "version": "3.0.0" } }
       |}""".stripMargin

  private final case class PactSeed(
      key: String,
      consumer: String,
      provider: String,
      consumerVersion: String,
      createdAt: Instant,
      interactions: List[Interaction]
  )

  private def ordersSummary(consumer: String): Interaction =
    Interaction(
      "a request for an order summary",
      "GET",
      "/orders/ord_5211/summary",
      200,
      """{ "id": "ord_5211", "totalCents": 12999, "status": "confirmed", "currency": "USD" }"""
    )

  private def pactSeeds(now: Instant): List[PactSeed] = List(
    PactSeed(
      "pact:checkout-orders-142",
      "checkout-web",
      "orders-api",
      "1.4.2",
      now.minus(2, ChronoUnit.DAYS),
      List(
        ordersSummary("checkout-web"),
        Interaction("a request to place an order", "POST", "/orders", 201, """{ "id": "ord_5211", "status": "confirmed" }""")
      )
    ),
    PactSeed(
      "pact:checkout-orders-139",
      "checkout-web",
      "orders-api",
      "1.3.9",
      now.minus(26, ChronoUnit.DAYS),
      List(ordersSummary("checkout-web"))
    ),
    PactSeed(
      "pact:checkout-pricing-120",
      "checkout-web",
      "pricing-service",
      "1.2.0",
      now.minus(31, ChronoUnit.DAYS),
      List(
        Interaction(
          "a request for a price quote",
          "GET",
          "/prices/quote?sku=SKU-8841",
          200,
          """{ "sku": "SKU-8841", "amountCents": 4599, "currency": "USD", "taxIncluded": true }"""
        )
      )
    ),
    PactSeed(
      "pact:orders-payments-210",
      "orders-api",
      "payments-api",
      "2.1.0",
      now.minus(4, ChronoUnit.DAYS),
      List(
        Interaction(
          "an authorisation request",
          "POST",
          "/payments/authorise",
          201,
          """{ "paymentId": "pay_7781", "status": "authorised", "amountCents": 12999 }"""
        ),
        Interaction("a refund request", "POST", "/payments/refund", 202, """{ "refundId": "ref_3312", "status": "accepted" }""")
      )
    ),
    PactSeed(
      "pact:orders-payments-210-republish",
      "orders-api",
      "payments-api",
      "2.1.0",
      now.minus(3, ChronoUnit.DAYS),
      List(
        Interaction(
          "an authorisation request",
          "POST",
          "/payments/authorise",
          201,
          """{ "paymentId": "pay_7781", "status": "authorised", "amountCents": 12999, "captureMode": "manual" }"""
        ),
        Interaction("a refund request", "POST", "/payments/refund", 202, """{ "refundId": "ref_3312", "status": "accepted" }""")
      )
    ),
    PactSeed(
      "pact:orders-payments-204",
      "orders-api",
      "payments-api",
      "2.0.4",
      now.minus(38, ChronoUnit.DAYS),
      List(
        Interaction(
          "an authorisation request",
          "POST",
          "/payments/authorise",
          201,
          """{ "paymentId": "pay_7781", "status": "authorised", "amountCents": 12999 }"""
        )
      )
    ),
    PactSeed(
      "pact:orders-inventory-210",
      "orders-api",
      "inventory-service",
      "2.1.0",
      now.minus(5, ChronoUnit.DAYS),
      List(
        Interaction(
          "a stock reservation",
          "POST",
          "/reservations",
          201,
          """{ "reservationId": "res_4420", "sku": "SKU-8841", "quantity": 2, "expiresAt": "2026-12-01T10:00:00Z" }"""
        )
      )
    ),
    PactSeed(
      "pact:notification-shipments-093",
      "notification-worker",
      "shipments-api",
      "0.9.3",
      now.minus(7, ChronoUnit.DAYS),
      List(
        Interaction(
          "a request for shipment tracking",
          "GET",
          "/shipments/shp_9912/tracking",
          200,
          """{ "shipmentId": "shp_9912", "carrier": "DPD", "checkpoints": [ { "label": "In transit", "at": "2026-11-26T08:12:00Z" } ] }"""
        )
      )
    ),
    PactSeed(
      "pact:analytics-orders-300",
      "analytics-pipeline",
      "orders-api",
      "3.0.0",
      now.minus(9, ChronoUnit.DAYS),
      List(
        Interaction(
          "a request for the order event feed",
          "GET",
          "/orders/events?since=2026-11-20T00:00:00Z",
          200,
          """{ "events": [ { "id": "ord_5211", "type": "order.confirmed", "occurredAt": "2026-11-26T09:02:00Z" } ], "nextCursor": "evt_88231" }"""
        )
      )
    ),
    PactSeed(
      "pact:legacy-orders-105",
      "legacy-sync-bridge",
      "orders-api",
      "1.0.5",
      now.minus(14, ChronoUnit.DAYS),
      List(
        Interaction(
          "a bulk order export",
          "GET",
          "/orders/export?since=2026-11-01",
          200,
          """{ "orders": [], "generatedAt": "2026-11-26T09:02:00Z" }"""
        )
      )
    ),
    PactSeed(
      "pact:shipments-inventory-170",
      "shipments-api",
      "inventory-service",
      "1.7.0",
      now.minus(11, ChronoUnit.DAYS),
      List(
        Interaction(
          "an availability lookup",
          "GET",
          "/stock/SKU-8841",
          200,
          """{ "sku": "SKU-8841", "available": 42, "warehouse": "ams-01" }"""
        )
      )
    )
  )

  // ------------------------------------------------------------ verifications

  private final case class VerificationSeed(
      pactKey: String,
      providerVersion: String,
      success: Boolean,
      results: String,
      createdAt: Instant
  )

  private def verificationSeeds(now: Instant): List[VerificationSeed] =
    List(
      VerificationSeed("pact:analytics-orders-300", "2.1.0", true, "1 interaction verified, 0 failed", now.minus(6, ChronoUnit.DAYS)),
      VerificationSeed("pact:checkout-orders-142", "2.1.0", true, "2 interactions verified, 0 failed", now.minus(2, ChronoUnit.DAYS)),
      VerificationSeed("pact:checkout-orders-142", "2.2.0", false, "2 interactions, 1 failed: place an order returned 422 instead of 201", now.minus(20, ChronoUnit.HOURS)),
      VerificationSeed("pact:checkout-orders-139", "2.1.0", true, "1 interaction verified, 0 failed", now.minus(9, ChronoUnit.DAYS)),
      VerificationSeed("pact:checkout-orders-139", "2.0.4", false, "1 interaction, 1 failed: summary payload missing currency", now.minus(30, ChronoUnit.DAYS)),
      VerificationSeed("pact:orders-payments-210-republish", "3.4.0", true, "2 interactions verified, 0 failed", now.minus(3, ChronoUnit.DAYS)),
      VerificationSeed("pact:orders-payments-210-republish", "3.3.2", false, "2 interactions, 1 failed: refund returned 500", now.minus(18, ChronoUnit.DAYS)),
      VerificationSeed("pact:orders-payments-204", "3.3.2", true, "1 interaction verified, 0 failed", now.minus(24, ChronoUnit.DAYS)),
      VerificationSeed("pact:orders-inventory-210", "4.2.1", true, "1 interaction verified, 0 failed", now.minus(4, ChronoUnit.DAYS)),
      VerificationSeed("pact:orders-inventory-210", "4.2.0", false, "1 interaction, 1 failed: reservation response missing expiresAt", now.minus(3, ChronoUnit.DAYS)),
      VerificationSeed("pact:notification-shipments-093", "1.7.0", true, "1 interaction verified, 0 failed", now.minus(6, ChronoUnit.DAYS)),
      VerificationSeed("pact:legacy-orders-105", "2.1.0", false, "1 interaction, 1 failed: export endpoint returned 404", now.minus(12, ChronoUnit.DAYS)),
      VerificationSeed("pact:shipments-inventory-170", "4.2.1", true, "1 interaction verified, 0 failed", now.minus(8, ChronoUnit.DAYS)),
      VerificationSeed("pact:checkout-pricing-120", "2.2.0", true, "1 interaction verified, 0 failed", now.minus(15, ChronoUnit.DAYS))
    )

  // -------------------------------------------------------------- deployments

  private def deploymentSeeds(now: Instant): List[(String, String, String, Instant)] =
    List(
      ("analytics-pipeline", "dev", "3.0.0", now.minus(9, ChronoUnit.DAYS)),
      ("analytics-pipeline", "staging", "3.0.0", now.minus(6, ChronoUnit.DAYS)),
      ("checkout-web", "dev", "1.4.2", now.minus(1, ChronoUnit.DAYS)),
      ("checkout-web", "staging", "1.4.2", now.minus(3, ChronoUnit.DAYS)),
      ("checkout-web", "production", "1.3.9", now.minus(21, ChronoUnit.DAYS)),
      ("identity-service", "dev", "5.0.0", now.minus(12, ChronoUnit.DAYS)),
      ("identity-service", "staging", "5.0.0", now.minus(10, ChronoUnit.DAYS)),
      ("inventory-service", "dev", "4.2.1", now.minus(4, ChronoUnit.DAYS)),
      ("inventory-service", "staging", "4.2.0", now.minus(2, ChronoUnit.DAYS)),
      ("inventory-service", "production", "4.1.7", now.minus(29, ChronoUnit.DAYS)),
      ("legacy-sync-bridge", "dev", "1.0.5", now.minus(13, ChronoUnit.DAYS)),
      ("legacy-sync-bridge", "staging", "1.0.4", now.minus(17, ChronoUnit.DAYS)),
      ("notification-worker", "dev", "0.9.3", now.minus(7, ChronoUnit.DAYS)),
      ("notification-worker", "staging", "0.9.2", now.minus(5, ChronoUnit.DAYS)),
      ("orders-api", "dev", "2.2.0", now.minus(9, ChronoUnit.HOURS)),
      ("orders-api", "staging", "2.1.0", now.minus(2, ChronoUnit.DAYS)),
      ("orders-api", "canary", "2.1.0", now.minus(6, ChronoUnit.DAYS)),
      ("orders-api", "production", "2.0.4", now.minus(19, ChronoUnit.DAYS)),
      ("payments-api", "dev", "3.4.0", now.minus(3, ChronoUnit.DAYS)),
      ("payments-api", "staging", "3.4.0", now.minus(5, ChronoUnit.DAYS)),
      ("payments-api", "production", "3.3.2", now.minus(23, ChronoUnit.DAYS)),
      ("pricing-service", "dev", "2.2.0", now.minus(8, ChronoUnit.DAYS)),
      ("pricing-service", "staging", "2.2.0", now.minus(11, ChronoUnit.DAYS)),
      ("pricing-service", "production", "2.1.5", now.minus(34, ChronoUnit.DAYS)),
      ("shipments-api", "dev", "1.7.0", now.minus(6, ChronoUnit.DAYS)),
      ("shipments-api", "staging", "1.7.0", now.minus(8, ChronoUnit.DAYS)),
      ("shipments-api", "production", "1.6.3", now.minus(27, ChronoUnit.DAYS))
    )

  // ----------------------------------------------------------------- assembly

  private def seedRegistry(conn: Connection, now: Instant): Unit =
    services.foreach { seed =>
      ServiceRepository.create(
        conn,
        ServiceRow(
          id = id(s"service:${seed.name}"),
          name = seed.name,
          role = seed.role,
          repoUrl = Some(seed.repo),
          description = Some(seed.description),
          createdAt = now.minus(120, ChronoUnit.DAYS),
          updatedAt = now.minus(10, ChronoUnit.DAYS)
        )
      )
    }

    environments.foreach { case (name, order) =>
      EnvironmentRepository.create(
        conn,
        EnvironmentRow(id(s"environment:$name"), name, order, now.minus(120, ChronoUnit.DAYS))
      )
    }

    val serviceIds = services.map(seed => seed.name -> id(s"service:${seed.name}")).toMap

    pactSeeds(now).foreach { seed =>
      val content = pactJson(seed.consumer, seed.provider, seed.interactions)
      PactRepository.insert(
        conn,
        PactRow(
          id = id(seed.key),
          consumerServiceId = serviceIds(seed.consumer),
          providerServiceId = serviceIds(seed.provider),
          consumerVersion = seed.consumerVersion,
          contentHash = sha256(content),
          contentJson = content,
          createdAt = seed.createdAt
        )
      )
    }

    verificationSeeds(now).foreach { seed =>
      VerificationRepository.insert(
        conn,
        VerificationRow(
          id = id(s"verification:${seed.pactKey}:${seed.providerVersion}"),
          pactId = id(seed.pactKey),
          providerVersion = seed.providerVersion,
          success = seed.success,
          testResults = Some(seed.results),
          createdAt = seed.createdAt
        )
      )
    }

    val environmentIds = environments.map { case (name, _) => name -> id(s"environment:$name") }.toMap
    deploymentSeeds(now).foreach { case (serviceName, environmentName, version, deployedAt) =>
      DeploymentRepository.insert(
        conn,
        DeploymentRow(
          id = id(s"deployment:$serviceName:$environmentName:$version:${deployedAt.getEpochSecond}"),
          serviceId = serviceIds(serviceName),
          environmentId = environmentIds(environmentName),
          version = version,
          deployedAt = deployedAt,
          createdAt = deployedAt
        )
      )
    }

  def sha256(content: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(content.getBytes("UTF-8"))
      .map(byte => f"${byte & 0xff}%02x")
      .mkString
