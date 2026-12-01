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
        versionCode = 2
        versionName = "1.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with the debug key so it can be sideloaded straight away.
            signingConfig = signingConfigs.getByName("debug")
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
    val deps = layout.buildDirectory.dir("robolectric-deps").get().asFile
    if (deps.listFiles()?.any { it.name.endsWith(".jar") } == true) {
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", deps.path)
    }
    systemProperty("screenshotDir", layout.buildDirectory.get().asFile.path)
}
