// Juuritason build-tiedosto: vain pluginien versiot, ei logiikkaa.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
