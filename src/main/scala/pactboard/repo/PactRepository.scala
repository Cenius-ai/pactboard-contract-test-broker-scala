package pactboard.repo

import java.sql.{Connection, ResultSet}
import java.util.UUID

import pactboard.db.Sql
import pactboard.domain.{PactRow, PactSummary, VerificationRow}

/**
 * Pacts are immutable: every publish inserts a new row. The *active* pact for a
 * consumer service + provider service + consumer version is the newest row,
 * which is what matrix and can-i-deploy read (D5).
 */
object PactRepository:

  private val columns =
    "id, consumer_service_id, provider_service_id, consumer_version, content_hash, content_json, created_at"

  private val activeSelect: String =
    s"""select $columns from (
       |  select $columns,
       |         row_number() over (partition by consumer_service_id, provider_service_id, consumer_version
       |                            order by created_at desc, id desc) as rn
       |  from pacts
       |) ranked
       |where rn = 1""".stripMargin

  private def mapper(rs: ResultSet): PactRow =
    PactRow(
      id = Sql.uuid(rs, "id"),
      consumerServiceId = Sql.uuid(rs, "consumer_service_id"),
      providerServiceId = Sql.uuid(rs, "provider_service_id"),
      consumerVersion = Sql.text(rs, "consumer_version"),
      contentHash = Sql.text(rs, "content_hash"),
      contentJson = Sql.text(rs, "content_json"),
      createdAt = Sql.instant(rs, "created_at")
    )

  def insert(conn: Connection, pact: PactRow): Unit =
    Sql.insert(
      conn,
      "insert into pacts (id, consumer_service_id, provider_service_id, consumer_version, content_hash, content_json, created_at) values (?, ?, ?, ?, ?, ?, ?)",
      Seq(
        pact.id,
        pact.consumerServiceId,
        pact.providerServiceId,
        pact.consumerVersion,
        pact.contentHash,
        pact.contentJson,
        pact.createdAt
      )
    )

  def find(conn: Connection, id: UUID): Option[PactRow] =
    Sql.queryOne(conn, s"select $columns from pacts where id = ?", Seq(id))(mapper)

  def list(conn: Connection, consumerId: Option[UUID], providerId: Option[UUID], limit: Int = 200): List[PactRow] =
    val filters = List(
      consumerId.map(_ => "consumer_service_id = ?"),
      providerId.map(_ => "provider_service_id = ?")
    ).flatten
    val where = if filters.isEmpty then "" else s"where ${filters.mkString(" and ")}"
    Sql.query(conn, s"select $columns from pacts $where order by created_at desc, id desc limit $limit", consumerId.toList ++ providerId.toList)(mapper)

  def recent(conn: Connection, limit: Int): List[PactRow] =
    Sql.query(conn, s"select $columns from pacts order by created_at desc, id desc limit $limit")(mapper)

  def activePacts(conn: Connection): List[PactRow] =
    Sql.query(conn, s"$activeSelect order by created_at desc, id desc")(mapper)

  def activeForConsumer(conn: Connection, consumerId: UUID): List[PactRow] =
    Sql.query(conn, s"$activeSelect and consumer_service_id = ? order by created_at desc, id desc", Seq(consumerId))(mapper)

  def activeForConsumerVersion(conn: Connection, consumerId: UUID, consumerVersion: String): List[PactRow] =
    Sql.query(
      conn,
      s"$activeSelect and consumer_service_id = ? and consumer_version = ? order by created_at desc, id desc",
      Seq(consumerId, consumerVersion)
    )(mapper)

  def activeForProvider(conn: Connection, providerId: UUID): List[PactRow] =
    Sql.query(conn, s"$activeSelect and provider_service_id = ? order by created_at desc, id desc", Seq(providerId))(mapper)

  def activeIds(conn: Connection): Set[UUID] =
    Sql.query(conn, s"$activeSelect")(rs => Sql.uuid(rs, "id")).toSet

  def count(conn: Connection): Int =
    Sql.queryOne(conn, "select count(*) as n from pacts")(rs => Sql.int(rs, "n")).getOrElse(0)

  /** Rows for the pact list, with counterpart names, active flag and verification rollup. */
  def summaries(conn: Connection, consumerId: Option[UUID], providerId: Option[UUID], limit: Int = 200): List[PactSummary] =
    val filters = List(
      consumerId.map(_ => "p.consumer_service_id = ?"),
      providerId.map(_ => "p.provider_service_id = ?")
    ).flatten
    val where = if filters.isEmpty then "" else s"where ${filters.mkString(" and ")}"
    val qualified = columns.split(", ").map(column => s"p.$column").mkString(", ")
    val sql =
      s"""select $qualified, cs.name as consumer_name, ps.name as provider_name
         |from pacts p
         |join services cs on cs.id = p.consumer_service_id
         |join services ps on ps.id = p.provider_service_id
         |$where
         |order by p.created_at desc, p.id desc
         |limit $limit""".stripMargin
    val rows = Sql.query(conn, sql, consumerId.toList ++ providerId.toList)(rs => (mapper(rs), Sql.text(rs, "consumer_name"), Sql.text(rs, "provider_name")))
    val ids = rows.map(_._1.id)
    val active = activeIds(conn)
    val counts = VerificationRepository.countsForPacts(conn, ids)
    val latest = VerificationRepository.latestForPacts(conn, ids)
    rows.map { case (pact, consumerName, providerName) =>
      PactSummary(
        pact = pact,
        consumerName = consumerName,
        providerName = providerName,
        active = active.contains(pact.id),
        verificationCount = counts.getOrElse(pact.id, 0),
        latestVerification = latest.get(pact.id)
      )
    }

  def summary(conn: Connection, pactId: UUID): Option[PactSummary] =
    summaries(conn, None, None, 500).find(_.pact.id == pactId)
