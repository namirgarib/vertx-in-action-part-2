package tenksteps.publicapi

import io.vertx.core.Vertx
import io.vertx.kotlin.coroutines.coAwait
import kotlinx.coroutines.runBlocking

suspend fun main() {
  System.setProperty("vertx.logger-delegate-factory-class-name", "io.vertx.core.logging.SLF4JLogDelegateFactory")

  val vertx = Vertx.vertx()
    try {
      vertx.deployVerticle(PublicApiVerticle()).coAwait()
    } catch(e: Exception) {
      vertx.close()
    }

}
