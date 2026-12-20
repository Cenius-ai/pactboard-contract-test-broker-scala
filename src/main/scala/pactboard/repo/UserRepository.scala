package pactboard.repo

import java.sql.{Connection, ResultSet}
import java.time.Instant
import java.util.UUID

import pactboard.db.Sql
import pactboard.domain.{SessionRow, User}

object UserRepository:

  private def mapper(rs: ResultSet): User =
    User(
      id = Sql.uuid(rs, "id"),
      email = Sql.text(rs, "email"),
      displayName = Sql.text(rs, "display_name"),
      createdAt = Sql.instant(rs, "created_at")
    )

  def findByEmail(conn: Connection, email: String): Option[(User, String)] =
    Sql
      .queryOne(
        conn,
        "select id, email, display_name, password_hash, created_at from users where lower(email) = lower(?)",
        Seq(email.trim)
      )(rs => (mapper(rs), Sql.text(rs, "password_hash")))

  def findById(conn: Connection, id: UUID): Option[User] =
    Sql.queryOne(conn, "select id, email, display_name, created_at from users where id = ?", Seq(id))(mapper)

  def create(conn: Connection, user: User, passwordHash: String): Unit =
    Sql.insert(
      conn,
      "insert into users (id, email, password_hash, display_name, created_at) values (?, ?, ?, ?, ?)",
      Seq(user.id, user.email, passwordHash, user.displayName, user.createdAt)
    )

  def count(conn: Connection): Int =
    Sql.queryOne(conn, "select count(*) as n from users")(rs => Sql.int(rs, "n")).getOrElse(0)

object SessionRepository:

  def create(conn: Connection, session: SessionRow, tokenHash: String): Unit =
    Sql.insert(
      conn,
      "insert into sessions (id, token_hash, csrf_token, user_id, expires_at, created_at) values (?, ?, ?, ?, ?, ?)",
      Seq(session.id, tokenHash, session.csrfToken, session.userId, session.expiresAt, session.createdAt)
    )

  def findValid(conn: Connection, tokenHash: String, now: Instant): Option[SessionRow] =
    Sql.queryOne(
      conn,
      "select id, csrf_token, user_id, expires_at, created_at from sessions where token_hash = ? and expires_at > ?",
      Seq(tokenHash, now)
    ) { rs =>
      SessionRow(
        id = Sql.uuid(rs, "id"),
        csrfToken = Sql.text(rs, "csrf_token"),
        userId = Sql.uuid(rs, "user_id"),
        expiresAt = Sql.instant(rs, "expires_at"),
        createdAt = Sql.instant(rs, "created_at")
      )
    }

  def deleteByTokenHash(conn: Connection, tokenHash: String): Int =
    Sql.update(conn, "delete from sessions where token_hash = ?", Seq(tokenHash))

  def deleteExpired(conn: Connection, now: Instant): Int =
    Sql.update(conn, "delete from sessions where expires_at <= ?", Seq(now))
