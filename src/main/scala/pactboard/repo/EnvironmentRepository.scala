package pactboard.repo

import java.sql.{Connection, ResultSet}
import java.time.Instant
import java.util.UUID

import pactboard.db.Sql
import pactboard.domain.EnvironmentRow

object EnvironmentRepository:

  private val columns = "id, name, display_order, created_at"

  private def mapper(rs: ResultSet): EnvironmentRow =
    EnvironmentRow(
      id = Sql.uuid(rs, "id"),
      name = Sql.text(rs, "name"),
      displayOrder = Sql.int(rs, "display_order"),
      createdAt = Sql.instant(rs, "created_at")
    )

  /** Every environment list and selector is ordered by display_order (F6/D9). */
  def list(conn: Connection): List[EnvironmentRow] =
    Sql.query(conn, s"select $columns from environments order by display_order asc, lower(name) asc")(mapper)

  def find(conn: Connection, id: UUID): Option[EnvironmentRow] =
    Sql.queryOne(conn, s"select $columns from environments where id = ?", Seq(id))(mapper)

  def create(conn: Connection, row: EnvironmentRow): Unit =
    Sql.insert(
      conn,
      "insert into environments (id, name, display_order, created_at) values (?, ?, ?, ?)",
      Seq(row.id, row.name, row.displayOrder, row.createdAt)
    )

  def count(conn: Connection): Int =
    Sql.queryOne(conn, "select count(*) as n from environments")(rs => Sql.int(rs, "n")).getOrElse(0)
