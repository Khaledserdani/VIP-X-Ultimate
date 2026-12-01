import java.io.File
import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release credentials are read only from local Gradle properties or environment variables.
// Never commit a keystore or its passwords to the repository.
val vipxReleaseStoreFile = providers.gradleProperty("VIPX_RELEASE_STORE_FILE").orNull
    ?: System.getenv("VIPX_RELEASE_STORE_FILE")
val vipxReleaseStorePassword = providers.gradleProperty("VIPX_RELEASE_STORE_PASSWORD").orNull
    ?: System.getenv("VIPX_RELEASE_STORE_PASSWORD")
val vipxReleaseKeyAlias = providers.gradleProperty("VIPX_RELEASE_KEY_ALIAS").orNull
    ?: System.getenv("VIPX_RELEASE_KEY_ALIAS")
val vipxReleaseKeyPassword = providers.gradleProperty("VIPX_RELEASE_KEY_PASSWORD").orNull
    ?: System.getenv("VIPX_RELEASE_KEY_PASSWORD")

android {
    namespace = "com.vipx.ultimate"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vipx.ultimate"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 13
        versionName = "2.6.0"
    }

    signingConfigs {
        create("release") {
            if (
                !vipxReleaseStoreFile.isNullOrBlank() &&
                !vipxReleaseStorePassword.isNullOrBlank() &&
                !vipxReleaseKeyAlias.isNullOrBlank() &&
                !vipxReleaseKeyPassword.isNullOrBlank()
            ) {
                storeFile = file(vipxReleaseStoreFile)
                storePassword = vipxReleaseStorePassword
                keyAlias = vipxReleaseKeyAlias
                keyPassword = vipxReleaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}


val poseModelFile = layout.projectDirectory.file("src/main/assets/pose_landmarker_full.task").asFile
val downloadPoseLandmarkerModel by tasks.registering {
    outputs.file(poseModelFile)
    doLast {
        val expectedSha256 = "4eaa5eb7a98365221087693fcc286334cf0858e2eb6e15b506aa4a7ecdcec4ad"
        val modelUrl = "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/latest/pose_landmarker_full.task"
        poseModelFile.parentFile.mkdirs()
        if (!poseModelFile.exists()) {
            val temporary = File(poseModelFile.parentFile, poseModelFile.name + ".download")
            URL(modelUrl).openStream().use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            temporary.copyTo(poseModelFile, overwrite = true)
            temporary.delete()
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(poseModelFile.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (digest != expectedSha256) {
            poseModelFile.delete()
            throw GradleException("MediaPipe pose model SHA-256 mismatch: $digest")
        }
    }
}
tasks.named("preBuild").configure { dependsOn(downloadPoseLandmarkerModel) }

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("com.google.guava:guava:33.3.1-android")

    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    val cameraXVersion = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraXVersion")
    implementation("androidx.camera:camera-camera2:$cameraXVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraXVersion")
    implementation("androidx.camera:camera-view:$cameraXVersion")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.35")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core:1.6.1")
}
