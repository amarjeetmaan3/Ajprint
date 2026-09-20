plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val autoVersionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
val autoVersionName = "1.0.$autoVersionCode"

android {
    namespace = "com.ajprint.app"
    compileSdk = 34

    signingConfigs {
        create("releaseConfig") {
            storeFile = file("../keystore/ajprint.jks")
            storePassword = "ajprint_password"
            keyAlias = "ajprint_alias"
            keyPassword = "ajprint_password"
        }
    }

    defaultConfig {
        applicationId = "com.ajprint.app"
        minSdk = 24
        targetSdk = 34
        versionCode = autoVersionCode
        versionName = autoVersionName
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("releaseConfig")
        }
        debug {
            signingConfig = signingConfigs.getByName("releaseConfig")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
}
