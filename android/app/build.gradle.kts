plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.hespek.present"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hespek.present"
        minSdk = 26
        targetSdk = 35
        // CI passes an ever-increasing build number so in-app updates can tell what's newer.
        val build = System.getenv("PRESENT_VERSION_CODE")?.toIntOrNull() ?: 2
        versionCode = build
        versionName = "1.2.$build"
    }

    // "full" includes the Accessibility-based instant pause.
    // "lite" leaves it out, so Play Protect's sideloading fraud check doesn't block the install.
    flavorDimensions += "mode"
    productFlavors {
        create("full") {
            dimension = "mode"
            buildConfigField("boolean", "INSTANT", "true")
        }
        create("lite") {
            dimension = "mode"
            buildConfigField("boolean", "INSTANT", "false")
        }
    }

    // A fixed key (from CI secrets) lets every new build install over the last one.
    // Without it, fall back to the debug key so local builds still work.
    val keystorePath = System.getenv("PRESENT_KEYSTORE")
    signingConfigs {
        create("present") {
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storeType = "PKCS12"
                storePassword = System.getenv("PRESENT_KEYSTORE_PASSWORD")
                keyAlias = "present"
                keyPassword = System.getenv("PRESENT_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 strips the unused icons from the icon library, keeping the APK small.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = if (keystorePath != null) signingConfigs.getByName("present")
            else signingConfigs.getByName("debug")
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
}
