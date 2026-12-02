plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// True only for a real release build: the private key then comes from the environment (see signingConfigs).
val releaseSigning: Boolean = System.getenv("HERMESSU_MODE") == "release"

android {
    namespace = "com.hermessu.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hermessu.app"
        minSdk = 26
        targetSdk = 34
        // CI sets HERMESSU_VERSION_CODE (it grows with every build) so each update is newer than the last.
        // A local build without it keeps 2, which no CI build will ever be lower than.
        versionCode = System.getenv("HERMESSU_VERSION_CODE")?.toIntOrNull() ?: 2
        versionName = "0.2.2"
        // Where the app looks for updates: the update.json of the latest GitHub release of this repo.
        // CI fills GITHUB_REPOSITORY ("owner/name"); without it the in-app updater stays off.
        val repo = System.getenv("GITHUB_REPOSITORY").orEmpty()
        buildConfigField(
            "String", "UPDATE_URL",
            if (repo.isNotEmpty()) "\"https://github.com/$repo/releases/latest/download/update.json\"" else "\"\""
        )
    }

    // TWO keys, on purpose (see SECURITY.md):
    //  - "debug": app/debug.keystore is committed and its password is public. Dev builds only, for a spare
    //    test phone. A root daemon built to trust this key trusts anyone who signs with it.
    //  - "hermessuRelease": a private key, read from the environment (HERMESSU_MODE=release plus
    //    HERMESSU_KEYSTORE, HERMESSU_KEYSTORE_PASS, HERMESSU_KEY_ALIAS, HERMESSU_KEY_PASS). CI fills these
    //    from GitHub secrets; scripts/make-release-key.sh creates the key. Without it the release
    //    build is left UNSIGNED instead of silently falling back to the public key.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseSigning) {
            create("hermessuRelease") {
                storeFile = file(requireNotNull(System.getenv("HERMESSU_KEYSTORE")) { "HERMESSU_KEYSTORE is not set" })
                storeType = "pkcs12"
                storePassword = requireNotNull(System.getenv("HERMESSU_KEYSTORE_PASS")) { "HERMESSU_KEYSTORE_PASS is not set" }
                keyAlias = requireNotNull(System.getenv("HERMESSU_KEY_ALIAS")) { "HERMESSU_KEY_ALIAS is not set" }
                keyPassword = requireNotNull(System.getenv("HERMESSU_KEY_PASS")) { "HERMESSU_KEY_PASS is not set" }
            }
        }
    }

    buildTypes {
        getByName("debug") {
            // Signed with the public key: marked in the version name and shown as a warning in the app.
            versionNameSuffix = "-dev"
            buildConfigField("boolean", "DEV_KEY", "true")
        }
        getByName("release") {
            isMinifyEnabled = false
            buildConfigField("boolean", "DEV_KEY", "false")
            signingConfig = if (releaseSigning) signingConfigs.getByName("hermessuRelease") else null
        }
    }

    // Lint must not fail a release build over warnings; the real checks are the CI steps.
    lint {
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        jniLibs {
            // Extract native libraries at install time so they can be executed.
            useLegacyPackaging = true
            // Ship the prebuilt binary byte-for-byte.
            keepDebugSymbols += "**/libbootimg.so"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Plain JVM tests of the pure logic (no phone needed): gradle testDebugUnitTest
    testImplementation("junit:junit:4.13.2")
    // The real org.json for unit tests: the copy inside android.jar only throws "not mocked".
    testImplementation("org.json:json:20240303")
}
