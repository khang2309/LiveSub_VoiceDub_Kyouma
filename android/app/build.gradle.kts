plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.kyouma.livesubandroid"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kyouma.livesubandroid"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Target Snapdragon/modern Android phones; omit x86 and 32-bit native OCR payloads.
        ndk { abiFilters += "arm64-v8a" }
    }


    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // Android ONNX Runtime for the native VietOCR/VieNeu model pipeline.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
}


// Copy only the Vietnamese recognizer and its dictionary into APK assets.
// Other desktop OCR models are deliberately excluded to keep the Android APK smaller.
tasks.register<Copy>("bundleVietnameseOcrModels") {
    from(rootProject.file("../models/ocr")) {
        include("vietocr_viesvtr_v7.onnx", "vietocr_keys.txt")
    }
    into("$projectDir/src/main/assets/ocr")
}

tasks.named("preBuild").configure {
    dependsOn("bundleVietnameseOcrModels")
}
