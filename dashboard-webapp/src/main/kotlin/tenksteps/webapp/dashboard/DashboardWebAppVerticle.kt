package tenksteps.webapp.dashboard

import io.vertx.core.json.JsonArray
import io.vertx.core.json.JsonObject
import io.vertx.ext.bridge.PermittedOptions
import io.vertx.ext.web.handler.sockjs.SockJSBridgeOptions
import io.vertx.kafka.client.consumer.KafkaConsumer
import io.vertx.kafka.client.consumer.KafkaConsumerRecord
import io.vertx.kotlin.coroutines.CoroutineVerticle
import io.vertx.kotlin.coroutines.coAwait
import io.vertx.kotlin.coroutines.dispatcher
import io.vertx.ext.web.Router
import io.vertx.ext.web.client.WebClient
import io.vertx.ext.web.codec.BodyCodec
import io.vertx.ext.web.handler.StaticHandler
import io.vertx.ext.web.handler.sockjs.SockJSHandler
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

class DashboardWebAppVerticle : CoroutineVerticle() {

  companion object {
    private const val HTTP_PORT = 8081
    private val logger = LoggerFactory.getLogger(DashboardWebAppVerticle::class.java)
  }

  private val publicRanking = ConcurrentHashMap<String, JsonObject>()

  override suspend fun start() {
    val router = Router.router(vertx)

    setupKafkaConsumers()

    val sockJSHandler = SockJSHandler.create(vertx)
    val bridgeOptions = SockJSBridgeOptions()
      .addInboundPermitted(PermittedOptions().setAddressRegex("client.updates.*"))
      .addOutboundPermitted(PermittedOptions().setAddressRegex("client.updates.*"))

    router.route("/eventbus/*").subRouter(sockJSHandler.bridge(bridgeOptions))

    router.route().handler(StaticHandler.create("webroot/assets"))
    router.get("/*").handler { ctx -> ctx.reroute("/index.html") }

    vertx.createHttpServer()
      .requestHandler(router)
      .listen(HTTP_PORT)
      .coAwait()

    logger.info("HTTP server started on port {}", HTTP_PORT)

    launch(vertx.dispatcher()) {
      hydrate()
    }
  }

  private fun setupKafkaConsumers() {
    launch(vertx.dispatcher()) {
      try {
        val consumer = KafkaConsumer.create<String, JsonObject>(
          vertx,
          KafkaConfig.consumerConfig("dashboard-webapp-throughput")
        )
        consumer.subscribe("event-stats.throughput").coAwait()

        consumer.handler { record ->
          try {
              forwardKafkaRecord(record, "client.updates.throughput")
          } catch (ex: Exception) {
            logger.error("Error in client.updates.throughput", ex)
          }
        }
      } catch (e: Exception) {
        logger.error("Error in throughput consumer", e)
      }
    }

    launch(vertx.dispatcher()) {
      try {
        val consumer = KafkaConsumer.create<String, JsonObject>(
          vertx,
          KafkaConfig.consumerConfig("dashboard-webapp-city-trend")
        )
        consumer.subscribe("event-stats.city-trend.updates").coAwait()

        consumer.handler { record ->
          try {
              forwardKafkaRecord(record, "client.updates.city-trend")
          } catch (ex : Exception) {
            logger.error("Error in client.updates.city-trend", ex)
          }
        }
      } catch (e: Exception) {
        logger.error("Error in city trend consumer", e)
      }
    }

    launch(vertx.dispatcher()) {
      try {
        val consumer = KafkaConsumer.create<String, JsonObject>(
          vertx,
          KafkaConfig.consumerConfig("dashboard-webapp-ranking")
        )
        consumer.subscribe("event-stats.user-activity.updates").coAwait()

        val channel = Channel<KafkaConsumerRecord<String, JsonObject>>(Channel.UNLIMITED)

        consumer.handler{ record ->
          try {
              if(record.value().getBoolean("makePublic") == true) {
                launch { channel.send(record) }
              }
          } catch(ex: Exception) {
            logger.error("Error in filtering record for client.updates.ranking")
          }
        }

        channel.consumeAsFlow()
          .buffer()
          .chunked(5.seconds)
          .collect { records ->
            if (records.isNotEmpty()) {
              updatePublicRanking(records)
            }
          }
      } catch (e: Exception) {
        logger.error("Error in ranking consumer", e)
      }
    }
  }

  private suspend fun hydrate() {
    val webClient = WebClient.create(vertx)

    delay(5.seconds)

    var retries = 5
    while (retries > 0) {
      try {
        val response = webClient
          .get(3001, "localhost", "/ranking-last-24-hours")
          .`as`(BodyCodec.jsonArray())
          .send()
          .coAwait()

        val rankings = response.body()

        coroutineScope {
          rankings.forEach { entry ->
            launch {
              try {
                val json = entry as JsonObject
                val deviceOwner = whoOwnsDevice(webClient, json)
                val withProfile = fillWithUserProfile(webClient, deviceOwner)
                hydrateEntryIfPublic(withProfile)
              } catch (e: Exception) {
                logger.error("Error processing ranking entry", e)
              }
            }
          }
        }

        logger.info("Hydration completed")
        break
      } catch (e: Exception) {
        logger.error("Hydration error, retries left: {}", retries - 1, e)
        retries--
        if (retries > 0) {
          delay(2.seconds)
        }
      }
    }
  }

  private fun hydrateEntryIfPublic(data: JsonObject) {
    if (data.getBoolean("makePublic") == true) {
      data.put("timestamp", Instant.now().toString())
      publicRanking[data.getString("username")] = data
    }
  }

  private suspend fun fillWithUserProfile(webClient: WebClient, json: JsonObject): JsonObject {
    var retries = 5
    while (retries > 0) {
      try {
        val response = webClient
          .get(3000, "localhost", "/${json.getString("username")}")
          .`as`(BodyCodec.jsonObject())
          .send()
          .coAwait()

        return response.body().mergeIn(json)
      } catch (e: Exception) {
        retries--
        if (retries == 0) throw e
        delay(1.seconds)
      }
    }
    throw IllegalStateException("Failed after all retries")
  }

  private suspend fun whoOwnsDevice(webClient: WebClient, json: JsonObject): JsonObject {
    var retries = 5
    while (retries > 0) {
      try {
        val response = webClient
          .get(3000, "localhost", "/owns/${json.getString("deviceId")}")
          .`as`(BodyCodec.jsonObject())
          .send()
          .coAwait()

        return response.body().mergeIn(json)
      } catch (e: Exception) {
        retries--
        if (retries == 0) throw e
        delay(1.seconds)
      }
    }
    throw IllegalStateException("Failed after all retries")
  }

  private fun updatePublicRanking(records: List<KafkaConsumerRecord<String, JsonObject>>) {
    copyBetterScores(records)
    pruneOldEntries()
    vertx.eventBus().publish("client.updates.publicRanking", computeRanking())
  }

  private fun computeRanking(): JsonArray {
    val ranking = publicRanking.values
      .sortedByDescending { it.getLong("stepsCount") }
      .map { json ->
        JsonObject()
          .put("username", json.getString("username"))
          .put("stepsCount", json.getLong("stepsCount"))
          .put("city", json.getString("city"))
      }

    return JsonArray(ranking)
  }

  private fun pruneOldEntries() {
    val now = Instant.now()
    publicRanking.entries.removeIf { entry ->
      val timestamp = Instant.parse(entry.value.getString("timestamp"))
      ChronoUnit.DAYS.between(timestamp, now) >= 1L
    }
  }

  private fun copyBetterScores(records: List<KafkaConsumerRecord<String, JsonObject>>) {
    records.forEach { record ->
      val json = record.value()
      val stepsCount = json.getLong("stepsCount")
      val username = json.getString("username")
      val previousData = publicRanking[username]

      if (previousData == null || previousData.getLong("stepsCount") < stepsCount) {
        publicRanking[username] = json
      }
    }
  }

  private fun forwardKafkaRecord(record: KafkaConsumerRecord<String, JsonObject>, destination: String) {
    vertx.eventBus().publish(destination, record.value())
  }
}

// Extension function for time-based chunking
fun <T> Flow<T>.chunked(duration: kotlin.time.Duration): Flow<List<T>> = channelFlow {
  val chunks = mutableListOf<T>()
  val ticker = launch {
    while (isActive) {
      delay(duration)
      if (chunks.isNotEmpty()) {
        send(chunks.toList())
        chunks.clear()
      }
    }
  }

  try {
    collect { value ->
      chunks.add(value)
    }
    if (chunks.isNotEmpty()) {
      send(chunks.toList())
    }
  } finally {
    ticker.cancel()
  }
}
