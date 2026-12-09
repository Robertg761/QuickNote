plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.quicknote.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.quicknote.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.2"
        // Public repo whose GitHub Releases the in-app updater checks (see update/AppUpdater.kt).
        buildConfigField("String", "UPDATE_REPO", "\"Robertg761/QuickNote-releases\"")
    }

    // The release key is not in the repo. CI builds an unsigned APK, which is signed afterwards
    // with the project's key; a local build signs directly when app/quicknote-release.jks exists.
    val releaseKey = file("quicknote-release.jks")
    signingConfigs {
        create("release") {
            storeFile = releaseKey
            storePassword = "quicknote"
            keyAlias = "quicknote"
            keyPassword = "quicknote"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseKey.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    lint { checkReleaseBuilds = false }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/LICENSE*",
                "META-INF/NOTICE*", "META-INF/INDEX.LIST", "META-INF/*.kotlin_module",
                "META-INF/versions/9/previous-compilation-data.bin"
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.anthropic:anthropic-java:3.16.0")
}
