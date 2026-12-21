plugins {
    id("com.android.application")
}

android {
    namespace = "tv.volna.live"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        applicationId = "tv.volna.live"
        minSdk = 23
        targetSdk = 35
        versionCode = 17
        versionName = "2.5.1"
        providers.gradleProperty("efirnoAbi").orNull?.let { ndk.abiFilters += it }
    }
    // Keep an optional, device-local programme cache out of distributable builds.
    androidResources {
        if (System.getenv("EFIRNO_LOCAL_GUIDE") != "1") ignoreAssetsPattern = "local-guide.bin"
    }
    buildFeatures { buildConfig = true }
    // Keep packaged native decoders compressed, including in the universal APK.
    packaging.jniLibs.useLegacyPackaging = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "speech.pro")
        }
    }
}

dependencies {
    val media3 = "1.8.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.caverock:androidsvg-aar:1.4@aar")
    testImplementation("junit:junit:4.13.2")
}
