import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val releaseKeystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
val releaseStorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
val releaseSigningConfigured = listOf(
    releaseKeystorePath,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
).all { !it.isNullOrBlank() }

val sherpaAar = layout.projectDirectory.file("libs/sherpa-onnx-2.0.4.aar").asFile
val sherpaAarSha256 = "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc"
val fetchSherpaAar = tasks.register("fetchSherpaOnnxAar") {
    outputs.file(sherpaAar)
    doLast {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { byteValue -> "%02x".format(byteValue.toInt() and 0xff) }
        }
        if (sherpaAar.isFile && sha256(sherpaAar) == sherpaAarSha256) return@doLast

        sherpaAar.parentFile.mkdirs()
        val temporary = File(sherpaAar.parentFile, sherpaAar.name + ".download")
        temporary.delete()
        val connection = URL(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
        ).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 120_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "OfflineLLM-Enhanced-build/1.0")
            check(connection.responseCode in 200..299) {
                "Could not download the pinned Sherpa-ONNX Android AAR (HTTP ${connection.responseCode})."
            }
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output -> input.copyTo(output) }
            }
        } finally {
            connection.disconnect()
        }
        val actualHash = sha256(temporary)
        check(actualHash == sherpaAarSha256) {
            temporary.delete()
            "Sherpa-ONNX AAR SHA-256 mismatch: ${actualHash}"
        }
        check(!sherpaAar.exists() || sherpaAar.delete()) {
            temporary.delete()
            "Could not replace the previous Sherpa-ONNX AAR."
        }
        check(temporary.renameTo(sherpaAar)) {
            temporary.delete()
            "Could not finalize the Sherpa-ONNX AAR."
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(fetchSherpaAar)
}

android {
    namespace = "com.jegly.offlineLLM"

    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.jegly.offlineLLM"
        minSdk = 33
        targetSdk = 37

        // CI release builds pass these; local builds use the defaults.
        versionCode = providers.gradleProperty("appVersionCode").map(String::toInt).getOrElse(11)
        versionName = providers.gradleProperty("appVersionName").getOrElse("5.1.3")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(requireNotNull(releaseKeystorePath))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }

    buildTypes {
        release {
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }

        jniLibs {
            // Sherpa-ONNX 2.0.4's Android build uses ONNX Runtime 1.28.2.
            // Maven Central publishes the matching 1.28.0 Java AAR; both AARs
            // contain libonnxruntime.so, so package only one shared-library copy.
            pickFirsts += "**/libonnxruntime.so"
            // ggml discovers its backend plugins (libggml-cpu-android_*.so,
            // libggml-vulkan.so) by scanning nativeLibraryDir at runtime.
            // Extract native libraries so backends can load correctly.
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    // Native inference module
    implementation(project(":smollm"))

    // Local PDF text extraction and bundled on-device Latin-script OCR.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // Sherpa-ONNX is distributed as a pinned release AAR, not a Maven/JitPack coordinate.
    // The task below downloads it from the official release and verifies its SHA-256.
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Sherpa v2.0.4's Android build is pinned to ORT 1.28.2. The closest
    // published Microsoft Java binding is 1.28.0; keep the same minor ABI line.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")

    // Compose BOM
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.animation)
    implementation(libs.compose.foundation)

    // Activity & Navigation
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)

    // Lifecycle
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Hilt reads Kotlin @Metadata during KSP. Match the reader to the compiler metadata version.
    ksp("org.jetbrains.kotlin:kotlin-metadata-jvm:2.5.0")
    implementation(libs.hilt.lifecycle.viewmodel.compose)

    // Room
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.room.ktx)

    // Coroutines
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)

    // Security
    implementation(libs.security.crypto)
    implementation(libs.biometric)

    // Core
    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)

    // Serialization
    implementation(libs.serialization.json)

    // Markdown rendering
    implementation(libs.markdown.renderer.m3)
    implementation(libs.markdown.renderer.code)

    // Debug
    debugImplementation(libs.compose.ui.tooling)

    // JVM regression tests for local-data and security-sensitive utilities.
    testImplementation("junit:junit:4.13.2")
}
