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
        ndk { abiFilters += "arm64-v8a" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.1")
    implementation("com.github.junrar:junrar:8.1.2")
}

// Bundle only the Vietnamese OCR runtime and lexicon required by the Android build.
tasks.register<Copy>("bundleVietnameseOcrModels") {
    from(rootProject.file("../models/ocr")) {
        include("vietocr_viesvtr_v7.onnx", "vietocr_keys.txt")
    }
    into("$projectDir/src/main/assets/ocr")
    doFirst {
        val required = listOf("vietocr_viesvtr_v7.onnx", "vietocr_keys.txt")
        val missing = required.filter { !rootProject.file("../models/ocr/$it").isFile }
        check(missing.isEmpty()) { "Missing bundled OCR assets: ${missing.joinToString()}" }
    }
}

tasks.register<Copy>("bundleVietnameseLexicon") {
    from(rootProject.file("../data/vietnamese_lexicon.json"))
    into("$projectDir/src/main/assets/data")
    doFirst {
        check(rootProject.file("../data/vietnamese_lexicon.json").isFile) {
            "Missing Rust Vietnamese lexicon: data/vietnamese_lexicon.json"
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn("bundleVietnameseOcrModels", "bundleVietnameseLexicon")
}
