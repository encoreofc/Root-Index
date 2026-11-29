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

// The NDK that builds riod. CI installs exactly this version with sdkmanager.
val riodNdkVersion = "27.2.12479018"

private val localProperties = rootProject.file("local.properties")

fun versionPart(ndk: File, index: Int): Int = ndk.name.split('.').getOrNull(index)?.toIntOrNull() ?: 0

/**
 * Finds the NDK folder by looking in the Android SDK directly (ANDROID_HOME, ANDROID_SDK_ROOT, then
 * sdk.dir in local.properties), instead of asking Android Gradle Plugin, whose answer was empty on CI.
 * The pinned [version] is preferred; if it is missing, the newest installed NDK is used and a warning
 * is printed, because any recent NDK can build riod.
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
        logger.warn("NDK $version is not installed; building riod with ${newest.name} instead.")
        return newest
    }
    throw GradleException(
        "No NDK found. Looked for ndk/$version in: " +
            (if (sdkRoots.isEmpty()) "no Android SDK folder (set ANDROID_HOME)" else sdkRoots.joinToString())
    )
}

/**
 * Builds riod (src/main/cpp/riod.c), the app's own small root daemon, for arm64.
 *
 * riod is a plain command-line program, so the NDK's clang is called directly: no CMake, no
 * externalNativeBuild. The result is named libriod.so only so that it is packed into the APK and
 * unpacked on install; at run time it is copied to /data/adb/riod and started from there.
 */
abstract class BuildRiodTask : DefaultTask() {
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
        // The "26" is the lowest Android version riod is built for; the app's minSdk is 26 as well.
        val clang = prebuilt.resolve("bin/aarch64-linux-android26-clang")
        if (!clang.canExecute()) throw GradleException("NDK compiler not found: $clang")

        val abiDir = outputDir.get().asFile.resolve("arm64-v8a")
        abiDir.deleteRecursively()
        abiDir.mkdirs()
        val output = abiDir.resolve("libriod.so")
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
        if (!output.isFile || output.length() == 0L) throw GradleException("riod was not built")
    }
}

android {
    namespace = "com.rootindex.app"
    compileSdk = 35
    ndkVersion = riodNdkVersion

    defaultConfig {
        applicationId = "com.rootindex.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    // A fixed, committed debug key: every CI build is signed the same way,
    // so a new build installs over the previous one without uninstalling first.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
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
            keepDebugSymbols += "**/libriod.so"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Every variant builds riod and packs the result next to the other native libraries.
androidComponents {
    onVariants { variant ->
        val capitalized = variant.name.replaceFirstChar { it.uppercase() }
        val buildRiod = tasks.register<BuildRiodTask>("buildRiod$capitalized") {
            source.set(layout.projectDirectory.file("src/main/cpp/riod.c"))
            ndkPath.set(providers.provider { locateNdk(riodNdkVersion).absolutePath })
            ndkVersion.set(riodNdkVersion)
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildRiod, BuildRiodTask::outputDir)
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
