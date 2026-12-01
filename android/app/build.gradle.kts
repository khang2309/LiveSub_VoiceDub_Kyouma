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
    androidResources {
        // Keep large ONNX/external-data files directly readable from APK assets.
        noCompress += listOf("onnx", "data", "bin", "json", "txt")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.1")
    implementation("com.github.junrar:junrar:8.1.2")
    testImplementation("junit:junit:4.13.2")
}

// Copy the Vietnamese OCR model and lexicon into the APK.
tasks.register<Copy>("bundleVietnameseOcrModels") {
    from(rootProject.file("../models/ocr")) {
        include("ch_PP-OCRv4_det_infer.onnx", "vietocr_viesvtr_v7.onnx", "vietocr_keys.txt")
    }
    into("$projectDir/src/main/assets/ocr")
    doFirst {
        val required = listOf(
            "ch_PP-OCRv4_det_infer.onnx",
            "vietocr_viesvtr_v7.onnx",
            "vietocr_keys.txt"
        )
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

// The CI workflow unpacks the four pinned GitHub Release archives into this asset tree.
tasks.register("verifyBundledOfflineModels") {
    dependsOn("bundleVietnameseOcrModels", "bundleVietnameseLexicon")
    doLast {
        val assetRoot = file("$projectDir/src/main/assets/models")
        val required = listOf(
            "vieneu/config.json",
            "vieneu/tokenizer.json",
            "vieneu/sea_g2p.bin",
            "vieneu/vieneu_prefill.onnx",
            "vieneu/vieneu_decode_step.onnx",
            "vieneu/vieneu_acoustic_cached.onnx",
            "vieneu/vieneu_backbone_shared.data",
            "vieneu_heads/text_emb.bin",
            "vieneu_heads/audio_emb.bin",
            "vieneu_heads/xvec_w.bin",
            "vieneu_heads/xvec_b.bin",
            "vieneu_heads/xvec_ln_w.bin",
            "vieneu_heads/xvec_ln_b.bin",
            "vieneu_heads/xvec_ln_eps.bin",
            "moss_codec/moss_audio_tokenizer_decode_full.onnx",
            "moss_codec/moss_audio_tokenizer_decode_step.onnx",
            "moss_codec/moss_audio_tokenizer_decode_shared.data"
        )
        val missing = required.filter { !file("$assetRoot/$it").isFile || file("$assetRoot/$it").length() == 0L }
        check(missing.isEmpty()) {
            "Offline VieNeu/MOSS assets are incomplete: ${missing.joinToString()}"
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn("verifyBundledOfflineModels")
}
