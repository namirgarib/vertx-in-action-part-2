plugins {
  kotlin("jvm")
  id("application")
}

group = "org.example"
version = "unspecified"

repositories {
  mavenCentral()
}

application {
  mainClass.set("tenksteps.activities.MainKt")
}

dependencies {
  val vertxVersion = project.extra["vertxVersion"]

  testImplementation(kotlin("test"))

  implementation("io.vertx:vertx-core:$vertxVersion")
  implementation("io.vertx:vertx-web:$vertxVersion")
  implementation("org.slf4j:slf4j-api:2.0.9")
  implementation("ch.qos.logback:logback-classic:1.4.11")
  implementation("io.vertx:vertx-pg-client:$vertxVersion")
  implementation("io.vertx:vertx-kafka-client:$vertxVersion")

}

tasks.test {
  useJUnitPlatform()
}
kotlin {
  jvmToolchain(11)
}
