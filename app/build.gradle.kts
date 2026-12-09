plugins {
    alias(libs.plugins.android.application)
    id("com.google.gms.google-services")
}

val debugAiUrl = (project.findProperty("KONCODALAN_AI_URL_DEBUG") as String?)
    ?: "http://10.0.2.2:8000/"
val releaseAiUrl = (project.findProperty("KONCODALAN_AI_URL_RELEASE") as String?)
    ?: "https://api.koncodalan.app/"

android {
    namespace = "com.koncodalan"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.koncodalan"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "2.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    buildTypes {
        debug {
            buildConfigField("String", "AI_BASE_URL", "\"$debugAiUrl\"")
        }
        release {
            buildConfigField("String", "AI_BASE_URL", "\"$releaseAiUrl\"")
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)

    // Peta OpenStreetMap (OSMDroid)
    implementation(libs.osmdroid.android)

    // Lokasi GPS (FusedLocationProviderClient)
    implementation(libs.play.services.location)

    // Firebase (Auth Google + Realtime Database)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.database)
    implementation(libs.play.services.auth)

    // Networking (OSRM, Nominatim, Mini-Backend AI)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)

    // Local Database (Room SQLite - versi Java pakai annotationProcessor)
    implementation(libs.room.runtime)
    annotationProcessor(libs.room.compiler)
}
