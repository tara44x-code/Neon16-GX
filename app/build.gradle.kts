plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.neon16.gx"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.neon16.gx"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.0"
        ndk {
            // Must match the ABIs the CI downloads cores for (see .github/workflows/android.yml)
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }
    buildFeatures { compose = true }
    packaging {
        // libretro cores are dlopen()'d by file name, so they must be extracted to nativeLibraryDir.
        jniLibs { useLegacyPackaging = true }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.foundation:foundation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.github.Swordfish90:LibretroDroid:0.14.0")
}
