import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.File
import java.util.Properties
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The NDK that builds hsud. CI installs exactly this version with sdkmanager.
val hsudNdkVersion = "27.2.12479018"

private val localProperties = rootProject.file("local.properties")

// True only for a real release build: the private key then comes from the environment (see signingConfigs).
val releaseSigning: Boolean = System.getenv("HERMESSU_MODE") == "release"

fun versionPart(ndk: File, index: Int): Int = ndk.name.split('.').getOrNull(index)?.toIntOrNull() ?: 0

/**
 * Finds the NDK folder by looking in the Android SDK directly (ANDROID_HOME, ANDROID_SDK_ROOT, then
 * sdk.dir in local.properties), instead of asking Android Gradle Plugin, whose answer was empty on CI.
 * The pinned [version] is preferred; if it is missing, the newest installed NDK is used and a warning
 * is printed, because any recent NDK can build hsud.
 */
fun locateNdk(version: String): File {
    val sdkDirFromFile = localProperties.takeIf { it.isFile }?.let { file ->
        Properties().apply { file.inputStream().use { load(it) } }.getProperty("sdk.dir")
    }
    val sdkRoots = listOfNotNull(System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"), sdkDirFromFile)
        .map { File(it) }
        .filter { it.isDirectory }
        .distinct()
    for (root in sdkRoots) {
        val exact = File(root, "ndk/$version")
        if (exact.isDirectory) return exact
    }
    val installed = sdkRoots
        .flatMap { root -> File(root, "ndk").listFiles()?.filter { it.isDirectory && File(it, "toolchains/llvm/prebuilt").isDirectory } ?: emptyList() }
        .sortedWith(compareBy<File>({ versionPart(it, 0) }, { versionPart(it, 1) }, { versionPart(it, 2) }))
    val newest = installed.lastOrNull()
    if (newest != null) {
        logger.warn("NDK $version is not installed; building hsud with ${newest.name} instead.")
        return newest
    }
    throw GradleException(
        "No NDK found. Looked for ndk/$version in: " +
            (if (sdkRoots.isEmpty()) "no Android SDK folder (set ANDROID_HOME)" else sdkRoots.joinToString())
    )
}

/**
 * Builds hsud (src/main/cpp/hsud.c), the app's own small root daemon, for arm64.
 *
 * hsud is a plain command-line program, so the NDK's clang is called directly: no CMake, no
 * externalNativeBuild. The result is named libhsud.so only so that it is packed into the APK and
 * unpacked on install; at run time it is copied to /data/adb/hsud and started from there.
 */
abstract class BuildHsudTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val source: RegularFileProperty

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:Internal
    abstract val ndkPath: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun build() {
        val toolchains = File(ndkPath.get(), "toolchains/llvm/prebuilt")
        val prebuilt = toolchains.listFiles()?.singleOrNull { it.isDirectory }
            ?: throw GradleException("NDK ${ndkVersion.get()} has no toolchain in $toolchains")
        // The "26" is the lowest Android version hsud is built for; the app's minSdk is 26 as well.
        val clang = prebuilt.resolve("bin/aarch64-linux-android26-clang")
        if (!clang.canExecute()) throw GradleException("NDK compiler not found: $clang")

        val abiDir = outputDir.get().asFile.resolve("arm64-v8a")
        abiDir.deleteRecursively()
        abiDir.mkdirs()
        val output = abiDir.resolve("libhsud.so")
        execOperations.exec {
            commandLine(
                clang.absolutePath,
                "-std=gnu11", "-O2", "-Wall", "-Wextra",
                "-fPIE", "-pie", "-s",
                // 16 KB memory pages, as newer Android versions expect.
                "-Wl,-z,max-page-size=16384",
                "-o", output.absolutePath,
                source.get().asFile.absolutePath
            )
        }
        if (!output.isFile || output.length() == 0L) throw GradleException("hsud was not built")
    }
}

android {
    namespace = "com.hermessu.app"
    compileSdk = 35
    ndkVersion = hsudNdkVersion

    defaultConfig {
        applicationId = "com.hermessu.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "0.2.0"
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
            keepDebugSymbols += "**/libhsud.so"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Every variant builds hsud and packs the result next to the other native libraries.
androidComponents {
    onVariants { variant ->
        val capitalized = variant.name.replaceFirstChar { it.uppercase() }
        val buildHsud = tasks.register<BuildHsudTask>("buildHsud$capitalized") {
            source.set(layout.projectDirectory.file("src/main/cpp/hsud.c"))
            ndkPath.set(providers.provider { locateNdk(hsudNdkVersion).absolutePath })
            ndkVersion.set(hsudNdkVersion)
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildHsud, BuildHsudTask::outputDir)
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
}
