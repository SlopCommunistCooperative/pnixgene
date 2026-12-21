plugins {
  alias(libs.plugins.android.library)
}

android {
  namespace = "com.termux.view"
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
  api(project(":termux-terminal-emulator"))
  implementation("androidx.annotation:annotation:1.10.0")
}
