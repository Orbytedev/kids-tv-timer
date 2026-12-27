import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    api(project(":core"))
    api(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.ktor.server.test.host)
}

// Server giả để mở trang điện thoại trên máy tính: ./gradlew :server:runDev [--args="setup clockBehind"]
tasks.register<JavaExec>("runDev") {
    group = "application"
    description = "Chạy trang điện thoại với dữ liệu giả ở http://localhost:8080"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.orbytedev.tvtimer.server.DevServerKt")
}
