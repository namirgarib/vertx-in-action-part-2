plugins {
  kotlin("jvm")
  application
}

val vertxVersion: String by rootProject.extra
val logbackClassicVersion: String by rootProject.extra

repositories {
  mavenCentral()
}

dependencies {
  implementation("io.vertx:vertx-core:$vertxVersion")
  implementation("io.vertx:vertx-web:$vertxVersion")
  implementation("io.vertx:vertx-web-client:$vertxVersion")
  implementation("io.vertx:vertx-auth-jwt:$vertxVersion")

  implementation("io.vertx:vertx-lang-kotlin:$vertxVersion")
  implementation("io.vertx:vertx-lang-kotlin-coroutines:$vertxVersion")

  implementation("ch.qos.logback:logback-classic:$logbackClassicVersion")

  testImplementation(kotlin("test"))
}

application {
  mainClass.set("tenksteps.publicapi.MainKt")
}

tasks.test {
  useJUnitPlatform()
}
kotlin {
  jvmToolchain(11)
}
