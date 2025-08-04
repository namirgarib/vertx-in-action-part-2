package tenksteps.activities

import io.vertx.pgclient.PgConnectOptions

object PgConfig {
  fun pgConnectOpts() : PgConnectOptions {
    return PgConnectOptions()
      .setHost("localhost")
      .setDatabase("postgres")
      .setUser("postgres")
      .setPassword("vertx-in-action")
  }
}
