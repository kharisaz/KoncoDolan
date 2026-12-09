plugins {
    alias(libs.plugins.android.application)
    id("com.google.gms.google-services")
}

val debugAiUrl = (project.findProperty("KONCODALAN_AI_URL_DEBUG") as String?)
    ?: "http://10.0.2.2:8000/"
val releaseAiUrlProp = project.findProperty("KONCODALAN_AI_URL_RELEASE") as String?
val releaseAiUrl = releaseAiUrlProp ?: "https://api.koncodalan.app/"

// Provider peta & routing dapat diganti ke self-hosted / komersial lewat gradle.properties
val osrmBaseUrl = (project.findProperty("KONCODALAN_OSRM_URL") as String?)
    ?: "https://router.project-osrm.org/"
val nominatimBaseUrl = (project.findProperty("KONCODALAN_NOMINATIM_URL") as String?)
    ?: "https://nominatim.openstreetmap.org/"
val overpassBaseUrl = (project.findProperty("KONCODALAN_OVERPASS_URL") as String?)
    ?: "https://overpass-api.de/api/"
val photonBaseUrl = (project.findProperty("KONCODALAN_PHOTON_URL") as String?)
    ?: "https://photon.komoot.io/"
val osmTileUrl = (project.findProperty("KONCODALAN_OSM_TILE_URL") as String?)
    ?: ""

val releaseKeystoreFile = (project.findProperty("KONCODALAN_KEYSTORE_FILE") as String?)
    ?: System.getenv("KONCODALAN_KEYSTORE_FILE")
val releaseKeystorePassword = (project.findProperty("KONCODALAN_KEYSTORE_PASSWORD") as String?)
    ?: System.getenv("KONCODALAN_KEYSTORE_PASSWORD")
val releaseKeyAlias = (project.findProperty("KONCODALAN_KEY_ALIAS") as String?)
    ?: System.getenv("KONCODALAN_KEY_ALIAS")
val releaseKeyPassword = (project.findProperty("KONCODALAN_KEY_PASSWORD") as String?)
    ?: System.getenv("KONCODALAN_KEY_PASSWORD")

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

        buildConfigField("String", "OSRM_BASE_URL", "\"$osrmBaseUrl\"")
        buildConfigField("String", "NOMINATIM_BASE_URL", "\"$nominatimBaseUrl\"")
        buildConfigField("String", "OVERPASS_BASE_URL", "\"$overpassBaseUrl\"")
        buildConfigField("String", "PHOTON_BASE_URL", "\"$photonBaseUrl\"")
        buildConfigField("String", "OSM_TILE_URL", "\"$osmTileUrl\"")
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    signingConfigs {
        if (!releaseKeystoreFile.isNullOrBlank()
            && !releaseKeystorePassword.isNullOrBlank()
            && !releaseKeyAlias.isNullOrBlank()
            && !releaseKeyPassword.isNullOrBlank()
        ) {
            create("release") {
                storeFile = file(releaseKeystoreFile)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "AI_BASE_URL", "\"$debugAiUrl\"")
        }
        release {
            buildConfigField("String", "AI_BASE_URL", "\"$releaseAiUrl\"")
            optimization {
                enable = true
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let {
                signingConfig = it
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

gradle.taskGraph.whenReady {
    val buildingRelease = allTasks.any { it.name.contains("Release", ignoreCase = true) }
    if (buildingRelease && releaseAiUrlProp.isNullOrBlank()) {
        logger.warn(
            "[KoncoDalan] KONCODALAN_AI_URL_RELEASE tidak disetel; memakai placeholder '$releaseAiUrl'. " +
                "Atur di gradle.properties atau -PKONCODALAN_AI_URL_RELEASE=... sebelum rilis produksi."
        )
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
