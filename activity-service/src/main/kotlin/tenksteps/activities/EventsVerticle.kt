package tenksteps.activities

import io.vertx.core.AbstractVerticle
import io.vertx.core.Future
import io.vertx.core.Promise
import io.vertx.core.json.JsonObject
import io.vertx.kafka.client.consumer.KafkaConsumer
import io.vertx.kafka.client.consumer.KafkaConsumerRecord
import io.vertx.kafka.client.producer.KafkaProducer
import io.vertx.kafka.client.producer.KafkaProducerRecord
import io.vertx.pgclient.PgException
import io.vertx.sqlclient.Pool
import io.vertx.sqlclient.PoolOptions
import io.vertx.sqlclient.Tuple
import org.slf4j.LoggerFactory
import java.time.LocalDateTime

class EventsVerticle : AbstractVerticle() {
  private val logger = LoggerFactory.getLogger(EventsVerticle::class.java)

  private lateinit var eventConsumer : KafkaConsumer<String, JsonObject>
  private lateinit var updateProducer : KafkaProducer<String, JsonObject>
  private lateinit var pgPool : Pool

  override fun start(startPromise: Promise<Void>) {
    eventConsumer = KafkaConsumer.create(vertx, KafkaConfig.consumer("activity-service"))
    updateProducer = KafkaProducer.create(vertx, KafkaConfig.producer())
    pgPool = Pool.pool(vertx, PgConfig.pgConnectOpts(), PoolOptions())

    eventConsumer.subscribe("incoming.steps")
      .onSuccess { eventConsumer.handler { record ->
        processRecord(record)
        }
        startPromise.complete()
      }
      .onFailure {
        logger.error("Failed to subscribe to Kafka topic", it)
        startPromise.fail(it)
      }
  }

  private fun processRecord(record: KafkaConsumerRecord<String, JsonObject>) {
    insertRecord(record)
      .compose { rec -> generateActivityUpdate(rec) }
      .compose { rec -> commitKafkaConsumerOffset(rec)}
      .onFailure { err ->
        logger.error("Processing error", err)
        retryLater(record)
      }
  }

  private fun generateActivityUpdate(record: KafkaConsumerRecord<String, JsonObject>): Future<KafkaConsumerRecord<String, JsonObject>> {
    val promise = Promise.promise<KafkaConsumerRecord<String, JsonObject>>()

    val deviceId = record.value().getString("deviceId")
    val now = LocalDateTime.now()
    val key = "$deviceId:${now.year}-${now.monthValue}-${now.dayOfMonth}"

    pgPool.preparedQuery(SqlQueries.stepsCountForToday)
      .execute(Tuple.of(deviceId))
      .onSuccess { rows ->
        val row = rows.iterator().next()
        val updateJson = JsonObject()
          .put("deviceId", deviceId)
          .put("timestamp", row.getLocalDateTime(0).toString())
          .put("stepsCount", row.getLong(1))

        updateProducer
          .send(KafkaProducerRecord.create("daily.step.updates", key, updateJson))
          .onSuccess { promise.complete(record) }
          .onFailure { sendErr ->
            promise.fail(sendErr)
          }
      }
      .onFailure { err -> promise.fail(err) }

    return promise.future()
  }

  private fun commitKafkaConsumerOffset(record: KafkaConsumerRecord<String, JsonObject>): Future<KafkaConsumerRecord<String, JsonObject>> {
    val promise = Promise.promise<KafkaConsumerRecord<String, JsonObject>>()

    eventConsumer.commit()
      .onSuccess { promise.complete(record) }
      .onFailure { err ->
        promise.fail(err)
      }

    return promise.future()
  }

  private fun retryLater(record: KafkaConsumerRecord<String, JsonObject>) {
    logger.warn("Retrying subscription connection in 10 seconds...")
    vertx.setTimer(10_000) { processRecord(record) }
  }

  private fun insertRecord(record: KafkaConsumerRecord<String, JsonObject>) : Future<KafkaConsumerRecord<String, JsonObject>> {
    val promise = Promise.promise<KafkaConsumerRecord<String, JsonObject>>()

    val data = record.value()
    val values = Tuple.of(
      data.getString("deviceId"),
      data.getLong("deviceSync"),
      data.getInteger("stepsCount")
    )

    pgPool
      .preparedQuery(SqlQueries.insertStepEvent)
      .execute(values)
      .onSuccess {
        promise.complete(record)
      }
      .onFailure { err ->
        if(err is PgException && err.sqlState == "23505") {
          logger.warn("Duplicate insert, skipping: ${err.message}")
          promise.complete(record)
        } else {
          promise.fail(err)
        }
      }

    return promise.future()
  }


}
