package pactboard.db

import java.sql.{Connection, PreparedStatement, ResultSet}
import java.time.{Instant, LocalDate, OffsetDateTime, ZoneOffset}
import java.util.UUID

import scala.util.Using

/** Column readers used by every repository, so SQL value handling stays in one place. */
object Sql:

  def uuid(rs: ResultSet, column: String): UUID = rs.getObject(column, classOf[UUID])

  def optUuid(rs: ResultSet, column: String): Option[UUID] =
    Option(rs.getObject(column, classOf[UUID]))

  def instant(rs: ResultSet, column: String): Instant =
    rs.getObject(column, classOf[OffsetDateTime]).toInstant

  def optInstant(rs: ResultSet, column: String): Option[Instant] =
    Option(rs.getObject(column, classOf[OffsetDateTime])).map(_.toInstant)

  def text(rs: ResultSet, column: String): String = rs.getString(column)

  def optText(rs: ResultSet, column: String): Option[String] =
    Option(rs.getString(column)).map(_.trim).filter(_.nonEmpty)

  def bool(rs: ResultSet, column: String): Boolean = rs.getBoolean(column)

  def int(rs: ResultSet, column: String): Int = rs.getInt(column)

  def setInstant(ps: PreparedStatement, index: Int, value: Instant): Unit =
    ps.setObject(index, OffsetDateTime.ofInstant(value, ZoneOffset.UTC))

  def setUuid(ps: PreparedStatement, index: Int, value: UUID): Unit =
    ps.setObject(index, value)

  def setOptText(ps: PreparedStatement, index: Int, value: Option[String]): Unit =
    value.map(_.trim).filter(_.nonEmpty) match
      case Some(text) => ps.setString(index, text)
      case None       => ps.setNull(index, java.sql.Types.VARCHAR)

  /** Runs a query and maps every row, closing the statement afterwards. */
  def query[A](conn: Connection, sql: String, params: Seq[Any] = Nil)(map: ResultSet => A): List[A] =
    Using.resource(conn.prepareStatement(sql)) { ps =>
      bind(ps, params)
      Using.resource(ps.executeQuery()) { rs =>
        val buffer = List.newBuilder[A]
        while rs.next() do buffer += map(rs)
        buffer.result()
      }
    }

  def queryOne[A](conn: Connection, sql: String, params: Seq[Any] = Nil)(map: ResultSet => A): Option[A] =
    query(conn, sql, params)(map).headOption

  def update(conn: Connection, sql: String, params: Seq[Any]): Int =
    Using.resource(conn.prepareStatement(sql)) { ps =>
      bind(ps, params)
      ps.executeUpdate()
    }

  def insert(conn: Connection, sql: String, params: Seq[Any]): Int =
    update(conn, sql, params)

  private def bind(ps: PreparedStatement, params: Seq[Any]): Unit =
    params.zipWithIndex.foreach { case (value, index) =>
      val position = index + 1
      value match
        case null               => ps.setNull(position, java.sql.Types.VARCHAR)
        case v: UUID            => ps.setObject(position, v)
        case v: String          => ps.setString(position, v)
        case v: Int             => ps.setInt(position, v)
        case v: Long            => ps.setLong(position, v)
        case v: Boolean         => ps.setBoolean(position, v)
        case v: Instant         => setInstant(ps, position, v)
        case v: LocalDate       => ps.setObject(position, v)
        case v: LocalDateTime   => ps.setObject(position, OffsetDateTime.of(v, ZoneOffset.UTC))
        case other              => ps.setObject(position, other)
    }

  private type LocalDateTime = java.time.LocalDateTime
