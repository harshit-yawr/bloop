plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.bloop.core.data"
  compileSdk = 36

  defaultConfig {
    minSdk = 26
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  api(project(":core-design"))
  api(project(":mascot-sprites"))
  api(libs.kotlinx.coroutines.core)
  api(libs.kotlinx.serialization.json)
  testImplementation(libs.junit)
}
