plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.peakaudio.mobile"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.peakaudio.mobile"
    minSdk = 26
    targetSdk = 36
    versionCode = 200
    versionName = "2.0.0"
  }

  signingConfigs {
    create("release") {
      val ksPath = System.getenv("PEAK_AUDIO_KEYSTORE_PATH")
      if (!ksPath.isNullOrBlank()) {
        storeFile = file(ksPath)
        storePassword = System.getenv("PEAK_AUDIO_KEYSTORE_PASS") ?: "peakaudio100"
        keyAlias = System.getenv("PEAK_AUDIO_KEY_ALIAS") ?: "peakaudio"
        keyPassword = System.getenv("PEAK_AUDIO_KEYSTORE_PASS") ?: "peakaudio100"
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      val ksPath = System.getenv("PEAK_AUDIO_KEYSTORE_PATH")
      if (!ksPath.isNullOrBlank()) {
        signingConfig = signingConfigs.getByName("release")
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.activity.compose)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation("androidx.compose.material:material-icons-extended")

  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.media3.common)
  implementation(libs.androidx.media3.ui)

  implementation(libs.coil.compose)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.kotlinx.coroutines.android)

  debugImplementation(libs.androidx.compose.ui.tooling)
  testImplementation(libs.junit)
}
