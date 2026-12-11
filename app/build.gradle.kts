import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The study-suite site the WebView loads. The api is served on the same
// origin under /api. Set it in gradle.properties (studysuite.baseUrl).
val baseUrl = (findProperty("studysuite.baseUrl") as String).trimEnd('/')

// The common signing key, set in ~/.gradle/gradle.properties on each machine
// (backup and password in OpenCloud BackupCodes). Debug builds use it too, so an
// APK from any machine matches the one fingerprint in the site's assetlinks.json
// and can be installed over the previous one. Without it, the SDK's debug key.
val keystorePath = findProperty("studysuite.keystore.path") as String?

android {
    namespace = "dev.bastienluben.studysuite"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "dev.bastienluben.studysuite"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")
        manifestPlaceholders["appLinkHost"] = URI(baseUrl).host

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("common") {
                storeFile = file(keystorePath)
                storePassword = findProperty("studysuite.keystore.password") as String
                keyAlias = findProperty("studysuite.keystore.alias") as String
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("common")?.let { signingConfig = it }
        }
        release {
            signingConfigs.findByName("common")?.let { signingConfig = it }
            optimization {
                // Whole app. The template's packageScope (androidx, kotlin, kotlinx
                // only) moved a kotlin.text class away from a package-private
                // subclass: IllegalAccessError at launch, in WorkManager's init.
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.webkit)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.core.splashscreen)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}