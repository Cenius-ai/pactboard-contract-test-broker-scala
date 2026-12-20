ThisBuild / scalaVersion := "3.3.4"
ThisBuild / organization := "dev.pactboard"
ThisBuild / version      := "0.1.0"

lazy val root = (project in file("."))
  .settings(
    name := "pactboard",
    Compile / mainClass := Some("pactboard.Main"),
    Compile / run / fork := true,
    Compile / run / connectInput := false,
    Compile / run / outputStrategy := Some(StdoutOutput),
    Test / fork := true,
    Test / parallelExecution := false,
    scalacOptions ++= Seq("-deprecation", "-feature", "-encoding", "UTF-8"),
    libraryDependencies ++= Seq(
      "org.http4s"      %% "http4s-ember-server" % "0.23.30",
      "org.http4s"      %% "http4s-dsl"          % "0.23.30",
      "org.http4s"      %% "http4s-circe"        % "0.23.30",
      "io.circe"        %% "circe-generic"       % "0.14.10",
      "io.circe"        %% "circe-parser"        % "0.14.10",
      "com.lihaoyi"     %% "scalatags"           % "0.13.1",
      "com.h2database"   % "h2"                  % "2.2.224",
      "org.mindrot"      % "jbcrypt"             % "0.4",
      "org.slf4j"        % "slf4j-simple"        % "2.0.16",
      "org.scalameta"   %% "munit"               % "1.0.2" % Test,
      "org.typelevel"   %% "munit-cats-effect"   % "2.0.0" % Test
    )
  )
