package pactboard.repo

import java.sql.{Connection, ResultSet}
import java.time.Instant
import java.util.UUID

import pactboard.db.Sql
import pactboard.domain.DeploymentRow

object DeploymentRepository:

  private val columns = "id, service_id, environment_id, version, deployed_at, created_at"

  private val latestSelect: String =
    s"""select $columns from (
       |  select $columns,
       |         row_number() over (partition by service_id, environment_id
       |                            order by deployed_at desc, created_at desc, id desc) as rn
       |  from deployments
       |) ranked
       |where rn = 1""".stripMargin

  private def mapper(rs: ResultSet): DeploymentRow =
    DeploymentRow(
      id = Sql.uuid(rs, "id"),
      serviceId = Sql.uuid(rs, "service_id"),
      environmentId = Sql.uuid(rs, "environment_id"),
      version = Sql.text(rs, "version"),
      deployedAt = Sql.instant(rs, "deployed_at"),
      createdAt = Sql.instant(rs, "created_at")
    )

  def insert(conn: Connection, row: DeploymentRow): Unit =
    Sql.insert(
      conn,
      "insert into deployments (id, service_id, environment_id, version, deployed_at, created_at) values (?, ?, ?, ?, ?, ?)",
      Seq(row.id, row.serviceId, row.environmentId, row.version, row.deployedAt, row.createdAt)
    )

  /** Deployment history for one service, newest first, with the environment name. */
  def listForService(conn: Connection, serviceId: UUID): List[(DeploymentRow, String)] =
    Sql.query(
      conn,
      s"""select d.id, d.service_id, d.environment_id, d.version, d.deployed_at, d.created_at, e.name as environment_name
         |from deployments d join environments e on e.id = d.environment_id
         |where d.service_id = ?
         |order by d.deployed_at desc, d.created_at desc""".stripMargin,
      Seq(serviceId)
    )(rs => (mapper(rs), Sql.text(rs, "environment_name")))

  def latestForServiceEnvironment(conn: Connection, serviceId: UUID, environmentId: UUID): Option[DeploymentRow] =
    Sql.queryOne(
      conn,
      s"$latestSelect and service_id = ? and environment_id = ?",
      Seq(serviceId, environmentId)
    )(mapper)

  /** Latest deployment per environment for one service (D7). */
  def latestPerEnvironment(conn: Connection, serviceId: UUID): Map[UUID, DeploymentRow] =
    Sql.query(conn, s"$latestSelect and service_id = ?", Seq(serviceId))(mapper).map(d => d.environmentId -> d).toMap

  /** Latest deployment of *every* service inside one environment. */
  def latestInEnvironment(conn: Connection, environmentId: UUID): Map[UUID, DeploymentRow] =
    Sql.query(conn, s"$latestSelect and environment_id = ?", Seq(environmentId))(mapper).map(d => d.serviceId -> d).toMap

  /** Latest deployment per environment for every service, used by the dashboard. */
  def allLatest(conn: Connection): Map[(UUID, UUID), DeploymentRow] =
    Sql.query(conn, latestSelect)(mapper).map(d => (d.serviceId, d.environmentId) -> d).toMap

  def listForEnvironment(conn: Connection, environmentId: UUID): List[(DeploymentRow, String)] =
    Sql.query(
      conn,
      s"""select d.id, d.service_id, d.environment_id, d.version, d.deployed_at, d.created_at, s.name as service_name
         |from deployments d join services s on s.id = d.service_id
         |where d.environment_id = ?
         |order by d.deployed_at desc, d.created_at desc""".stripMargin,
      Seq(environmentId)
    )(rs => (mapper(rs), Sql.text(rs, "service_name")))

  def distinctServiceCounts(conn: Connection): Map[UUID, Int] =
    Sql.query(
      conn,
      "select environment_id, count(distinct service_id) as n from deployments group by environment_id"
    )(rs => Sql.uuid(rs, "environment_id") -> Sql.int(rs, "n")).toMap

  def count(conn: Connection): Int =
    Sql.queryOne(conn, "select count(*) as n from deployments")(rs => Sql.int(rs, "n")).getOrElse(0)

  def countForService(conn: Connection, serviceId: UUID): Int =
    Sql.queryOne(conn, "select count(*) as n from deployments where service_id = ?", Seq(serviceId))(rs => Sql.int(rs, "n")).getOrElse(0)
