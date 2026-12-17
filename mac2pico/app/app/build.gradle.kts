plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.pico.quilt.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pico.quilt.app"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
        // Diagnostic JNI spike (HMD_EYE_DESIGN §4 route A): eye_probe.c links
        // liblog+libdl only (no STL). Pinned to the locally installed NDK.
        externalNativeBuild {
            cmake {
                cppFlags("")
                arguments("-DANDROID_STL=none")
            }
        }
        ndkVersion = "27.0.12077973"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        // WHY: StereoProbe.invalidateCache() logs via android.util.Log; JVM
        // unit tests throw "not mocked" on framework methods unless default
        // values are returned. Test-only setting — no APK behavior impact.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    testImplementation(libs.junit)
    // JSON parsing for golden-vectors replay (mac2pico/vectors/vectors.json)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

// Golden-vectors replay tests (M1.0): vectors.json is exported from the M0 JS
// core — see mac2pico/vectors/export-vectors.mjs.
tasks.withType<Test>().configureEach {
    systemProperty("vectors.path", rootProject.file("../vectors/vectors.json").absolutePath)
    // Variant-registry truth source (M1.3): mac2pico/quilt-variants.json —
    // the app asset copy must stay byte-identical (VariantRegistryTest).
    systemProperty("variants.path", rootProject.file("../quilt-variants.json").absolutePath)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
