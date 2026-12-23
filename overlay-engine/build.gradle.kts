plugins {
  alias(libs.plugins.android.library)
}

android {
  namespace = "com.bloop.overlay"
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

// Strict architectural boundary: ZERO Jetpack Compose dependencies allowed inside :overlay-engine.
dependencies {
  api(project(":core-system"))
  implementation(libs.androidx.dynamicanimation)
}
