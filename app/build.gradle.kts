import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val sherpaOnnxVersion = "2.0.4"
val sherpaOnnxAarName = "sherpa-onnx-static-link-onnxruntime-$sherpaOnnxVersion.aar"
val sherpaOnnxUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaOnnxVersion/$sherpaOnnxAarName"
val sherpaOnnxSha256 = "0A8A733AEEC4DA28F0A22375606EE1C7D8B9C7125BABD707A9A0D4E3A3975087"
val sherpaOnnxCacheDir = File(gradle.gradleUserHomeDir, "caches/alad-sherpa-onnx")
val sherpaOnnxAarFile = File(sherpaOnnxCacheDir, sherpaOnnxAarName)

fun computeSha256Hex(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            md.update(buf, 0, read)
        }
    }
    return md.digest().joinToString("") { b -> "%02X".format(b) }
}

if (!sherpaOnnxAarFile.exists() || !computeSha256Hex(sherpaOnnxAarFile).equals(sherpaOnnxSha256, ignoreCase = true)) {
    sherpaOnnxCacheDir.mkdirs()
    val tmpFile = File(sherpaOnnxCacheDir, "$sherpaOnnxAarName.tmp.${System.nanoTime()}")
    try {
        val conn = URL(sherpaOnnxUrl).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 30_000
        conn.readTimeout = 120_000
        conn.setRequestProperty("User-Agent", "ALAD-Mobile-Gradle")
        conn.inputStream.use { input ->
            tmpFile.outputStream().use { output -> input.copyTo(output) }
        }
        val actualSha = computeSha256Hex(tmpFile)
        if (!actualSha.equals(sherpaOnnxSha256, ignoreCase = true)) {
            throw GradleException("SHA-256 mismatch for $sherpaOnnxAarName: expected $sherpaOnnxSha256, got $actualSha")
        }
        if (sherpaOnnxAarFile.exists()) sherpaOnnxAarFile.delete()
        if (!tmpFile.renameTo(sherpaOnnxAarFile)) {
            tmpFile.copyTo(sherpaOnnxAarFile, overwrite = true)
            tmpFile.delete()
        }
    } finally {
        if (tmpFile.exists()) tmpFile.delete()
    }
}

android {
    namespace = "com.alad.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.alad.app"
        minSdk = 29
        targetSdk = 34
        versionCode = 5
        versionName = "1.3.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        create("release") {
            val releaseKeystore = rootProject.file("alad-release.jks")
            val legacyKeystore = rootProject.file("alad-key.jks")
            if (releaseKeystore.exists()) {
                storeFile = releaseKeystore
                storePassword = project.findProperty("ALAD_STORE_PASSWORD")?.toString()
                    ?: System.getenv("ALAD_STORE_PASSWORD") ?: ""
                keyAlias = project.findProperty("ALAD_KEY_ALIAS")?.toString()
                    ?: System.getenv("ALAD_KEY_ALIAS") ?: "alad"
                keyPassword = project.findProperty("ALAD_KEY_PASSWORD")?.toString()
                    ?: System.getenv("ALAD_KEY_PASSWORD") ?: ""
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            } else if (legacyKeystore.exists()) {
                storeFile = legacyKeystore
                storePassword = project.findProperty("ALAD_STORE_PASSWORD")?.toString()
                    ?: System.getenv("ALAD_STORE_PASSWORD") ?: ""
                keyAlias = project.findProperty("ALAD_KEY_ALIAS")?.toString()
                    ?: System.getenv("ALAD_KEY_ALIAS") ?: "key0"
                keyPassword = project.findProperty("ALAD_KEY_PASSWORD")?.toString()
                    ?: System.getenv("ALAD_KEY_PASSWORD") ?: ""
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val releaseKeystore = rootProject.file("alad-release.jks")
            val legacyKeystore = rootProject.file("alad-key.jks")
            if (releaseKeystore.exists() || legacyKeystore.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    bundle {
        language {
            enableSplit = false
        }
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-service:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    
    // Compose
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation(platform("androidx.compose:compose-bom:2024.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    
    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    
    // DataStore (Standard Preferences)
    implementation("androidx.datastore:datastore-preferences:1.0.0")

    // OkHttp for S2S WebSocket
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Sherpa-ONNX (static-link ONNX Runtime) for G2 16 kHz GTCRN speech enhancement
    implementation(files(sherpaOnnxAarFile))

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.02.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
