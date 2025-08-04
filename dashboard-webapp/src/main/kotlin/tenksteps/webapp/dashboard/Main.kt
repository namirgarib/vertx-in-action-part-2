package tenksteps.webapp.dashboard

import io.vertx.core.Vertx
import io.vertx.kotlin.coroutines.coAwait
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory

  fun main() {
    System.setProperty("vertx.logger-delegate-factory-class-name", "io.vertx.core.logging.SLF4JLogDelegateFactory")

    val vertx = Vertx.vertx()

    runBlocking {
      try {
        vertx.deployVerticle(DashboardWebAppVerticle()).coAwait()
      } catch (e: Exception) {
        vertx.close()
      }
    }
  }
