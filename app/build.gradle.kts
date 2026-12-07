plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    // JVM screenshot tests of the TV screens: ./gradlew recordPaparazziDebug
    alias(libs.plugins.paparazzi)
}

android {
    namespace = "io.github.gigglycast"
    compileSdk = 35
    // Pin the NDK so CI and local builds produce identical native binaries.
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "io.github.gigglycast"
        minSdk = 31          // Android TV 12
        targetSdk = 34       // Android TV 14 (Chromecast with Google TV 4K, late 2024+ builds)
        // Semantic version; versionCode = major * 10000 + minor * 100 + patch.
        versionName = "1.0.0"
        versionCode = 10000

        ndk {
            // Chromecast with Google TV (Sabrina / Boreal) ships a 32-bit userspace on its
            // Cortex-A55 SoC, so an arm64 lib would never be loaded: pure dead weight.
            abiFilters += "armeabi-v7a"
            // Apple-silicon / arm64 TV emulators are 64-bit only. For UI testing there:
            //   ./gradlew assembleDebug -Pemulator
            if (project.hasProperty("emulator")) abiFilters += "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_static",   // no libc++_shared.so in the APK
                    "-DANDROID_ARM_NEON=ON",
                    "-DGC_VERSION=$versionName",  // one version for the app and libgigglycast
                )
                cppFlags += listOf("-std=c++17", "-fvisibility=hidden")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Sideload-friendly default: sign with the debug key until you add your own keystore.
            signingConfig = signingConfigs.getByName("debug")
            ndk {
                // Native libs are stripped by AGP; don't package a separate symbols file.
                debugSymbolLevel = "NONE"
            }
        }
        debug {
            isJniDebuggable = true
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
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/*.version",
                "/META-INF/*.kotlin_module",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
            )
        }
        jniLibs {
            // Store .so uncompressed + page-aligned so the loader can mmap it directly:
            // saves RAM (no extraction copy) on a 2 GB device.
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
