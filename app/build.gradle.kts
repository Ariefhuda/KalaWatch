import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Kunci rilis disimpan di luar repo. Tanpa file ini, APK rilis tetap jadi tapi tidak ditandatangani.
val kunciRilis = File(System.getProperty("user.home"), ".android/kala-rilis.properties").takeIf { it.isFile }
    ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

android {
    namespace = "com.kalawatch"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.kalawatch"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.9.0-beta"
    }

    signingConfigs {
        if (kunciRilis != null) create("rilis") {
            storeFile = File(kunciRilis.getProperty("file"))
            storePassword = kunciRilis.getProperty("sandi")
            keyAlias = kunciRilis.getProperty("alias")
            keyPassword = kunciRilis.getProperty("sandi")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("rilis")
            optimization {
                enable = false
            }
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.okhttp)
    implementation(libs.maplibre)
    // Dibawa Play Services dalam versi lama yang merusak permintaan izin.
    implementation("androidx.fragment:fragment:1.8.5")
    implementation(libs.play.services.location)

    implementation(libs.bouncycastle)

    testImplementation(libs.junit)
}
