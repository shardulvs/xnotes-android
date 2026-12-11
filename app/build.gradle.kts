import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Release signing is read from a gitignored keystore.properties when present.
// F-Droid builds without that file, producing an unsigned APK it verifies against
// the published (signed) binary for reproducible builds.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val hasReleaseSigning = keystorePropertiesFile.exists()
val keystoreProperties = Properties().apply {
    if (hasReleaseSigning) keystorePropertiesFile.inputStream().use { load(it) }
}

// The Web OAuth client id Credential Manager needs to offer Google accounts for Drive sync.
// It is a public identifier, not a credential: the client secret beside it in the console is
// never used or carried by this app, there is no server to use it with, and the Android client
// (package + signing SHA-1) is what actually says which app may ask. The default below is this
// fork's own project, so a plain checkout builds the app its author runs; a fork of the fork
// points it at its own Google Cloud project without touching code, either with
// -PdriveWebClientId=<id> or a drive.webClientId line in the gitignored local.properties.
// That matters beyond tidiness: drive.file can only see what one OAuth project created, so a
// build signed with somebody else's key needs their project, and would find an empty Drive
// folder rather than this one's notes if it borrowed the id below.
val driveWebClientId: String = run {
    val local = Properties().apply {
        val file = rootProject.file("local.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    val held = providers.gradleProperty("driveWebClientId").orNull
        ?: local.getProperty("drive.webClientId")
        ?: "470614847624-qf858onfevlvm6cj0lrg8p26d6972p36.apps.googleusercontent.com"
    require(held.matches(Regex("[A-Za-z0-9._-]+"))) { "driveWebClientId is not an OAuth client id" }
    held
}

android {
    // The code keeps upstream's namespace, so following upstream stays a merge rather than a
    // rename; only the application id below is this fork's own.
    namespace = "com.xnotes"
    compileSdk = 36
    // Pinned toolchain for the vendored native builds (F-Droid reproducibility).
    ndkVersion = "27.0.12077973"

    defaultConfig {
        // This fork's own id (debug adds ".debug"), so it installs beside the official xnotes
        // instead of over it: the two are signed with different keys, and one id would make
        // every install a choice between them. It is also the package the Drive sync OAuth
        // clients are registered for, which is why the change lands with that work and before
        // any of it runs — an id changed later would orphan the OAuth clients and the Drive
        // files they can see. Provider authorities in the manifest are already written as
        // ${applicationId}, and the launcher aliases name classes in the namespace above, so
        // nothing else has to move. A device that ran this fork under the old id gets a new
        // app, not an update, and picks its notes folder again; the notes themselves are
        // files in that folder and are untouched.
        applicationId = "io.github.yuki771555.xnotes"
        minSdk = 26
        targetSdk = 36
        versionCode = 74
        versionName = "0.9.13"
        buildConfigField("String", "DRIVE_WEB_CLIENT_ID", "\"$driveWebClientId\"")
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_static"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            // The tree-sitter parser tables gzip ~6x: compressed packaging keeps the
            // APK at ~12MB instead of ~30MB, at the cost of extract-on-install.
            useLegacyPackaging = true
        }
    }

    // F-Droid rejects the AGP dependency-metadata block in the APK signing block.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            // R8 shrinks/optimises release builds (see proguard-rules.pro for the few keeps). R8
            // output is reproducible (pinned AGP fixes the R8 version + mapping); the one
            // non-reproducible artefact, the baseline profile, is dropped below (see ArtProfile).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // For DRIVE_WEB_CLIENT_ID above, and nothing else so far.
        buildConfig = true
        // The local declaration of HyperOS's Pencil Engine Binder interface (XiaomiPencilEngine).
        aidl = true
    }

    // Lists every values-* translation in the manifest so Android 13+ offers a per-app language.
    androidResources {
        generateLocaleConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// F-Droid runs verified builds: its from-source APK must byte-match the released one. AGP's
// auto-merged baseline profile (assets/dexopt/baseline.prof, built from the Compose/AndroidX
// library profiles) is not reproducible across build hosts, so omit it from release builds.
// Tradeoff: slightly slower first-run startup (no ART pre-warm profile).
tasks.configureEach {
    if (name.contains("ArtProfile")) enabled = false
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.pdfbox.android)
    implementation(libs.androidsvg)
    implementation(libs.latex.base)
    implementation(libs.latex.parser)
    implementation(libs.latex.renderer)
    implementation(libs.bundles.commonmark)
    // Drive sync: who is syncing, and the hour-long permission to. The Drive calls themselves
    // are REST over HttpURLConnection (sync/DriveClient.kt), so no Google API client and no
    // HTTP stack arrive with these. Play services is proprietary, which is one more reason this
    // fork is not the F-Droid build (see README).
    implementation(libs.play.services.auth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.google.id)
    // Automatic sync's queue, and the only thing it brings: a save settling and a slow period,
    // both waiting for a network and a battery that is not low (sync/SyncWorker.kt). Its
    // manifest brings the boot and wake permissions that queue needs to survive a restart.
    implementation(libs.androidx.work.runtime.ktx)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.json)
}
