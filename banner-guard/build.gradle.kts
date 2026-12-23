import java.util.Properties
plugins { alias(libs.plugins.android.application) }

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
  if (keystorePropsFile.isFile) keystorePropsFile.inputStream().use { load(it) }
}
val hasReleaseSigning = keystorePropsFile.isFile &&
  listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all {
    !keystoreProps.getProperty(it).isNullOrBlank()
  }

android {
  namespace = "com.bloop.guard"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.bloop.guard"
    minSdk = 26
    targetSdk = 35
    versionCode = 1
    versionName = "1.0.0"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = file(keystoreProps.getProperty("storeFile"))
        storePassword = keystoreProps.getProperty("storePassword")
        keyAlias = keystoreProps.getProperty("keyAlias")
        keyPassword = keystoreProps.getProperty("keyPassword")
      }
    }
  }


  buildTypes {
    debug { applicationIdSuffix = ".debug" }
    release {
      if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}
