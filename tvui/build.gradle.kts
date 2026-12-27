plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.orbytedev.tvtimer.tvui"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig { minSdk = 26 }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests {
            // Robolectric cần resource thật (phông, hình vẽ).
            isIncludeAndroidResources = true
            // Ảnh chụp luôn được ghi vào build/outputs/roborazzi để xem bằng mắt.
            all {
                it.systemProperty("roborazzi.test.record", "true")
                // Khai báo là đầu ra để lần chạy lấy từ cache cũng khôi phục ảnh.
                it.outputs.dir(layout.buildDirectory.dir("outputs/roborazzi"))
            }
        }
    }
}

dependencies {
    api(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.zxing.core)
    implementation(libs.activity.compose)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
