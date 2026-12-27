// App thử nghiệm cho issue #2. Chỉ để thử trên TV Sony, xoá sau khi có kết quả.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.orbytedev.tvtimer.probe"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "com.orbytedev.tvtimer.probe"
        minSdk = 26
        targetSdk = 34
        versionCode = (findProperty("probeVersion") as String? ?: "1").toInt()
        versionName = "probe-$versionCode"
    }
    providers.environmentVariable("DEBUG_KEYSTORE_FILE").orNull?.takeIf { it.isNotEmpty() }?.let {
        signingConfigs.getByName("debug") {
            storeFile = file(it)
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
