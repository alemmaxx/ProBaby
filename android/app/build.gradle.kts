import java.security.KeyStore

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/* Signing: the release key from GitHub Secrets if present, otherwise the shared TEST key in this repo */
val ksFile = System.getenv("PB_KEYSTORE")?.let { file(it) } ?: file("../probaby-test.keystore")
fun env(k: String, d: String) = System.getenv(k)?.takeIf { it.isNotEmpty() } ?: d

android {
    namespace = "com.probaby.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.probaby.app"
        // the test version of the data mode installs next to the WiFi version
        val trial = System.getenv("PB_TRIAL") == "1"
        if (trial) applicationIdSuffix = ".data"
        manifestPlaceholders["label"] = if (trial) "ProBaby Data" else "ProBaby"
        minSdk = 26
        targetSdk = 34
        versionCode = env("PB_VERSION_CODE", "1").toInt()
        versionName = "0.1." + env("PB_VERSION_CODE", "1")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        create("pb") {
            storeFile = ksFile
            val pass = env("PB_KS_PASS", "probaby-test")
            storePassword = pass; keyPassword = pass
            keyAlias = KeyStore.getInstance(ksFile, pass.toCharArray()).let { k -> k.aliases().toList().first { k.isKeyEntry(it) } }
        }
    }
    buildTypes {
        // old spare phones are the main use, so 32-bit phones are included too
        release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("pb"); ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } }
        debug { ndk { abiFilters += listOf("x86_64") } }   // only for the automatic test
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false; abortOnError = false }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("io.getstream:stream-webrtc-android:1.1.1")
    implementation("com.google.firebase:firebase-firestore:25.1.1")   // meeting place for the data mode
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
