import com.google.protobuf.gradle.id

plugins {
    alias(libs.plugins.agp.app)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.protobuf)
    id("kotlin-parcelize")
}

// True only for a real release build: the private key then comes from the environment (see signingConfigs).
val releaseSigning: Boolean = System.getenv("HERMESSU_MODE") == "release"

android {
    namespace = "com.hermessu.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }
    buildToolsVersion = "37.0.0"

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
        // The manager pages show these in their build information.
        buildConfigField("boolean", "IS_PR_BUILD", "false")
        buildConfigField("String", "MANAGER_COMMIT", "\"${System.getenv("GITHUB_SHA").orEmpty()}\"")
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
        checkReleaseBuilds = false
    }

    compileOptions {
        // java.time and java.nio.file are used throughout the manager pages but only exist from Android 8.0
        // (and parts later); desugaring keeps them available.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            // Extract native libraries at install time so they can be executed.
            useLegacyPackaging = true
            excludes += "lib/*/libandroidx.graphics.path.so"
            // Ship the prebuilt binary byte-for-byte.
            keepDebugSymbols += "**/libbootimg.so"
        }
    }

    androidResources {
        generateLocaleConfig = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        aidl = true
        buildConfig = true
        compose = true
        resValues = true
    }
}

protobuf {
    protoc {
        artifact = libs.protobuf.protoc.get().toString()
    }
    generateProtoTasks {
        ofNonTest().forEach { task ->
            task.builtins {
                id("java") {
                    option("lite")
                }
                id("kotlin") {
                    option("lite")
                }
            }
        }
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material.icons.core)
    implementation(files("libs/material-icons-custom.jar"))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.documentfile)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigationevent.compose)

    implementation(libs.com.github.topjohnwu.libsu.core)
    implementation(libs.com.github.topjohnwu.libsu.service)
    implementation(libs.com.github.topjohnwu.libsu.io)

    implementation(libs.dev.rikka.rikkax.parcelablelist)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.gfm.strikethrough)
    implementation(libs.commonmark.ext.autolink)
    implementation(libs.commonmark.ext.task.list.items)

    implementation(libs.androidx.webkit)
    implementation(libs.hiddenapibypass)

    implementation(libs.miuix.ui)
    implementation(libs.miuix.icons)
    implementation(libs.miuix.nav)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.blur)

    implementation(libs.reorderable)

    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp)

    implementation(libs.material.kolor)
    implementation(libs.appiconloader)

    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.protobuf.kotlin.lite)
    implementation(libs.coil.compose)

    // Plain JVM tests of the pure logic (no phone needed): gradle testDebugUnitTest
    testImplementation(libs.junit)
    // The real org.json for unit tests: the copy inside android.jar only throws "not mocked".
    testImplementation("org.json:json:20240303")
}
