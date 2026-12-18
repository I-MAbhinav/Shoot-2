plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Person detection model: pehli build par apne aap download hota hai
val model = file("src/main/assets/efficientdet_lite0.tflite")
if (!model.exists()) {
    model.parentFile.mkdirs()
    uri("https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/float32/latest/efficientdet_lite0.tflite")
        .toURL().openStream().use { i -> model.outputStream().use { o -> i.copyTo(o) } }
}

val poseModel = file("src/main/assets/pose_landmarker_lite.task")
if (!poseModel.exists()) {
    uri("https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/latest/pose_landmarker_lite.task")
        .toURL().openStream().use { i -> poseModel.outputStream().use { o -> i.copyTo(o) } }
}

android {
    namespace = "com.arshooter.game"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.arshooter.game"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.4"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { noCompress += listOf("tflite", "task") }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    listOf("core", "camera2", "lifecycle", "view").forEach {
        implementation("androidx.camera:camera-$it:1.4.1")
    }
    implementation("com.google.mediapipe:tasks-vision:0.10.20")
}
