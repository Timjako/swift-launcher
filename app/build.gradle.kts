plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "lu.swift.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "lu.swift.launcher"
        minSdk = 26
        targetSdk = 34
        versionCode = runNumber
        versionName = "0.1.$runNumber"
        // La 3D (Filament) apporte des bibliothèques natives : on ne garde que les puces utiles.
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            val pwd = System.getenv("KEYSTORE_PASSWORD") ?: ""
            if (pwd.isNotEmpty()) {
                storeFile = rootProject.file("keystore/release.p12")
                storeType = "pkcs12"
                storePassword = pwd
                keyAlias = "swift"
                keyPassword = pwd
                // Signature v1 + v2 : accepté par tous les installeurs, même les plus vieux.
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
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
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    // Voiture en 3D
    implementation("com.google.android.filament:filament-android:1.71.4")
    implementation("com.google.android.filament:gltfio-android:1.71.4")
    implementation("com.google.android.filament:filament-utils-android:1.71.4")

    testImplementation("junit:junit:4.13.2")
}
