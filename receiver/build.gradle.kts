plugins {
  alias(libs.plugins.android.application)
}

android {
  namespace = "com.romandev.firetvcast.receiver"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.romandev.firetvcast.receiver"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"
  }

  buildTypes {
    release {
      isMinifyEnabled = false
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    aidl = false
    buildConfig = false
    shaders = false
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  implementation(libs.androidx.core.ktx)

  // Reproductor (reemplaza a depender de que la tele tenga VLC u otro player instalado;
  // con este propio, sí se puede hacer seek exacto, cosa que un `am start` por ADB no puede).
  implementation(libs.media3.exoplayer)
  implementation(libs.media3.exoplayer.hls)
  implementation(libs.media3.datasource)
  implementation(libs.media3.ui)

  testImplementation(libs.junit)
}
