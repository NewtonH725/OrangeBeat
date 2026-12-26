plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.crossreel"
    compileSdk = 37

    // Protocollo di versionamento ufficiale Orange-Beat (vX.Y.Z):
    // - X (versionMajor): Incrementa (+1, azzerando Y e Z) SOLO per introduzione di nuove funzionalità.
    // - Y (versionMinor): Incrementa (+1, azzerando Z) per upgrade sostanziosi e miglioramenti importanti.
    // - Z (versionPatch): Incrementa (+1) solo per bug fix, correzioni e upgrade minori.
    val versionMajor = 4 // Incrementa SOLO per introduzione di nuove funzionalità (v4.0.0 Studio Deck Analogico + Anteprima Live & Cache Analisi AI)
    val versionMinor = 5 // Incrementa per upgrade sostanziosi e più importanti (v4.5.0 Security Hardening: OTA SHA-256 + firma APK, Release R8, FFmpeg whitelist & CI pinning)
    val versionPatch = 0 // Incrementa per bug fix e upgrade minori

    defaultConfig {
        applicationId = "com.example.crossreel"
        minSdk = 35
        targetSdk = 37
        versionCode = versionMajor * 10000 + versionMinor * 100 + versionPatch // 40302 per v4.3.2
        versionName = "v$versionMajor.$versionMinor.$versionPatch" // "v4.3.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    base {
        archivesName.set("OrangeBeat-v$versionMajor.$versionMinor.$versionPatch-android")
    }

    signingConfigs {
        getByName("debug") {
            val customKeystore = System.getenv("ANDROID_DEBUG_KEYSTORE_PATH")
            if (!customKeystore.isNullOrBlank() && file(customKeystore).exists()) {
                storeFile = file(customKeystore)
            }
        }
        create("release") {
            val releaseKeystore = System.getenv("ANDROID_RELEASE_KEYSTORE_PATH")
            val debugKeystore = System.getenv("ANDROID_DEBUG_KEYSTORE_PATH")
            if (!releaseKeystore.isNullOrBlank() && file(releaseKeystore).exists()) {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("ANDROID_RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_RELEASE_KEY_PASSWORD")
            } else if (!debugKeystore.isNullOrBlank() && file(debugKeystore).exists()) {
                storeFile = file(debugKeystore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: "android"
            } else {
                val defaultDebug = getByName("debug")
                storeFile = defaultDebug.storeFile
                storePassword = defaultDebug.storePassword
                keyAlias = defaultDebug.keyAlias
                keyPassword = defaultDebug.keyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    
    // Media3 Transformer + ExoPlayer per il montaggio e anteprima live
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.exoplayer)

    // ML Kit Pose Detection (modello rapido single image)
    implementation(libs.mlkit.pose.detection)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}