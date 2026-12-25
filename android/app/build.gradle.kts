plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.himproduction.vanibook"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.himproduction.vanibook"
        minSdk = 24
        targetSdk = 34
        versionCode = (project.findProperty("versionCode")?.toString()?.toIntOrNull()) ?: 100
        versionName = (project.findProperty("versionName")?.toString()) ?: "1.0.0"
        multiDexEnabled = true
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("ANDROID_KEYSTORE_PATH") ?: "release-keystore.jks"
            val ksFile = file(ksPath)
            if (ksFile.exists()) {
                storeFile = ksFile
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: "himproduction"
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "himvanibook"
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: "himproduction"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val relConfig = signingConfigs.findByName("release")
            signingConfig = if (relConfig?.storeFile?.exists() == true) {
                relConfig
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/ASL2.0",
                "META-INF/*.kotlin_module"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.media:media:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // On-device PDF text extraction (streaming page-by-page, unlimited pages)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // Legacy Word (.doc) on-device extraction (Android API 24+ compatible)
    implementation("org.apache.poi:poi-scratchpad:3.17")

    // Free, unlimited on-device offline Hindi <-> English translation
    implementation("com.google.mlkit:translate:17.0.3")
}
