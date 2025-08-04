package tenksteps.webapp.dashboard

object KafkaConfig {
  fun consumerConfig(group: String): Map<String, String> = mapOf(
    "bootstrap.servers" to "localhost:9092",
    "key.deserializer" to "org.apache.kafka.common.serialization.StringDeserializer",
    "value.deserializer" to "io.vertx.kafka.client.serialization.JsonObjectDeserializer",
    "auto.offset.reset" to "earliest",
    "enable.auto.commit" to "true",
    "group.id" to group
  )
}
