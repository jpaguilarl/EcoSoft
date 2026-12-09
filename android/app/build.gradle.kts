import java.util.Properties

plugins {
    id("com.android.application")
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Local overrides live in android/local.properties (never committed).
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}

// Optional local overrides. Read explicitly so each build type controls its API URL.
val secretProperties = Properties().apply {
    val file = rootProject.file("secrets.properties")
    if (file.exists()) file.inputStream().use(::load)
}

fun localOrEnv(name: String, default: String): String =
    secretProperties.getProperty(name)
        ?: localProperties.getProperty(name)
        ?: System.getenv(name)
        ?: default

val debugBaseUrl = providers.gradleProperty("ecosoftDebugApi")
    .getOrElse(localOrEnv("BASE_URL_DEBUG", "http://10.0.2.2:3000/v1"))
val releaseBaseUrl = localOrEnv("BASE_URL", "https://api.ecosoft.example/v1")
val defaultMapLat = localOrEnv("DEFAULT_MAP_LAT", "-12.0535")
val defaultMapLng = localOrEnv("DEFAULT_MAP_LNG", "-77.0872")
val defaultMapZoom = localOrEnv("DEFAULT_MAP_ZOOM", "13")
// Web OAuth client id used as the audience for Google ID tokens (D2).
val googleWebClientId = localOrEnv("GOOGLE_WEB_CLIENT_ID", "")
val releaseKeystore = localOrEnv("KEYSTORE_FILE", "")
val releaseStorePassword = localOrEnv("KEYSTORE_PASSWORD", "")
val releaseKeyAlias = localOrEnv("KEY_ALIAS", "")
val releaseKeyPassword = localOrEnv("KEY_PASSWORD", "")
val hasReleaseKeystore = releaseKeystore.isNotBlank() && rootProject.file(releaseKeystore).exists()

android {
    namespace = "com.ecosoft.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.ecosoft.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
        // Empty by default: Google Sign-In stays hidden until configured.
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
        buildConfigField("double", "DEFAULT_MAP_LAT", defaultMapLat)
        buildConfigField("double", "DEFAULT_MAP_LNG", defaultMapLng)
        buildConfigField("float", "DEFAULT_MAP_ZOOM", "${defaultMapZoom}f")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ""
            isDebuggable = true
            buildConfigField("String", "BASE_URL", "\"$debugBaseUrl\"")
        }
        release {
            isDebuggable = false
            buildConfigField("String", "BASE_URL", "\"$releaseBaseUrl\"")
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release") else null
            // AGP 9 new DSL: enables R8 shrinking/obfuscation for release.
            optimization {
                enable = true
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
            )
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

// Conditional google-services plugin: without android/app/google-services.json
// the app builds and runs with push disabled (no FirebaseApp default options).
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    // D8 push: BoM-pinned; the google-services plugin only applies when
    // android/app/google-services.json exists, so builds without Firebase
    // credentials stay green and push stays disabled.
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.androidx.exifinterface)
    implementation(libs.mlkit.image.labeling)
    implementation(libs.play.services.location)
    implementation(libs.osmdroid)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.compiler)
    ksp(libs.hilt.ext.compiler)

    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.compose.ui.test.junit4)
}
