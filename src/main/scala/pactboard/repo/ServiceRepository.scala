package pactboard.repo

import java.sql.{Connection, ResultSet}
import java.time.Instant
import java.util.UUID

import pactboard.db.Sql
import pactboard.domain.{ServiceRole, ServiceRow, ServiceSummary}

object ServiceRepository:

  private val columns = "id, name, role, repo_url, description, created_at, updated_at"

  private def mapper(rs: ResultSet): ServiceRow =
    ServiceRow(
      id = Sql.uuid(rs, "id"),
      name = Sql.text(rs, "name"),
      role = ServiceRole.fromDb(Sql.text(rs, "role")),
      repoUrl = Sql.optText(rs, "repo_url"),
      description = Sql.optText(rs, "description"),
      createdAt = Sql.instant(rs, "created_at"),
      updatedAt = Sql.instant(rs, "updated_at")
    )

  def list(conn: Connection): List[ServiceRow] =
    Sql.query(conn, s"select $columns from services order by lower(name)")(mapper)

  def find(conn: Connection, id: UUID): Option[ServiceRow] =
    Sql.queryOne(conn, s"select $columns from services where id = ?", Seq(id))(mapper)

  def findByName(conn: Connection, name: String): Option[ServiceRow] =
    Sql.queryOne(conn, s"select $columns from services where lower(name) = lower(?)", Seq(name))(mapper)

  def create(conn: Connection, row: ServiceRow): Unit =
    Sql.insert(
      conn,
      "insert into services (id, name, role, repo_url, description, created_at, updated_at) values (?, ?, ?, ?, ?, ?, ?)",
      Seq(row.id, row.name, row.role.dbValue, row.repoUrl.orNull, row.description.orNull, row.createdAt, row.updatedAt)
    )

  def update(conn: Connection, id: UUID, name: String, role: ServiceRole, repoUrl: Option[String], description: Option[String], now: Instant): Int =
    Sql.update(
      conn,
      "update services set name = ?, role = ?, repo_url = ?, description = ?, updated_at = ? where id = ?",
      Seq(name, role.dbValue, repoUrl.orNull, description.orNull, now, id)
    )

  def delete(conn: Connection, id: UUID): Int =
    Sql.update(conn, "delete from services where id = ?", Seq(id))

  /** Names of the tables that reference this service, in a stable order. */
  def references(conn: Connection, id: UUID): List[String] =
    val pacts = Sql.queryOne(
      conn,
      "select count(*) as n from pacts where consumer_service_id = ? or provider_service_id = ?",
      Seq(id, id)
    )(rs => Sql.int(rs, "n")).getOrElse(0)
    val deployments = Sql.queryOne(conn, "select count(*) as n from deployments where service_id = ?", Seq(id))(rs => Sql.int(rs, "n")).getOrElse(0)
    List(
      Option.when(pacts > 0)(s"$pacts pact${if pacts == 1 then "" else "s"}"),
      Option.when(deployments > 0)(s"$deployments deployment${if deployments == 1 then "" else "s"}")
    ).flatten

  def summaries(conn: Connection): List[ServiceSummary] =
    val consumerPacts = countBy(conn, "select consumer_service_id as k, count(*) as n from pacts group by consumer_service_id")
    val providerPacts = countBy(conn, "select provider_service_id as k, count(*) as n from pacts group by provider_service_id")
    val deployments = countBy(conn, "select service_id as k, count(*) as n from deployments group by service_id")
    list(conn).map(service =>
      ServiceSummary(
        service = service,
        consumerPacts = consumerPacts.getOrElse(service.id, 0),
        providerPacts = providerPacts.getOrElse(service.id, 0),
        deployments = deployments.getOrElse(service.id, 0)
      )
    )

  private def countBy(conn: Connection, sql: String): Map[UUID, Int] =
    Sql.query(conn, sql)(rs => Sql.uuid(rs, "k") -> Sql.int(rs, "n")).toMap
