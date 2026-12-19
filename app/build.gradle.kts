plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.droidlink.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.droidlink.app"
        minSdk = 29
        targetSdk = 37
        versionCode = 48
        versionName = "4.1-beta"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        externalNativeBuild { ndkBuild { arguments += "NDK_APPLICATION_MK:=src/main/jni/Application.mk" } }
    }

    signingConfigs {
        create("release") {
            val keystorePath = providers.environmentVariable("DROIDLINK_KEYSTORE_PATH").orNull
            val keystorePassword = providers.environmentVariable("DROIDLINK_KEYSTORE_PASSWORD").orNull
            if (!keystorePath.isNullOrBlank() && !keystorePassword.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = "droidlink"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".ghost"
            versionNameSuffix = "-ghost-dev"
        }
        release {
            // Stable 4.0+ has its own permanent identity beside legacy 3.7 and Ghost.
            applicationIdSuffix = ".stable"
            signingConfig = signingConfigs.getByName("release")
            optimization {
                enable = false
            }
        }
        create("ghost") {
            initWith(getByName("release"))
            applicationIdSuffix = ".ghost"
            // Keep the existing Ghost signing identity so installation is an
            // in-place update, preserving its saved profile beside stable 3.7.
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
    ndkVersion = "27.0.12077973"
    externalNativeBuild { ndkBuild { path = file("src/main/jni/Android.mk") } }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:34.3.0"))
    implementation("com.google.firebase:firebase-database")
    implementation("com.google.firebase:firebase-auth")
    implementation("io.github.webrtc-sdk:android:144.7559.12")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
