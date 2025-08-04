package tenksteps.activities

import io.vertx.core.Vertx
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("Main")

fun main() {
  System.setProperty("vertx.logger-delegate-factory-class-name", "io.vertx.core.logging.SLF4JLogDelegateFactory")
  val vertx = Vertx.vertx()

  vertx.deployVerticle(EventsVerticle())
    .compose { vertx.deployVerticle(ActivityApiVerticle()) }
    .onSuccess {
      logger.info("HTTP server started on port {}", ActivityApiVerticle.HTTP_PORT)
    }
    .onFailure { err ->
      logger.error("Whoops!", err)
    }
}
