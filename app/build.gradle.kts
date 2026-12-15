plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseStoreFilePath = providers.environmentVariable("CUBEREACTOR_RELEASE_STORE_FILE").orNull
val releaseStorePasswordValue = providers.environmentVariable("CUBEREACTOR_RELEASE_STORE_PASSWORD").orNull
val releaseKeyAliasValue = providers.environmentVariable("CUBEREACTOR_RELEASE_KEY_ALIAS").orNull
val releaseKeyPasswordValue = providers.environmentVariable("CUBEREACTOR_RELEASE_KEY_PASSWORD").orNull
val releaseSigningConfigured = listOf(
    releaseStoreFilePath, releaseStorePasswordValue, releaseKeyAliasValue, releaseKeyPasswordValue
).all { !it.isNullOrBlank() }

android {
    namespace = "com.gamespace.app" // Stable Kotlin/R/BuildConfig namespace; installed package IDs are set by applicationId.
    compileSdk = 35
    ndkVersion = "26.1.10909125"

    defaultConfig {
        applicationId = "com.cubecore.dr"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        externalNativeBuild { cmake { cppFlags += "-std=c++17" } }
    }

    val sampleAdmobAppId = "ca-app-pub-3940256099942544~3347511713"
    val sampleRewardedUnitId = "ca-app-pub-3940256099942544/5224354917"
    // Public defaults are Google test IDs. A release publisher supplies approved IDs at build time.
    val publicAdmobAppId = providers.gradleProperty("cubereactorAdmobAppId").orElse(sampleAdmobAppId).get()
    val publicRewardedUnitId = providers.gradleProperty("cubereactorRewardedAdUnitId").orElse(sampleRewardedUnitId).get()

    flavorDimensions += "edition"
    productFlavors {
        create("public") {
            dimension = "edition"
            buildConfigField("boolean", "IS_PUBLIC_EDITION", "true")
            buildConfigField("boolean", "IS_DEVELOPER_EDITION", "false")
            buildConfigField("String", "ADMOB_APP_ID", "\"" + publicAdmobAppId + "\"")
            buildConfigField("String", "ADMOB_REWARDED_AD_UNIT_ID", "\"" + publicRewardedUnitId + "\"")
            resValue("string", "app_name", "CubeReactor")
        }
        create("developer") {
            dimension = "edition"
            applicationIdSuffix = ".developer"
            versionNameSuffix = "-developer"
            buildConfigField("boolean", "IS_PUBLIC_EDITION", "false")
            buildConfigField("boolean", "IS_DEVELOPER_EDITION", "true")
            buildConfigField("String", "ADMOB_APP_ID", "\"\"")
            buildConfigField("String", "ADMOB_REWARDED_AD_UNIT_ID", "\"\"")
            resValue("string", "app_name", "CubeReactor Developer")
        }
    }

    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }

    signingConfigs {
        create("cubereactorRelease") {
            if (releaseSigningConfigured) {
                storeFile = file(requireNotNull(releaseStoreFilePath))
                storePassword = requireNotNull(releaseStorePasswordValue)
                keyAlias = requireNotNull(releaseKeyAliasValue)
                keyPassword = requireNotNull(releaseKeyPasswordValue)
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("cubereactorRelease")
            }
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
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-service:2.8.3")
    // GMA Next-Gen SDK; Public defaults use Google test IDs only.
    add("publicImplementation", "com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk:1.7.0")
    // Shizuku: run privileged shell commands without full root, via the
    // separate Shizuku app the user installs and starts themselves.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
