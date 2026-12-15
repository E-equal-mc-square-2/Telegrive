plugins {
  id("org.jetbrains.kotlin.jvm")
  alias(libs.plugins.kotlin.serialization)
  application
}

java {
  sourceCompatibility = JavaVersion.VERSION_11
  targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
  jvmToolchain(11)
}

application {
  mainClass.set("com.telegrive.licensegen.MainKt")
}

dependencies {
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.bouncycastle.prov)
  testImplementation(libs.junit)
}
