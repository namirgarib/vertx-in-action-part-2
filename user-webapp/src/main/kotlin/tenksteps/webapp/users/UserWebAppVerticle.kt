package tenksteps.webapp.users

import io.vertx.core.AbstractVerticle
import io.vertx.core.Vertx
import io.vertx.ext.web.Router
import io.vertx.ext.web.handler.StaticHandler
import org.slf4j.LoggerFactory

class UserWebAppVerticle : AbstractVerticle() {

  private val HTTP_PORT = 8080
  private val logger = LoggerFactory.getLogger(UserWebAppVerticle::class.java)

  override fun start() {
    val router = Router.router(vertx)

    router.route().handler(StaticHandler.create("webroot/assets"))
    router.get("/*").handler{ ctx -> ctx.reroute("/index.html")}

    vertx.createHttpServer()
      .requestHandler(router)
      .listen(HTTP_PORT)
  }
}

fun main() {
  System.setProperty("vertx.logger-delegate-factory-class-name", "io.vertx.core.logging.SLF4JLogDelegateFactory")
  val vertx = Vertx.vertx()

  vertx.deployVerticle(UserWebAppVerticle())
}
