import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// signing/ is never committed. Every update must be signed with the same key,
// or phones will refuse to install it over the existing app.
val signing = Properties().apply {
    val f = rootProject.file("signing/signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// The only place the name lives. Changing it does not affect updates; changing applicationId would.
val appName = "Skerry"

// The version for Google Play is built with -Pstore=play. Its invites open a page that names no other store, and it
// leaves out a step that only apps from elsewhere need. Everything else is the same.
val play = providers.gradleProperty("store").orNull == "play"

android {
    namespace = "dev.nfckey.applock"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.skerryapp.skerry"
        minSdk = 31
        targetSdk = 36
        versionCode = 30
        versionName = "0.27"
        resValue("string", "app_name", appName)
        buildConfigField("String", "APP_NAME", "\"$appName\"")
        buildConfigField("boolean", "PLAY", "$play")
    }
    signingConfigs {
        if (signing.containsKey("storePassword")) create("release") {
            storeFile = rootProject.file("signing/app.p12")
            storeType = "PKCS12"
            storePassword = signing.getProperty("storePassword")
            keyAlias = "app"
            keyPassword = signing.getProperty("storePassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.setForkEvery(1) } // a fresh process per test class, see HoldToLockTest
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("com.google.zxing:core:3.5.3") // reads and draws the printed QR code
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}
