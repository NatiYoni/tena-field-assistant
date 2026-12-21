// The Android and KSP plugins are declared in app/ only, so `-PcoreOnly` never needs Google's repository.
plugins {
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
