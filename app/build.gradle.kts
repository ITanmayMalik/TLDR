import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("androidx.room")
}

val googleServicesConfig = file("google-services.json")
val contextWebClientId = if (googleServicesConfig.isFile) {
    apply(plugin = "com.google.gms.google-services")
    val config = JsonSlurper().parse(googleServicesConfig) as Map<*, *>
    val info = config["project_info"] as Map<*, *>
    check(info["project_id"] == "context-haveitall" && info["project_number"].toString() == "1058417884841") {
        "google-services.json must belong to the context-haveitall Firebase project."
    }
    val client = (config["client"] as List<*>).filterIsInstance<Map<*, *>>().single {
        (((it["client_info"] as? Map<*, *>)?.get("android_client_info") as? Map<*, *>)?.get("package_name")) == "com.tldr.workspace"
    }
    (client["oauth_client"] as? List<*>)?.filterIsInstance<Map<*, *>>()
        ?.firstOrNull { it["client_type"] == 3 }?.get("client_id")?.toString().orEmpty()
} else ""

android {
    namespace = "com.tldr.workspace"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.tldr.workspace"
        minSdk = 28
        targetSdk = 37
        versionCode = 30
        versionName = "0.3.18"
        resValue("string", "context_version", requireNotNull(versionName))
        resValue("string", "context_google_web_client_id", contextWebClientId)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        resValues = true
    }

    lint { warningsAsErrors = true }
}

room { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment:1.9.1")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.core:core:1.19.1")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-adaptive-navigation-suite")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.navigation3:navigation3-runtime:1.2.2")
    implementation("androidx.navigation3:navigation3-ui:1.2.2")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.sqlite:sqlite-bundled:2.7.1")
    implementation("com.google.dagger:hilt-android:2.60.1")
    ksp("androidx.room:room-compiler:2.8.5")
    ksp("com.google.dagger:hilt-compiler:2.60.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
