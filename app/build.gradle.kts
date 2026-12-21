plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// GitHub Actions her derlemede sürüm numarasını artırır (çalıştırma numarası). Yerelde 1.
val buildNumber = (System.getenv("AKIN_BUILD") ?: "1").toInt()
val updateRepo = (project.findProperty("akin.updateRepo") as String?) ?: "yusufcache-ops/ak-n"

android {
    namespace = "com.lexi.akin"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lexi.akin"
        minSdk = 30
        targetSdk = 35
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    // Güncellemenin üzerine kurulabilmesi için her sürüm aynı anahtarla imzalanmalı.
    // Anahtar GitHub'da secret'tan gelir; yoksa (yerel derleme) debug anahtarı kullanılır.
    val keystorePath = System.getenv("AKIN_KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("akin") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("AKIN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("AKIN_KEY_ALIAS")
                keyPassword = System.getenv("AKIN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("akin") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

// Oyun motoru ve kütüphane yok: saf Kotlin + Android Canvas
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // birim testlerinde gerçek JSON ayrıştırma
}
