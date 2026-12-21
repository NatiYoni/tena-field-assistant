pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "tena-field-assistant"
include(":core")
// The rules and sync code have no Android dependency, so `-PcoreOnly` builds and tests them without the Android SDK.
if (!providers.gradleProperty("coreOnly").isPresent) include(":app")
