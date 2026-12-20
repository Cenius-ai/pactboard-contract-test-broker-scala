package pactboard.repo

import java.sql.{Connection, ResultSet}
import java.time.Instant
import java.util.UUID

import pactboard.db.Sql
import pactboard.domain.{PactRow, VerificationRow}

object VerificationRepository:

  private val columns = "id, pact_id, provider_version, success, test_results, created_at"

  private def mapper(rs: ResultSet): VerificationRow =
    VerificationRow(
      id = Sql.uuid(rs, "id"),
      pactId = Sql.uuid(rs, "pact_id"),
      providerVersion = Sql.text(rs, "provider_version"),
      success = Sql.bool(rs, "success"),
      testResults = Sql.optText(rs, "test_results"),
      createdAt = Sql.instant(rs, "created_at")
    )

  def insert(conn: Connection, row: VerificationRow): Unit =
    Sql.insert(
      conn,
      "insert into verifications (id, pact_id, provider_version, success, test_results, created_at) values (?, ?, ?, ?, ?, ?)",
      Seq(row.id, row.pactId, row.providerVersion, row.success, row.testResults.orNull, row.createdAt)
    )

  def listForPact(conn: Connection, pactId: UUID): List[VerificationRow] =
    Sql.query(
      conn,
      s"select $columns from verifications where pact_id = ? order by created_at desc, id desc",
      Seq(pactId)
    )(mapper)

  def list(conn: Connection, pactId: Option[UUID], providerVersion: Option[String], limit: Int = 200): List[VerificationRow] =
    val filters = List(
      pactId.map(_ => "pact_id = ?"),
      providerVersion.filter(_.nonEmpty).map(_ => "provider_version = ?")
    ).flatten
    val where = if filters.isEmpty then "" else s"where ${filters.mkString(" and ")}"
    Sql.query(
      conn,
      s"select $columns from verifications $where order by created_at desc, id desc limit $limit",
      pactId.toList ++ providerVersion.filter(_.nonEmpty).toList
    )(mapper)

  def recent(conn: Connection, limit: Int): List[VerificationRow] =
    Sql.query(conn, s"select $columns from verifications order by created_at desc, id desc limit $limit")(mapper)

  /** Latest verification by created_at (then id) for a pact against a provider version (D12). */
  def latest(conn: Connection, pactId: UUID, providerVersion: String): Option[VerificationRow] =
    Sql.queryOne(
      conn,
      s"select $columns from verifications where pact_id = ? and provider_version = ? order by created_at desc, id desc limit 1",
      Seq(pactId, providerVersion)
    )(mapper)

  def latestForPacts(conn: Connection, pactIds: List[UUID]): Map[UUID, VerificationRow] =
    withPlaceholders(pactIds) { placeholders =>
      Sql.query(
        conn,
        s"""select $columns from (
           |  select $columns, row_number() over (partition by pact_id order by created_at desc, id desc) as rn
           |  from verifications where pact_id in ($placeholders)
           |) ranked where rn = 1""".stripMargin,
        pactIds
      )(mapper).map(v => v.pactId -> v).toMap
    }

  def countsForPacts(conn: Connection, pactIds: List[UUID]): Map[UUID, Int] =
    withPlaceholders(pactIds) { placeholders =>
      Sql.query(
        conn,
        s"select pact_id, count(*) as n from verifications where pact_id in ($placeholders) group by pact_id",
        pactIds
      )(rs => Sql.uuid(rs, "pact_id") -> Sql.int(rs, "n")).toMap
    }

  def listForPacts(conn: Connection, pactIds: List[UUID]): List[VerificationRow] =
    withPlaceholders(pactIds) { placeholders =>
      Sql.query(
        conn,
        s"select $columns from verifications where pact_id in ($placeholders) order by created_at desc, id desc",
        pactIds
      )(mapper)
    }

  def count(conn: Connection): Int =
    Sql.queryOne(conn, "select count(*) as n from verifications")(rs => Sql.int(rs, "n")).getOrElse(0)

  def countSince(conn: Connection, since: Instant): Int =
    Sql.queryOne(conn, "select count(*) as n from verifications where created_at >= ?", Seq(since))(rs => Sql.int(rs, "n")).getOrElse(0)

  private def withPlaceholders[A](ids: List[UUID])(f: String => A): A =
    if ids.isEmpty then f("null") // provably empty: `in (null)` matches no rows
    else f(ids.map(_ => "?").mkString(", "))

  def withPact(conn: Connection, rows: List[VerificationRow], pacts: List[PactRow]): List[(VerificationRow, PactRow)] =
    val byId = pacts.map(p => p.id -> p).toMap
    rows.flatMap(v => byId.get(v.pactId).map(p => v -> p))
