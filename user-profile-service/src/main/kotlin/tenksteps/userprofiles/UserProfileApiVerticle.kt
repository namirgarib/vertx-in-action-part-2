package tenksteps.userprofiles

import io.vertx.core.Future
import io.vertx.core.Vertx
import io.vertx.core.json.JsonObject
import io.vertx.ext.auth.mongo.MongoAuthentication
import io.vertx.ext.auth.mongo.MongoAuthenticationOptions
import io.vertx.ext.auth.mongo.MongoAuthorizationOptions
import io.vertx.ext.auth.mongo.MongoUserUtil
import io.vertx.ext.mongo.MongoClient
import io.vertx.core.AbstractVerticle
import io.vertx.ext.auth.authentication.UsernamePasswordCredentials
import io.vertx.ext.web.Router
import io.vertx.ext.web.RoutingContext
import io.vertx.ext.web.handler.BodyHandler
import org.slf4j.LoggerFactory
import java.util.regex.Pattern

class UserProfileApiVerticle : AbstractVerticle() {
  private val HTTP_PORT = 3000
  private val logger = LoggerFactory.getLogger(UserProfileApiVerticle::class.java)

  private lateinit var mongoClient : MongoClient
  private lateinit var authProvider : MongoAuthentication
  private lateinit var userUtil : MongoUserUtil

  private val validUsername : Pattern = Pattern.compile("\\w[\\w+|-]*")
  private val validDeviceId : Pattern = Pattern.compile("\\w[\\w+|-]*")
  private val validEmail : Pattern = Pattern.compile("^[a-zA-Z0-9_+&*-]+(?:\\.[a-zA-Z0-9_+&*-]+)*@(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,7}$")

  private fun mongoConfig() : JsonObject {
    return JsonObject()
      .put("host", "localhost")
      .put("port", 27017)
      .put("db_name", "profiles")
  }

  override fun start() {
    mongoClient = MongoClient.createShared(vertx, mongoConfig())
    authProvider = MongoAuthentication.create(mongoClient, MongoAuthenticationOptions())
    userUtil = MongoUserUtil.create(mongoClient, MongoAuthenticationOptions(), MongoAuthorizationOptions())

    val router : Router = Router.router(vertx)
    val bodyHandler : BodyHandler = BodyHandler.create()
    router.post().handler(bodyHandler)
    router.put().handler(bodyHandler)
    router.post("/register")
      .handler(::validateRegistration)
      .handler(::register)
    router.get("/:username").handler(::fetchUser)
    router.put("/:username").handler(::updateUser)
    router.post("/authenticate").handler(::printMessage).handler(::authenticate) // FIX authenticate
    router.get("/owns/:deviceId").handler(::whoOwns)

    vertx.createHttpServer()
      .requestHandler(router)
      .listen(HTTP_PORT)
  }


  private fun printMessage(ctx: RoutingContext) {
    logger.info("auth invoked")
    ctx.next()
  }
  private fun validateRegistration(ctx : RoutingContext) {
    val body = jsonBody(ctx)

    if(anyRegistrationFieldIsMissing(body) || anyRegistrationFieldIsWrong(body)) {
      ctx.fail(400)
    } else ctx.next()
  }

  private fun anyRegistrationFieldIsMissing(body: JsonObject) : Boolean {
    return !(body.containsKey("username") &&
      body.containsKey("password") &&
      body.containsKey("email") &&
      body.containsKey("city") &&
      body.containsKey("deviceId") &&
      body.containsKey("makePublic")
      )
  }

  private fun anyRegistrationFieldIsWrong(body: JsonObject) : Boolean {
    return !validUsername.matcher(body.getString("username")).matches() ||
      !validEmail.matcher(body.getString("email")).matches() ||
      body.getString("password").trim().isEmpty() ||
      !validDeviceId.matcher(body.getString("deviceId")).matches()
  }


  private fun jsonBody(ctx : RoutingContext) : JsonObject {
    return if(ctx.body().length() == 0) {
      JsonObject()
    } else {
      ctx.body().asJsonObject()
    }
  }

  private fun register(ctx : RoutingContext) {
    val body = jsonBody(ctx)
    val username = body.getString("username")
    val password = body.getString("password")

    val extraInfo : JsonObject = JsonObject()
      .put("\$set", JsonObject()
        .put("email", body.getString("email"))
        .put("city", body.getString("city"))
        .put("deviceId", body.getString("deviceId"))
        .put("makePublic", body.getBoolean("makePublic")))

    userUtil
      .createUser(username, password)
      .compose {
        docId -> insertExtraInfo(extraInfo, docId)
      }
      .onSuccess{ completeRegistration(ctx) }
      .onFailure{ err -> handleRegistrationError(ctx, err) }
  }

  private fun insertExtraInfo(extraInfo : JsonObject, docId : String) : Future<JsonObject> {
    val query = JsonObject().put("_id", docId)

    return mongoClient
      .findOneAndUpdate("user", query, extraInfo)
      .recover{ err -> deleteIncompleteUser(query, err)}
  }

  private fun completeRegistration(ctx : RoutingContext) {
    ctx.response().end()
  }

  private fun handleRegistrationError(ctx : RoutingContext, err : Throwable) {
    if(isIndexViolated(err)) {
      logger.error("Registration failure: {}", err.message)
      ctx.fail(409)
    } else fail500(ctx, err)
  }

  private fun deleteIncompleteUser(query : JsonObject, err : Throwable) : Future<JsonObject> {
    return if(isIndexViolated(err)) {
      mongoClient
        .removeDocument("user", query)
        .compose { Future.failedFuture<JsonObject>(err) }
    } else Future.failedFuture(err)
  }

  private fun isIndexViolated(err : Throwable) : Boolean {
    return err.message?.contains("E11000") == true
  }

  private fun fetchUser(ctx : RoutingContext) {
    val username = ctx.pathParam("username")

    val query = JsonObject()
      .put("username", username)

    logger.info("LOGGING FROM fetchUser method!!!!!")

    val fields = JsonObject()
      .put("_id", 0)
      .put("username", 1)
      .put("email", 1)
      .put("deviceId", 1)
      .put("city", 1)
      .put("makePublic", 1)

    mongoClient
      .findOne("user", query, fields)
      .onSuccess { json -> completeFetchRequest(ctx, json) }
      .onFailure { err -> handleFetchError(ctx, err) }
  }

  private fun completeFetchRequest(ctx : RoutingContext, json : JsonObject) {
    ctx.response()
      .putHeader("Content-Type", "application/json")
      .end(json.encode())
  }

  private fun handleFetchError(ctx : RoutingContext, err : Throwable) {
    if (err is NoSuchElementException) { ctx.fail(404) }
    else fail500(ctx, err)
  }

  private fun updateUser(ctx : RoutingContext) {
    val username = ctx.pathParam("username")
    val body = jsonBody(ctx)

    val query = JsonObject().put("username", username)
    var updates = JsonObject()

    if(body.containsKey("city")) {
      updates.put("city", body.getString("city"))
    }

    if(body.containsKey("email")) {
      updates.put("email", body.getString("email"))
    }

    if(body.containsKey("makePublic")) {
      updates.put("makePublic", body.getBoolean("makePublic"))
    }

    if(updates.isEmpty) {
      ctx.response()
        .setStatusCode(200)
        .end()
      return
    }

    updates = JsonObject()
      .put("\$set", updates)

    mongoClient
      .findOneAndUpdate("user", query, updates)
      .onSuccess { completeEmptySuccess(ctx) }
      .onFailure { err -> handleUpdateError(ctx, err) }
  }

  private fun completeEmptySuccess(ctx : RoutingContext) {
    ctx.response().setStatusCode(200).end()
  }

  private fun handleUpdateError(ctx : RoutingContext, err: Throwable) {
    fail500(ctx, err)
  }

  private fun authenticate(ctx : RoutingContext) {
    try {
      val credentials = credentialsFromBody(ctx)
      authProvider.authenticate(credentials)
        .onSuccess { completeEmptySuccess(ctx) }
        .onFailure { err -> handleAuthenticationError(ctx, err) }
    } catch(e: Exception) {
      println("Unexpected exception while trying to authenticate user")
      fail500(ctx, e)
    }
  }

  private fun credentialsFromBody(ctx: RoutingContext) : UsernamePasswordCredentials {
    val body = jsonBody(ctx)
    val username = body.getString("username") ?: throw IllegalArgumentException("Username missing")
    val password = body.getString("password") ?: throw IllegalArgumentException("Password missing")
    val json = JsonObject()
      .put("username", username)
      .put("password", password)

    return UsernamePasswordCredentials(json)
  }

  private fun handleAuthenticationError(ctx : RoutingContext, err: Throwable) {
    logger.error("Authentication problem: {}", err.message)
    ctx.response().setStatusCode(401).end()
  }

  private fun whoOwns(ctx : RoutingContext) {
    val deviceId = ctx.pathParam("deviceId")

    val query = JsonObject().put("deviceId", deviceId)

    val fields = JsonObject()
      .put("_id", 0)
      .put("username", 1)
      .put("deviceId", 1)

    mongoClient
      .findOne("user", query, fields)
      .onSuccess{ json -> completeFetchRequest(ctx, json) }
      .onFailure { err -> handleFetchError(ctx, err) }
  }

  private fun fail500(ctx : RoutingContext, err : Throwable) {
    logger.error("Woops", err)
    ctx.fail(500)
  }

}

fun main() {
  println("Hello from main")
  System.setProperty("vertx.logger-delegate-factory-class-name", "io.vertx.core.logging.SLF4JLogDelegateFactory");
  Vertx.vertx().deployVerticle(UserProfileApiVerticle())
}
