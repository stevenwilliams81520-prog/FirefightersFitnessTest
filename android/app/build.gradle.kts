plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// AdMob IDs. These are Google's test IDs until the real Android ones are added.
val admobAppId = "ca-app-pub-3940256099942544~3347511713"
val admobBannerId = "ca-app-pub-3940256099942544/9214589741"

android {
    namespace = "com.stevenwilliams.firefightersfitnesstest"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.stevenwilliams.firefightersfitnesstest"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("BUILD_NUMBER") ?: "1").toInt()
        versionName = "1.1"
        manifestPlaceholders["admobAppId"] = admobAppId
        buildConfigField("String", "ADMOB_BANNER_ID", "\"$admobBannerId\"")
    }

    signingConfigs {
        create("release") {
            val path = System.getenv("CM_KEYSTORE_PATH")
            if (path != null) {
                storeFile = file(path)
                storePassword = System.getenv("CM_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CM_KEY_ALIAS")
                keyPassword = System.getenv("CM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (System.getenv("CM_KEYSTORE_PATH") != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures { buildConfig = true }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.google.android.gms:play-services-ads:23.6.0")
    implementation("com.google.android.ump:user-messaging-platform:3.1.0")
    implementation("com.android.billingclient:billing:7.1.1")
}
