import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// Für eine neue Version nur diese Zeile erhöhen; GitHub veröffentlicht sie dann von selbst.
val appVersion = "0.4.1"

val sherpaVersion = "1.13.8"
val sherpaSha256 = "633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96"

/** Lädt die Spracherkennung sherpa-onnx, die es nicht in den üblichen Paketquellen gibt. */
abstract class FetchFile : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:OutputFile abstract val target: RegularFileProperty

    @TaskAction
    fun fetch() {
        val bytes = URI(url.get()).toURL().openStream().use { it.readBytes() }
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == sha256.get()) { "Prüfsumme von ${url.get()} stimmt nicht: $actual" }
        target.get().asFile.writeBytes(bytes)
    }
}

val fetchSherpa = tasks.register<FetchFile>("fetchSherpa") {
    url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
    sha256 = sherpaSha256
    target = layout.projectDirectory.file("libs/sherpa-onnx-$sherpaVersion.aar")
}

android {
    namespace = "io.github.lwnz71.reinschrift"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "io.github.lwnz71.reinschrift"
        minSdk = 33
        targetSdk = 36
        versionName = appVersion
        versionCode = appVersion.split('.').fold(0) { code, part -> code * 100 + part.toInt() }
        buildConfigField("String", "REPOSITORY", "\"lwnz71/Reinschrift\"")
        ndk { abiFilters += "arm64-v8a" }
    }

    val keystore = System.getenv("KEYSTORE_FILE")
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "release"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            // Ohne Verkleinerung, weil die Spracherkennung Klassen über ihren Namen anspricht
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        // Schnittstellen für andere Sprachen, die die App nicht braucht
        jniLibs.excludes += setOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(files(fetchSherpa.flatMap { it.target }))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}
