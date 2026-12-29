plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.orbytedev.tvtimer"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "com.orbytedev.tvtimer"
        minSdk = 26
        targetSdk = 34
        // CI đặt VERSION_CODE tăng dần, để TV biết bản nào mới hơn. Build trên máy thì là 1.
        val ciVersion = providers.environmentVariable("VERSION_CODE").orNull?.toIntOrNull()
        versionCode = ciVersion ?: 1
        versionName = "0.1.${ciVersion ?: 0}"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // CI ký bằng một khóa cố định (xem README) để APK mới cài đè được lên bản cũ.
    // Máy không đặt biến này thì dùng debug key mặc định.
    providers.environmentVariable("DEBUG_KEYSTORE_FILE").orNull?.takeIf { it.isNotEmpty() }?.let {
        signingConfigs.getByName("debug") {
            storeFile = file(it)
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests { isIncludeAndroidResources = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":server"))
    implementation(project(":tvui"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
