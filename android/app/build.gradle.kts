plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.roktobondhu.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.roktobondhu.android"
        minSdk = 23
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.2"

        // Backend is reachable at this Cloudflare Tunnel domain from
        // anywhere -- same URL for debug and release, no per-machine
        // network path (Tailscale IP, LAN IP, emulator alias) needed
        // anymore now that the tunnel is live.
        buildConfigField("String", "API_BASE_URL", "\"https://rokto.scholarpath.au\"")
    }

    buildTypes {
        debug {
            // Debug devices use the same public HTTPS API as release builds.
            buildConfigField("String", "API_BASE_URL", "\"https://rokto.scholarpath.au\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    // Kotlin 1.9.23 (top-level build.gradle.kts) needs the matching Compose
    // Compiler extension pinned explicitly -- this project predates the
    // Kotlin 2.0 Compose Compiler Gradle plugin, so it's set the old way.
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.11"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // Play App Bundles perform ABI delivery automatically. Enabling APK ABI
    // splits here creates multiple shrunk-resource inputs and prevents AAB
    // packaging when resource shrinking is enabled.
    bundle {
        abi {
            enableSplit = true
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Deliberately NOT using Retrofit/OkHttp/Moshi/Gson/Glide/Navigation/
    // Coroutines-android here -- see android/README.md for why. Every
    // dependency below is either unavoidable (Firebase/Play Services, for
    // phone-auth OTP + FCM + GPS) or near-zero-cost (AndroidX core UI).
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    implementation(platform("com.google.firebase:firebase-bom:32.8.0"))
    implementation("com.google.firebase:firebase-auth-ktx")
    implementation("com.google.firebase:firebase-messaging-ktx")

    implementation("com.google.android.gms:play-services-location:21.2.0")

    implementation("com.twilio:voice-android:6.10.3")

    // Free, no-API-key map for the location-picker on Register/Create
    // Request: renders OpenStreetMap tiles, MIT-licensed, no billing account
    // or usage cap (unlike Google Maps/Mapbox's paid-past-free-tier model).
    // Pure Kotlin/Java -- no native .so, so it doesn't affect the per-ABI
    // splits above.
    implementation("org.osmdroid:osmdroid-android:6.1.20")

    // Compose -- used only for the Home screen's premium glassmorphism
    // redesign (per explicit request); every other screen stays plain
    // XML/View to keep the rest of the app's size discipline intact.
    implementation(platform("androidx.compose:compose-bom:2024.02.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.8.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
