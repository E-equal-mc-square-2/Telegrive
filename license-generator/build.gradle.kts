plugins {
  id("org.jetbrains.kotlin.jvm")
  alias(libs.plugins.kotlin.serialization)
  application
}

java {
  sourceCompatibility = JavaVersion.VERSION_21
  targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
  jvmToolchain(11)
}

kotlin { jvmToolchain(21) }

application {
  mainClass.set("com.telegrive.licensegen.MainKt")
}

dependencies {
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.bouncycastle.prov)
  testImplementation(libs.junit)
}
