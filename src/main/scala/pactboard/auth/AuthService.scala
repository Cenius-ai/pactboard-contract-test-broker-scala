package pactboard.auth

import java.security.{MessageDigest, SecureRandom}
import java.time.{Duration, Instant}
import java.util.concurrent.ConcurrentHashMap
import java.util.{Base64, UUID}

import cats.effect.IO
import org.mindrot.jbcrypt.BCrypt

import pactboard.AppConfig
import pactboard.db.Db
import pactboard.domain.{SessionRow, User}
import pactboard.repo.{SessionRepository, UserRepository}

/** A verified session together with the user it belongs to. */
final case class AuthedSession(user: User, session: SessionRow)

/** Result of a sign-in attempt, so callers can distinguish a throttle from bad credentials. */
enum LoginOutcome:
  case Success(session: AuthedSession, token: String)
  case InvalidCredentials
  case Throttled(retryAfterSeconds: Long)

/**
 * Session-cookie authentication. Passwords are BCrypt-hashed; session tokens are
 * 256-bit random values stored only as SHA-256 digests, so a database read cannot
 * hand out a working cookie. Repeated failures for one identity are throttled.
 */
final class AuthService(db: Db, config: AppConfig):

  private val random = new SecureRandom()

  private val failureWindow: Duration = Duration.ofMinutes(15)
  private val maxFailuresPerWindow = 10
  private val failures = new ConcurrentHashMap[String, (Int, Instant)]()

  /** Hash used to burn comparable time when the email is unknown (no enumeration by timing). */
  private lazy val decoyHash: String = BCrypt.hashpw("pactboard-decoy-password", BCrypt.gensalt(10))

  def login(email: String, password: String): IO[LoginOutcome] =
    val throttleKey = email.trim.toLowerCase
    IO.blocking(retryAfterSeconds(throttleKey)).flatMap {
      case Some(seconds) => IO.pure(LoginOutcome.Throttled(seconds))
      case None =>
        IO.blocking {
          db.transaction { conn =>
            val now = Instant.now()
            SessionRepository.deleteExpired(conn, now)
            val found = UserRepository.findByEmail(conn, email)
            val candidate = found match
              case Some((user, hash)) => if password.nonEmpty && BCrypt.checkpw(password, hash) then Some(user) else None
              case None =>
                BCrypt.checkpw(password + "\u0000", decoyHash)
                None
            candidate.map { user =>
              val token = newToken()
              val session = SessionRow(
                id = UUID.randomUUID(),
                csrfToken = newToken(),
                userId = user.id,
                expiresAt = now.plusSeconds(config.sessionTtlHours * 3600L),
                createdAt = now
              )
              SessionRepository.create(conn, session, sha256Hex(token))
              (AuthedSession(user, session), token)
            }
          }
        }.map {
          case Some((session, token)) =>
            failures.remove(throttleKey)
            LoginOutcome.Success(session, token)
          case None =>
            recordFailure(throttleKey)
            LoginOutcome.InvalidCredentials
        }
    }

  def authenticate(token: String): IO[Option[AuthedSession]] =
    IO.blocking {
      db.withConnection { conn =>
        SessionRepository.findValid(conn, sha256Hex(token), Instant.now()).flatMap { session =>
          UserRepository.findById(conn, session.userId).map(user => AuthedSession(user, session))
        }
      }
    }

  def logout(token: String): IO[Unit] =
    IO.blocking {
      db.transaction(conn => SessionRepository.deleteByTokenHash(conn, sha256Hex(token)))
      ()
    }

  /** Constant-time comparison of the per-session CSRF token. */
  def csrfValid(session: AuthedSession, provided: String): Boolean =
    MessageDigest.isEqual(session.session.csrfToken.getBytes("UTF-8"), provided.getBytes("UTF-8"))

  def hashPassword(password: String): String = BCrypt.hashpw(password, BCrypt.gensalt(12))

  private def recordFailure(key: String): Unit =
    val now = Instant.now()
    failures.compute(
      key,
      (_, previous) =>
        previous match
          case null => (1, now.plus(failureWindow))
          case (count, expiresAt) =>
            if expiresAt.isBefore(now) then (1, now.plus(failureWindow)) else (count + 1, expiresAt)
    )
    ()

  private def retryAfterSeconds(key: String): Option[Long] =
    failures.get(key) match
      case null => None
      case (count, expiresAt) =>
        val now = Instant.now()
        if expiresAt.isBefore(now) then
          failures.remove(key)
          None
        else if count >= maxFailuresPerWindow then Some(math.max(1L, Duration.between(now, expiresAt).getSeconds))
        else None

  private def newToken(): String =
    val bytes = new Array[Byte](32)
    random.nextBytes(bytes)
    Base64.getUrlEncoder.withoutPadding.encodeToString(bytes)

  private def sha256Hex(value: String): String =
    val digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes("UTF-8"))
    digest.map(byte => f"${byte & 0xff}%02x").mkString
