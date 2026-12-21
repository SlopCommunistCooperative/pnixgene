pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("androidx.*")
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google {
      content {
        includeGroupByRegex("androidx.*")
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
      }
    }
    mavenCentral()
    maven {
      name = "WLDroidLocal"
      url = file("third_party/wldroid-maven").toURI()
      content { includeGroup("nu.shel.wldroid") }
    }
  }
}

plugins {
  id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "Pnixgene"

include(":app")
include(":termux-terminal-emulator")
project(":termux-terminal-emulator").projectDir = file("third_party/termux/terminal-emulator")
include(":termux-terminal-view")
project(":termux-terminal-view").projectDir = file("third_party/termux/terminal-view")
