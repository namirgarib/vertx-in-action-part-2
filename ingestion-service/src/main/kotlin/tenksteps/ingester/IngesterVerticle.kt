package tenksteps.ingester

import io.vertx.amqp.AmqpClient
import io.vertx.amqp.AmqpClientOptions
import io.vertx.amqp.AmqpMessage
import io.vertx.amqp.AmqpReceiverOptions
import io.vertx.core.AbstractVerticle
import io.vertx.core.Vertx
import io.vertx.core.json.JsonObject
import io.vertx.ext.web.Router
import io.vertx.ext.web.RoutingContext
import io.vertx.ext.web.handler.BodyHandler
import io.vertx.kafka.client.producer.KafkaProducer
import io.vertx.kafka.client.producer.KafkaProducerRecord
import org.slf4j.LoggerFactory


class IngesterVerticle : AbstractVerticle() {

  private val HTTP_PORT = 3002
  private val logger = LoggerFactory.getLogger(IngesterVerticle::class.java)

  private lateinit var updateProducer : KafkaProducer<String, JsonObject>

  override fun start() {
    updateProducer = KafkaProducer.create(vertx, kafkaConfig())

    connectAmqp()

    val router = Router.router(vertx)
    router.post().handler { BodyHandler.create() }
    router.post("/ingest").handler(::httpIngest)

    vertx.createHttpServer()
      .requestHandler(router)
      .listen(HTTP_PORT)
  }

  fun connectAmqp() {
    val client = AmqpClient.create(vertx, amqpConfig())
    val receiverOptions = AmqpReceiverOptions()
      .setAutoAcknowledgement(false)
      .setDurable(true)

    client.connect()
      .onSuccess { connection -> connection.createReceiver("step-events", receiverOptions)
        .onSuccess { receiver -> receiver.handler { message -> handleAmqpMessage(message) } }}
      .onFailure { err ->
        logAmqpError(err)
        retryLater(err)
      }
  }

  private fun kafkaConfig() : Map<String, String> {
    val config = HashMap<String, String>()
    config.put("bootstrap.servers", "localhost:9092")
    config.put("key.serializer", "org.apache.kafka.common.serialization.StringSerializer")
    config.put("value.serializer", "io.vertx.kafka.client.serialization.JsonObjectSerializer")
    config.put("acks", "1")

    return config
  }

  private fun amqpConfig() : AmqpClientOptions {
    return AmqpClientOptions()
      .setHost("localhost")
      .setPort(5672)
      .setUsername("artemis")
      .setPassword("artemis")
  }

  private fun handleAmqpMessage(message: AmqpMessage) {
    if("application/json" != message.contentType() || invalidIngestedJson(message.bodyAsJsonObject())) {
      logger.error("Invalid AMQP message (discarded): {}", message.bodyAsBinary())
      message.accepted()
      return
    }

    val payload = message.bodyAsJsonObject()
    val record = makeKafkaRecord(payload)
    updateProducer.send(record)
      .onSuccess { message.accepted() }
      .onFailure { err ->
        logger.error("AMQP ingestion failed", err)
        message.rejected()
      }
  }

  private fun logAmqpError(err : Throwable?) { logger.error("Whoops AMQP", err) }

  private fun retryLater(err : Throwable) {
    logger.warn("Retrying AMQP connection in 10 seconds due to: ${err.message}")
    vertx.setTimer(10_000) { connectAmqp() }
  }

  private fun invalidIngestedJson(payload : JsonObject) : Boolean {
    return !payload.containsKey("deviceId") || !payload.containsKey("deviceSync") || !payload.containsKey("stepsCount")
  }

  private fun httpIngest(ctx : RoutingContext) {
    val payload = ctx.body().asJsonObject()

    if(invalidIngestedJson(payload)) {
      logger.error("Invalid HTTP JSON (discarded): {}", payload.encode())
      ctx.fail(400)
      return
    }

    val record = makeKafkaRecord(payload)
    updateProducer.send(record)
      .onSuccess { ctx.response().end() }
      .onFailure { err ->
        logger.error("HTTP ingestion failed!", err)
        ctx.fail(500)
      }
  }

  private fun makeKafkaRecord(payload : JsonObject) : KafkaProducerRecord<String, JsonObject> {
    val deviceId = payload.getString("deviceId")
    val recordData = JsonObject()
      .put("deviceId", payload.getString("deviceId"))
      .put("deviceSync", payload.getString("deviceSync"))
      .put("stepsCount", payload.getString("stepsCount"))

    return KafkaProducerRecord.create("incoming.steps", deviceId, recordData)
  }
}

fun main() {
  System.setProperty("vertx.logger-delegate-factory-class-name", "io.vertx.core.logging.SLF4JLogDelegateFactory")
  val vertx = Vertx.vertx()

  vertx.deployVerticle(IngesterVerticle())
}
