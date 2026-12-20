package pactboard.db

import java.sql.Connection

/** Idempotent DDL: safe on a brand-new database file and on every restart. */
object Schema:

  private val tables: List[String] = List(
    """create table if not exists users (
      |  id uuid primary key,
      |  email varchar(255) not null,
      |  password_hash varchar(120) not null,
      |  display_name varchar(120) not null,
      |  created_at timestamp with time zone not null,
      |  constraint uq_users_email unique (email)
      |)""".stripMargin,
    """create table if not exists sessions (
      |  id uuid primary key,
      |  token_hash varchar(64) not null,
      |  csrf_token varchar(64) not null,
      |  user_id uuid not null,
      |  expires_at timestamp with time zone not null,
      |  created_at timestamp with time zone not null,
      |  constraint uq_sessions_token unique (token_hash),
      |  constraint fk_sessions_user foreign key (user_id) references users (id)
      |)""".stripMargin,
    """create table if not exists services (
      |  id uuid primary key,
      |  name varchar(120) not null,
      |  role varchar(16) not null,
      |  repo_url varchar(400),
      |  description varchar(2000),
      |  created_at timestamp with time zone not null,
      |  updated_at timestamp with time zone not null,
      |  constraint uq_services_name unique (name),
      |  constraint ck_services_role check (role in ('consumer', 'provider', 'both'))
      |)""".stripMargin,
    """create table if not exists environments (
      |  id uuid primary key,
      |  name varchar(80) not null,
      |  display_order integer not null,
      |  created_at timestamp with time zone not null,
      |  constraint uq_environments_name unique (name)
      |)""".stripMargin,
    """create table if not exists pacts (
      |  id uuid primary key,
      |  consumer_service_id uuid not null,
      |  provider_service_id uuid not null,
      |  consumer_version varchar(80) not null,
      |  content_hash varchar(64) not null,
      |  content_json clob not null,
      |  created_at timestamp with time zone not null,
      |  constraint fk_pacts_consumer foreign key (consumer_service_id) references services (id),
      |  constraint fk_pacts_provider foreign key (provider_service_id) references services (id),
      |  constraint ck_pacts_distinct_services check (consumer_service_id <> provider_service_id)
      |)""".stripMargin,
    """create table if not exists verifications (
      |  id uuid primary key,
      |  pact_id uuid not null,
      |  provider_version varchar(80) not null,
      |  success boolean not null,
      |  test_results varchar(4000),
      |  created_at timestamp with time zone not null,
      |  constraint fk_verifications_pact foreign key (pact_id) references pacts (id)
      |)""".stripMargin,
    """create table if not exists deployments (
      |  id uuid primary key,
      |  service_id uuid not null,
      |  environment_id uuid not null,
      |  version varchar(80) not null,
      |  deployed_at timestamp with time zone not null,
      |  created_at timestamp with time zone not null,
      |  constraint fk_deployments_service foreign key (service_id) references services (id),
      |  constraint fk_deployments_environment foreign key (environment_id) references environments (id)
      |)""".stripMargin
  )

  private val indexes: List[String] = List(
    "create index if not exists ix_sessions_user on sessions (user_id)",
    "create index if not exists ix_pacts_consumer on pacts (consumer_service_id, consumer_version)",
    "create index if not exists ix_pacts_provider on pacts (provider_service_id)",
    "create index if not exists ix_pacts_created on pacts (created_at)",
    "create index if not exists ix_verifications_pact on verifications (pact_id, provider_version, created_at)",
    "create index if not exists ix_deployments_service_env on deployments (service_id, environment_id, deployed_at)",
    "create index if not exists ix_deployments_environment on deployments (environment_id)"
  )

  def create(conn: Connection): Unit =
    val statement = conn.createStatement()
    try
      tables.foreach(statement.execute)
      indexes.foreach(statement.execute)
    finally statement.close()
