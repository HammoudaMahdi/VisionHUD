/*
 * Copyright (c) 2026 Mahdi Hammouda. All rights reserved.
 * This VisionHUD source code is the property of Mahdi Hammouda.
 */
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val localConfig = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.hammouda.visionhud"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.hammouda.visionhud"
        minSdk = 26
        targetSdk = 37
        manifestPlaceholders["HERE_ACCESS_KEY_ID"] = localConfig.getProperty("HERE_ACCESS_KEY_ID", "")
        manifestPlaceholders["HERE_ACCESS_KEY_SECRET"] = localConfig.getProperty("HERE_ACCESS_KEY_SECRET", "")
        manifestPlaceholders["VISIONHUD_ONLINE_AI_DEBUG"] = localConfig.getProperty("VISIONHUD_ONLINE_AI_DEBUG", "false").equals("true", ignoreCase = true).toString()
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(files("libs/here-sdk-explore.aar"))
    implementation("com.google.mediapipe:tasks-genai:0.10.27")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}