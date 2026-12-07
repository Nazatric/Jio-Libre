pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Kadb 2.1.5 ships JVM 25 classfiles for desktop host unit tests; foojay resolves JDK 25 automatically when needed.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Kadb's SPAKE2 Wireless Debugging pairing dependency is published on JitPack.
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.Flyfish233")
            }
        }
    }
}

rootProject.name = "JioEnhanceMobile"
include(":app")
