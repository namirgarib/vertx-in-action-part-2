import com.github.gradle.node.yarn.task.YarnTask

plugins {
  kotlin("jvm")
  application
  id("com.github.node-gradle.node") version "7.0.1"
}

val vertxVersion: String by rootProject.extra
val logbackClassicVersion: String by rootProject.extra

dependencies {
  implementation("io.vertx:vertx-core:$vertxVersion")
  implementation("io.vertx:vertx-web:$vertxVersion")
  implementation("io.vertx:vertx-web-client:$vertxVersion")
  implementation("io.vertx:vertx-kafka-client:$vertxVersion") {
    exclude(group = "org.slf4j")
    exclude(group = "log4j")
  }

  implementation("io.vertx:vertx-lang-kotlin:$vertxVersion")
  implementation("io.vertx:vertx-lang-kotlin-coroutines:$vertxVersion")
  implementation(kotlin("stdlib-jdk8"))
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")

  implementation("ch.qos.logback:logback-classic:$logbackClassicVersion")
}

application {
  mainClass.set("tenksteps.webapp.dashboard.MainKt")
}

java {
  sourceCompatibility = JavaVersion.VERSION_11
  targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
  compilerOptions {
    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    freeCompilerArgs.add("-Xjsr305=strict")
  }
}

node {
  version.set("18.17.0")
  yarnVersion.set("1.22.19")
  download.set(true)
}

tasks.register<YarnTask>("buildVueApp") {
  dependsOn("yarn")
  inputs.file("package.json")
  inputs.file("yarn.lock")
  inputs.dir("src")
  outputs.dir("dist")
  args.set(listOf("build"))
}

tasks.register<Copy>("copyVueDist") {
  dependsOn("buildVueApp")
  from("$projectDir/dist")
  into("$projectDir/src/main/resources/webroot/assets")
}

tasks.named("processResources") {
  dependsOn("copyVueDist")
}

tasks.named<Delete>("clean") {
  delete("$projectDir/dist")
  delete("$projectDir/src/main/resources/webroot/assets")
}

tasks.test {
  useJUnitPlatform()
}
