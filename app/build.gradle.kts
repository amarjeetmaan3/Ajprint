plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ciVersionCode = providers.gradleProperty("VERSION_CODE").orElse("1").get().toInt()
val releaseStorePassword = providers.gradleProperty("AJPRINT_STORE_PASSWORD")
    .orElse(providers.environmentVariable("AJPRINT_STORE_PASSWORD")).orNull
val releaseKeyPassword = providers.gradleProperty("AJPRINT_KEY_PASSWORD")
    .orElse(providers.environmentVariable("AJPRINT_KEY_PASSWORD")).orNull
val releaseStoreFile = providers.gradleProperty("AJPRINT_KEYSTORE_PATH")
    .orElse(providers.environmentVariable("AJPRINT_KEYSTORE_PATH")).orElse("app/ajprint.jks").get()
val hasPersistentSigning = !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() && rootProject.file(releaseStoreFile).isFile

android {
    namespace = "com.ajprint.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ajprint.app"
        minSdk = 24
        targetSdk = 34
        versionCode = ciVersionCode
        versionName = "1.0.$ciVersionCode"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file(releaseStoreFile)
            if (!releaseStorePassword.isNullOrBlank()) storePassword = releaseStorePassword
            keyAlias = providers.gradleProperty("AJPRINT_KEY_ALIAS")
                .orElse(providers.environmentVariable("AJPRINT_KEY_ALIAS")).orElse("ajprint").get()
            if (!releaseKeyPassword.isNullOrBlank()) keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        debug {
            // Main-branch release builds use the persistent key. Pull requests and
            // local builds without signing secrets retain Android's normal debug key.
            if (hasPersistentSigning) signingConfig = signingConfigs.getByName("release")
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        dataBinding = true
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // HP open-source PCLm/PWG-Raster encoder (MIT licensed).
    implementation("com.hp.jipp:jipp-pdl:0.7.18")
}