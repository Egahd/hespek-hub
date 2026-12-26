plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hespek.wifiradar"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hespek.wifiradar"
        minSdk = 26
        targetSdk = 35
        // CI passes an ever-increasing build number so the in-app updater knows what's newer.
        val build = System.getenv("RADAR_VERSION_CODE")?.toIntOrNull()
        versionCode = build ?: 3
        versionName = if (build != null) "1.4.$build" else "1.2-local"
    }

    buildFeatures { buildConfig = true }

    // CI signs with the same permanent key as Present (repo secrets), so every new
    // build installs over the last one. Local builds fall back to the debug key.
    val keystorePath = System.getenv("SIGNING_KEYSTORE")
    signingConfigs {
        create("hespek") {
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storeType = "PKCS12"
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = System.getenv("SIGNING_ALIAS") ?: "present"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = if (keystorePath != null) signingConfigs.getByName("hespek")
            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// If Robolectric's Android runtime jar has been pre-downloaded into
// build/robolectric-deps (useful behind proxies), run it offline.
tasks.withType<Test>().configureEach {
    maxParallelForks = 2          // one JVM per test class
    val deps = layout.buildDirectory.dir("robolectric-deps").get().asFile
    if (deps.listFiles()?.any { it.name.endsWith(".jar") } == true) {
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", deps.path)
    }
    systemProperty("screenshotDir", layout.buildDirectory.get().asFile.path)
}
