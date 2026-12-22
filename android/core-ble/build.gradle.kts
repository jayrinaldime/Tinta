plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.tinta.core.ble"
    compileSdk = 37

    defaultConfig {
        minSdk = 37
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core-model"))
    api(project(":core-eink"))
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}
