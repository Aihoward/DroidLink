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
        // Permanent identity of the published 4.0 Stable app. All future
        // releases update this package with the same production signing key.
        applicationId = "com.droidlink.app.stable"
        minSdk = 29
        targetSdk = 37
        versionCode = 48
        versionName = "4.1"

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
        // No production Friends traffic until the staged rules have been reviewed.
        debug {
            buildConfigField("boolean", "FRIENDS_LOCAL", "true")
            buildConfigField("boolean", "FRIENDS_ENABLED", "true")
            buildConfigField("boolean", "SPARK_PILOT", "false")
        }

        release {
            buildConfigField("boolean", "FRIENDS_LOCAL", "false")
            buildConfigField("boolean", "FRIENDS_ENABLED", "false")
            buildConfigField("boolean", "SPARK_PILOT", "false")
            signingConfig = signingConfigs.getByName("release")
            optimization {
                enable = false
            }
        }

        // Private device test only. A distinct package keeps Stable and its saved data intact.
        create("sparkPilot") {
            applicationIdSuffix = ".friends"
            versionNameSuffix = "-friends"
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            buildConfigField("boolean", "FRIENDS_LOCAL", "false")
            buildConfigField("boolean", "FRIENDS_ENABLED", "true")
            buildConfigField("boolean", "SPARK_PILOT", "true")
            optimization { enable = false }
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
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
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

// Never assemble a device-test APK using inherited production Firebase resources.
val pilotConfig = layout.projectDirectory.file("src/sparkPilot/res/values/firebase_config.xml")
val verifyPilotConfig by tasks.registering {
    val config = pilotConfig.asFile
    inputs.file(config)
    doLast {
        val xml = config.readText()
        check(xml.contains(">droidlink-friends-test</string>") &&
            xml.contains(">https://droidlink-friends-test-default-rtdb.firebaseio.com</string>") &&
            !xml.contains("droidlink-4142e")) { "Invalid Friends test project" }
    }
}
tasks.matching { it.name == "preSparkPilotBuild" }.configureEach { dependsOn(verifyPilotConfig) }
