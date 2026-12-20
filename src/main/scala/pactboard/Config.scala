package pactboard

/**
 * Runtime configuration, read from the environment with boot-safe defaults so a
 * fresh clone runs with no setup and no `.env` file.
 */
final case class AppConfig(
    host: String,
    port: Int,
    dbUrl: String,
    dbUser: String,
    dbPassword: String,
    sessionTtlHours: Long,
    cookieSecure: Boolean,
    seedOnBoot: Boolean
)

object AppConfig:

  /** Embedded H2 file database, relative to the project root. */
  val DefaultDbUrl: String =
    "jdbc:h2:./data/pactboard;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000"

  def fromEnv(env: Map[String, String] = sys.env): AppConfig =
    AppConfig(
      host = env.get("HOST").filter(_.nonEmpty).getOrElse("0.0.0.0"),
      port = env.get("PORT").flatMap(_.trim.toIntOption).getOrElse(8080),
      dbUrl = env.get("DATABASE_URL").map(_.trim).filter(_.nonEmpty).getOrElse(DefaultDbUrl),
      dbUser = env.get("DATABASE_USER").filter(_.nonEmpty).getOrElse("sa"),
      dbPassword = env.getOrElse("DATABASE_PASSWORD", ""),
      sessionTtlHours = env.get("SESSION_TTL_HOURS").flatMap(_.trim.toLongOption).filter(_ > 0).getOrElse(168L),
      cookieSecure = env.get("COOKIE_SECURE").map(_.trim.toLowerCase).exists(v => v == "true" || v == "1"),
      seedOnBoot = env.get("SEED_ON_BOOT").map(_.trim.toLowerCase).forall(v => v != "false" && v != "0")
    )
