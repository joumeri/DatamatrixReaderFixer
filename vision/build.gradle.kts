// AGP 9: Kotlin-tuki on sisäänrakennettu, erillistä kotlin-android-pluginia ei tarvita.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "fi.dmfixer.vision"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // core näkyy visionin rajapinnassa (DecodeResult, SymbolInfo).
    api(project(":core"))
    // api: sovellus kutsuu OpenCVLoader.initLocal() itse.
    api(libs.opencv)
    implementation(libs.androidx.camera.core)

    testImplementation(platform(libs.junit.bom))
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5:${libs.versions.kotlin.get()}")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

tasks.withType<Test> {
    useJUnitPlatform()
}