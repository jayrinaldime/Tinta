import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val injectedVersionCode =
    (
        providers.environmentVariable("APP_VERSION_CODE").orNull
            ?: providers.gradleProperty("APP_VERSION_CODE").orNull
    )?.toIntOrNull() ?: 1

val injectedVersionName =
    providers.environmentVariable("APP_VERSION_NAME").orNull
        ?: providers.gradleProperty("APP_VERSION_NAME").orNull
        ?: "1.0.0"

val keystoreFilePath = providers.environmentVariable("ANDROID_KEYSTORE_FILE").orNull
val keystorePasswordValue = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
val keyAliasValue = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
val keyPasswordValue = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
val keystoreFile = keystoreFilePath?.takeIf { it.isNotBlank() }?.let(::File)
val hasReleaseSigning =
    keystoreFile != null &&
        keystoreFile.exists() &&
        !keystorePasswordValue.isNullOrBlank() &&
        !keyAliasValue.isNullOrBlank() &&
        !keyPasswordValue.isNullOrBlank()

android {
    namespace = "tinta.jayrinaldi.me"
    compileSdk = 37

    defaultConfig {
        applicationId = "tinta.jayrinaldi.me"
        minSdk = 37
        targetSdk = 37
        versionCode = injectedVersionCode
        versionName = injectedVersionName

        ndk {
            abiFilters += "arm64-v8a"
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystorePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":core-model"))
    implementation(project(":core-eink"))
    implementation(project(":core-ble"))
    implementation(project(":core-storage"))
    implementation(project(":feature-studio"))
    implementation(project(":feature-slideshow"))
    implementation(project(":feature-displays"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.androidx.ui.tooling)
}
