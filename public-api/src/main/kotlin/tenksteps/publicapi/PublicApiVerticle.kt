package tenksteps.publicapi

import io.vertx.core.http.HttpMethod
import io.vertx.core.http.HttpResponseExpectation
import io.vertx.core.json.JsonObject
import io.vertx.ext.auth.JWTOptions
import io.vertx.ext.auth.PubSecKeyOptions
import io.vertx.ext.auth.jwt.JWTAuth
import io.vertx.ext.auth.jwt.JWTAuthOptions
import io.vertx.ext.web.Router
import io.vertx.ext.web.RoutingContext
import io.vertx.ext.web.client.WebClient
import io.vertx.ext.web.codec.BodyCodec
import io.vertx.ext.web.handler.BodyHandler
import io.vertx.ext.web.handler.CorsHandler
import io.vertx.ext.web.handler.JWTAuthHandler
import io.vertx.kotlin.coroutines.CoroutineVerticle
import io.vertx.kotlin.coroutines.coAwait
import io.vertx.kotlin.coroutines.dispatcher
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

class PublicApiVerticle : CoroutineVerticle() {

  companion object {
    private const val HTTP_PORT = 4000
    private val logger = LoggerFactory.getLogger(PublicApiVerticle::class.java)
  }

  private lateinit var webClient: WebClient
  private lateinit var jwtAuth: JWTAuth

  override suspend fun start() {
    val publicKey: String
    val privateKey: String
    try {
        publicKey = CryptoHelper.publicKey()
        privateKey = CryptoHelper.privateKey()
    } catch(e: Exception) {
      logger.error("Failed to load keys", e)
      throw e
    }

    jwtAuth = JWTAuth.create(vertx, JWTAuthOptions()
      .addPubSecKey(PubSecKeyOptions().setAlgorithm("RS256").setBuffer(publicKey))
      .addPubSecKey(PubSecKeyOptions().setAlgorithm("RS256").setBuffer(privateKey))
    )

    val router = Router.router(vertx)

    router.route().handler(CorsHandler.create().apply {
      allowedHeaders(setOf(
        "x-requested-with", "Access-Control-Allow-Origin", "origin",
        "Content-Type", "accept", "Authorization"
      ))
      allowedMethods(setOf(HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.OPTIONS))
    })

    val bodyHandler = BodyHandler.create()
    router.post().handler(bodyHandler)
    router.put().handler(bodyHandler)

    val prefix = "/api/v1"
    val jwtHandler = JWTAuthHandler.create(jwtAuth)

    router.post("$prefix/register").handler { ctx -> launchHandler(ctx) { register(ctx) } }
    router.post("$prefix/token").handler { ctx -> launchHandler(ctx) { token(ctx) } }

    router.get("$prefix/:username")
      .handler(jwtHandler)
      .handler{ ctx -> launchHandler(ctx) { checkUser(ctx); fetchUser(ctx) } }

    router.put("$prefix/:username")
      .handler(jwtHandler)
      .handler{ ctx -> launchHandler(ctx) { checkUser(ctx); updateUser(ctx) } }

    router.get("$prefix/:username/total")
      .handler(jwtHandler)
      .handler { ctx -> launchHandler(ctx) { checkUser(ctx); totalSteps(ctx) } }

    router.get("$prefix/:username/:year/:month")
      .handler(jwtHandler)
      .handler { ctx -> launchHandler(ctx) { checkUser(ctx); monthlySteps(ctx) } }

    router.get("$prefix/:username/:year/:month/:day")
      .handler(jwtHandler)
      .handler { ctx -> launchHandler(ctx) { checkUser(ctx); dailySteps(ctx) } }

    webClient = WebClient.create(vertx)

    vertx.createHttpServer()
      .requestHandler(router)
      .listen(HTTP_PORT)
      .coAwait()
  }

  private fun launchHandler(ctx: RoutingContext, block: suspend() -> Unit) {
    launch(ctx.vertx().dispatcher()) {
      try {
          block()
      } catch(e: Throwable) {
        logger.error("Handler failure: ", e)
        ctx.fail(500)
      }
    }
  }

  private suspend fun checkUser(ctx: RoutingContext) {
    val subject = ctx.user().principal().getString("sub")
    if(ctx.pathParam("username") != subject) {
      ctx.response().setStatusCode(403).end()
    }
  }

  private suspend fun register(ctx: RoutingContext) {
    val response = webClient.post(3000, "localhost", "/register")
      .putHeader("Content-Type", "application/json")
      .sendJsonObject(ctx.body().asJsonObject())
      .coAwait()

    ctx.response().setStatusCode(response.statusCode()).end()
  }

  //TODO: test functionality
  private suspend fun token(ctx: RoutingContext) {
    val payload = ctx.body().asJsonObject()
    val username = payload.getString("username")

    try {
      webClient
        .post(3000, "localhost", "/authenticate")
        .sendJsonObject(payload)
        .expecting(HttpResponseExpectation.SC_SUCCESS)
        .coAwait()

      val user = fetchUserDetails(username)
      val deviceId = user.bodyAsJsonObject().getString("deviceId")
      val token = makeJwtToken(username, deviceId)
      ctx.response().putHeader("Content-Type", "application/jwt").end(token)
    } catch (e: Exception) {
      logger.error("Auth error", e)
      ctx.fail(401)
    }
  }

  // TODO: add logging checks
  private suspend fun fetchUser(ctx: RoutingContext) {
    val username = ctx.pathParam("username")
    val resp = fetchUserDetails(username)

    forwardJsonOrStatusCode(ctx, resp.statusCode(), resp.bodyAsJsonObject())
  }

  private suspend fun updateUser(ctx: RoutingContext) {
    webClient.put(3000, "localhost", "/${ctx.pathParam("username")}")
      .putHeader("Content-Type", "application/json")
      .send()
      .expecting(HttpResponseExpectation.SC_OK)
      .coAwait()

    ctx.response().end()
  }

  private suspend fun totalSteps(ctx: RoutingContext) {
    val deviceId = ctx.user().principal().getString("deviceId")
    val resp = webClient.get(3001, "localhost", "/$deviceId/total")
      .`as`(BodyCodec.jsonObject())
      .send()
      .coAwait()
    forwardJsonOrStatusCode(ctx, resp.statusCode(), resp.bodyAsJsonObject())
  }

  private suspend fun monthlySteps(ctx: RoutingContext) {
    val deviceId = ctx.user().principal().getString("deviceId")
    val path = "/$deviceId/${ctx.pathParam("year")}/${ctx.pathParam("month")}"
    val resp = webClient.get(3001, "localhost", path)
      .`as`(BodyCodec.jsonObject())
      .send()
      .coAwait()
    forwardJsonOrStatusCode(ctx, resp.statusCode(), resp.bodyAsJsonObject())
  }

  private suspend fun dailySteps(ctx: RoutingContext) {
    val deviceId = ctx.user().principal().getString("deviceId")
    val path = "/$deviceId/${ctx.pathParam("year")}/${ctx.pathParam("month")}/${ctx.pathParam("day")}"
    val resp = webClient.get(3001, "localhost", path)
      .`as`(BodyCodec.jsonObject())
      .send()
      .coAwait()
    forwardJsonOrStatusCode(ctx, resp.statusCode(), resp.bodyAsJsonObject())
  }


  // TODO: Add logging in the middle to check functionality
  private fun makeJwtToken(username: String, deviceId: String): String {
    val claims = JsonObject().put("deviceId", deviceId)
    val options = JWTOptions()
      .setAlgorithm("RS256")
      .setExpiresInMinutes(10000)
      .setIssuer("10k-steps-api")
      .setSubject(username)

    return jwtAuth.generateToken(claims, options)
  }

  private fun forwardJsonOrStatusCode(ctx: RoutingContext, code: Int, json: JsonObject) {
    if(code != 200) {
      ctx.response().setStatusCode(code).end()
    } else {
      ctx.response()
        .putHeader("Content-Type", "application/json")
        .end(json.encode())
    }
  }

  private suspend fun fetchUserDetails(username: String) =
    webClient.get(3000, "localhost", "/$username")
      .`as`(BodyCodec.jsonObject())
      .send()
      .expecting(HttpResponseExpectation.SC_OK)
      .coAwait()

}
