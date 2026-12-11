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

// The version comes from git, the same locally and in CI:
// - on a tag v1.2.0 with a clean tree: 1.2.0 (a release, see release.yml);
// - 5 commits after it: 1.2.1-dev.5+abc1234, named after the next patch so it
//   sorts between the two releases;
// - with uncommitted changes: the same with -dirty.
// versionCode is the commit count: it grows with every commit on master, so each
// build installs over the previous one, dev or release. Needs the full history
// (CI checks out with fetch-depth 0). Outside a git checkout: 1.0, code 1.
fun git(vararg args: String): String? = runCatching {
    providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.run { if (result.get().exitValue == 0) standardOutput.asText.get().trim() else null }
}.getOrNull()

val gitCommits = git("rev-list", "--count", "HEAD")?.toIntOrNull()
val gitVersionName = gitCommits?.let {
    val tag = git("describe", "--tags", "--abbrev=0", "--match", "v[0-9]*.[0-9]*.[0-9]*")
    val (major, minor, patch) = (tag ?: "v0.0.0").removePrefix("v").split('.').map(String::toInt)
    val sinceTag = git("rev-list", "--count", if (tag != null) "$tag..HEAD" else "HEAD")!!.toInt()
    val dirty = !git("status", "--porcelain").isNullOrEmpty()
    if (sinceTag == 0 && !dirty) "$major.$minor.$patch"
    else "$major.$minor.${patch + 1}-dev.$sinceTag+${git("rev-parse", "--short", "HEAD")}" +
        if (dirty) "-dirty" else ""
}

android {
    namespace = "dev.bastienluben.studysuite"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "dev.bastienluben.studysuite"
        minSdk = 26
        targetSdk = 36
        versionCode = gitCommits ?: 1
        versionName = gitVersionName ?: "1.0"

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