plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}


val gpsLioSigningPath = System.getenv("GPS_LIO_KEYSTORE_PATH")
val gpsLioStorePassword = System.getenv("GPS_LIO_KEYSTORE_PASSWORD")
val gpsLioKeyAlias = System.getenv("GPS_LIO_KEY_ALIAS")
val gpsLioKeyPassword = System.getenv("GPS_LIO_KEY_PASSWORD")

val gpsLioSigningConfigured = !gpsLioSigningPath.isNullOrBlank()
if (gpsLioSigningConfigured) {
    require(
        !gpsLioStorePassword.isNullOrBlank() &&
            !gpsLioKeyAlias.isNullOrBlank() &&
            !gpsLioKeyPassword.isNullOrBlank()
    ) {
        "GPS-LIO release signing secrets are incomplete"
    }
}

android {
    namespace = "com.huyhoa.gpslio"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.huyhoa.gpslio"
        minSdk = 26
        targetSdk = 36
        versionCode = System.getenv("GPS_LIO_VERSION_CODE")?.toIntOrNull() ?: 2
        versionName = System.getenv("GPS_LIO_VERSION_NAME") ?: "0.2.0"
        val firebaseApiKey = System.getenv("FIREBASE_API_KEY") ?: ""
        val firebaseProjectId = System.getenv("FIREBASE_PROJECT_ID") ?: ""
        val firebaseSenderId = System.getenv("FIREBASE_SENDER_ID") ?: ""
        val firebaseAppId = System.getenv("FIREBASE_APP_ID") ?: ""
        buildConfigField("String", "FIREBASE_API_KEY", "\"$firebaseApiKey\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"$firebaseProjectId\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"$firebaseSenderId\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"$firebaseAppId\"")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        create("gpsLioRelease") {
            if (gpsLioSigningConfigured) {
                storeFile = file(gpsLioSigningPath!!)
                storePassword = gpsLioStorePassword
                keyAlias = gpsLioKeyAlias
                keyPassword = gpsLioKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isDebuggable = false
            optimization {
                enable = true
            }
            if (gpsLioSigningConfigured) {
                signingConfig = signingConfigs.getByName("gpsLioRelease")
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")

    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")

    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.maplibre.gl:android-sdk:13.5.4")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
