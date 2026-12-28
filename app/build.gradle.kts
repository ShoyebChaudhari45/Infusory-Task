plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.infusory.modelviewer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.infusory.modelviewer"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    // .glb files must stay uncompressed in the APK so Filament can mmap them directly
    // instead of the runtime having to inflate a zip entry into a temp buffer first.
    androidResources {
        noCompress += "glb"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")

    // SceneView wraps Google Filament with an Android-friendly Node/ModelNode API.
    // It gives us a single shared Filament engine/renderer for all loaded models,
    // which is the key perf decision: one GL context instead of N (see README).
    // Pinned to the last classic View-based release (SurfaceView + XML, addChildNode API).
    // Newer sceneview-android releases moved to a Compose-only API; see README for notes.
    implementation("io.github.sceneview:sceneview:1.2.6")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
