package pactboard.db

import java.nio.file.{Files, Paths}
import java.sql.{Connection, DriverManager, SQLException}
import java.util.concurrent.locks.ReentrantLock

import pactboard.AppConfig

/**
 * Single-process JDBC access to the embedded H2 database.
 *
 * The MVP is a single-node tool: one guarded connection keeps every write
 * serialised (no H2 lock-timeout races) and every transaction explicit.
 */
final class Db(url: String, user: String, password: String) extends AutoCloseable:

  private val guard = new ReentrantLock()

  private lazy val connection: Connection =
    Class.forName("org.h2.Driver")
    val opened = DriverManager.getConnection(url, user, password)
    opened.setAutoCommit(true)
    opened

  def withConnection[A](f: Connection => A): A =
    guard.lock()
    try f(connection)
    finally guard.unlock()

  def transaction[A](f: Connection => A): A =
    guard.lock()
    try
      val c = connection
      c.setAutoCommit(false)
      try
        val result = f(c)
        c.commit()
        result
      catch
        case error: Throwable =>
          try c.rollback()
          catch case _: SQLException => () // the original failure is what gets reported
          throw error
      finally c.setAutoCommit(true)
    finally guard.unlock()

  override def close(): Unit =
    guard.lock()
    try
      if !connection.isClosed then connection.close()
    finally guard.unlock()

object Db:

  /** Opens (and if needed creates) the database file, then ensures the schema exists. */
  def open(config: AppConfig): Db =
    ensureParentDirectory(config.dbUrl)
    val database = new Db(config.dbUrl, config.dbUser, config.dbPassword)
    database.withConnection(Schema.create)
    database

  private def ensureParentDirectory(dbUrl: String): Unit =
    if dbUrl.startsWith("jdbc:h2:./") || dbUrl.startsWith("jdbc:h2:file:./") then
      val path = dbUrl.stripPrefix("jdbc:h2:").stripPrefix("file:").stripPrefix("./")
      val withoutOptions = path.takeWhile(_ != ';')
      Option(Paths.get(withoutOptions).getParent).foreach(dir => Files.createDirectories(dir))
