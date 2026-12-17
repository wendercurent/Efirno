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
        versionCode = 6
        versionName = "2.0.2-beta.1"
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    val media3 = "1.8.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.caverock:androidsvg-aar:1.4@aar")
    testImplementation("junit:junit:4.13.2")
}
