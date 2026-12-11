plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val build = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "it.antonio.cruscotto"
    compileSdk = 35

    defaultConfig {
        applicationId = "it.antonio.cruscotto"
        minSdk = 30
        targetSdk = 35
        versionCode = build
        versionName = "0.1.$build"
    }

    signingConfigs {
        create("personal") {
            storeFile = file("cruscotto.keystore")
            storePassword = "cruscotto"
            keyAlias = "cruscotto"
            keyPassword = "cruscotto"
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("personal") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // only for Material 3 colour science (HCT, tonal palettes, Material You schemes, palette from an image)
    implementation("com.google.android.material:material:1.12.0")
}
