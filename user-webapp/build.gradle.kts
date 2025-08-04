import com.github.gradle.node.yarn.task.YarnTask
import com.github.gradle.node.yarn.task.YarnInstallTask

plugins {
  kotlin("jvm")
  id("application")
  id("com.github.node-gradle.node") version "7.0.2"
}

group = "org.example"
version = "unspecified"

repositories {
  mavenCentral()
}

application {
  mainClass.set("tenksteps.webapp.users.UserWebAppVerticleKt")
}

dependencies {
  val vertxVersion = project.extra["vertxVersion"]

  testImplementation(kotlin("test"))
  implementation("io.vertx:vertx-core:$vertxVersion")
  implementation("io.vertx:vertx-web:$vertxVersion")
  implementation("org.slf4j:slf4j-api:2.0.9")
  implementation("ch.qos.logback:logback-classic:1.4.11")
}

kotlin {
  jvmToolchain(11)
}

tasks.test {
  useJUnitPlatform()
}

node {
  version.set("18.17.1")
  yarnVersion.set("1.22.19")
  download.set(true)
  nodeProjectDir.set(file(projectDir))
}

val yarnInstall by tasks.registering(YarnInstallTask::class)

val buildVueApp by tasks.registering(YarnTask::class) {
  dependsOn(yarnInstall)
  group = "build"
  description = "Build the Vue.js frontend"
  args.set(listOf("build"))

  inputs.files("package.json", "yarn.lock")
  inputs.dir("src")
  outputs.dir("dist")
}

tasks.register<Copy>("copyVueDist") {
  dependsOn(buildVueApp)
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
