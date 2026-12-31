plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val apiBaseUrl = providers.gradleProperty("btmap.apiBaseUrl").getOrElse("https://btmap.pl")

// Release signing comes from ~/.gradle/gradle.properties (never from the repository):
// BTMAP_STORE_FILE, BTMAP_STORE_PASSWORD, BTMAP_KEY_ALIAS, BTMAP_KEY_PASSWORD.
val releaseStoreFile = providers.gradleProperty("BTMAP_STORE_FILE").orNull

android {
    namespace = "pl.btmap.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "pl.btmap.mobile"
        minSdk = 28
        targetSdk = 35
        versionCode = 24
        versionName = "0.1.0-beta.23"
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
    }

    // One code base, two APKs: "modern" for Android 12+ (the full feature set) and "legacy" for
    // Android 9-11, where the newer telephony APIs are skipped at runtime. Same package, so a phone
    // upgrades from one to the other.
    flavorDimensions += "android"
    productFlavors {
        create("modern") {
            dimension = "android"
            minSdk = 31
        }
        create("legacy") {
            dimension = "android"
            minSdk = 28
            versionNameSuffix = "-legacy"
        }
    }

    signingConfigs {
        if (releaseStoreFile != null) create("release") {
            storeFile = file(releaseStoreFile)
            storePassword = providers.gradleProperty("BTMAP_STORE_PASSWORD").get()
            keyAlias = providers.gradleProperty("BTMAP_KEY_ALIAS").get()
            keyPassword = providers.gradleProperty("BTMAP_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // libcelllock.so is a program and not a library, so it has to be there as a file.
    packaging { jniLibs.useLegacyPackaging = true }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions { kotlinCompilerExtensionVersion = libs.versions.composeCompiler.get() }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":modem"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.shizuku.api)
    implementation(libs.osmdroid)
    implementation(libs.shizuku.provider)
    implementation(libs.hiddenapibypass)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    implementation(libs.coil.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)
}
