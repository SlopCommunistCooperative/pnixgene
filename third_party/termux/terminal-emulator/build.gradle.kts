plugins {
  alias(libs.plugins.android.library)
}

android {
  namespace = "com.termux.emulator"
  compileSdk = 36
  defaultConfig {
    minSdk = 29
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  lint {
    abortOnError = false
  }
}

dependencies {
  implementation("androidx.annotation:annotation:1.10.0")
}
