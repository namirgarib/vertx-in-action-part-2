plugins {
  kotlin("jvm") apply false
}

allprojects {
  repositories {
    mavenCentral()
  }

  extra["vertxVersion"] = "5.0.1"
  extra["logbackClassicVersion"] = "1.5.13"


}

dependencies {

}

subprojects {
  configurations.all {
    resolutionStrategy {
      force("ch.qos.logback:logback-classic:1.4.11")
      force("org.slf4j:slf4j-api:2.0.9")
    }
  }
}
