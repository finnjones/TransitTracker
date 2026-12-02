import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import java.net.URI
import java.security.MessageDigest
import javax.inject.Inject

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

// Android target only when settings.gradle.kts found an Android SDK; iOS targets only on a Mac.
val androidEnabled = gradle.extra["tt.android"] == true
val iosEnabled = gradle.extra["tt.ios"] == true
if (androidEnabled) apply(plugin = "com.android.kotlin.multiplatform.library")

kotlin {
    jvmToolchain(21)
    jvm()
    if (androidEnabled) {
        (this as ExtensionAware).extensions.configure<KotlinMultiplatformAndroidLibraryTarget>("android") {
            namespace = "app.transittracker.core"
            compileSdk = libs.versions.android.compileSdk.get().toInt()
            minSdk = libs.versions.android.minSdk.get().toInt()
            compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
            // Robolectric tests of the Android platform glue (src/androidHostTest).
            withHostTest { isIncludeAndroidResources = true }
        }
    }
    if (iosEnabled) {
        iosArm64()
        iosSimulatorArm64()
    }

    sourceSets {
        all {
            languageSettings.optIn("kotlinx.serialization.ExperimentalSerializationApi")
            languageSettings.optIn("kotlinx.coroutines.ExperimentalCoroutinesApi")
        }
        commonMain.dependencies {
            api(project(":shared:model"))
            // Timetable pack reader: CompositeTimetable here, JvmTimetables for the JVM opener.
            api(project(":shared:timetable"))
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.json)
            implementation(libs.ktor.serialization.protobuf)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.cio)
            implementation(libs.zstd)
        }
        if (androidEnabled) {
            getByName("androidMain").dependencies {
                implementation(libs.ktor.client.okhttp)
                // zstd-jni's Android build: the same classes with .so files for the Android ABIs.
                implementation("com.github.luben:zstd-jni:${libs.versions.zstd.get()}@aar")
            }
            getByName("androidHostTest").dependencies {
                implementation(kotlin("test-junit"))
                implementation(libs.junit4)
                implementation(libs.robolectric)
                implementation(libs.androidx.test.core)
                implementation(libs.sqldelight.sqlite.driver)
                implementation(libs.sqlite.jdbc)
                // zstd-jni's desktop jar: host tests run on the build machine's JVM, where the
                // Android .so files from the aar cannot load.
                implementation(libs.zstd)
            }
        }
        if (iosEnabled) {
            iosMain.dependencies {
                implementation(libs.ktor.client.darwin)
            }
            iosTest.dependencies {
                // The tests write packs the way the pipeline does, then open them read-only.
                implementation(libs.sqldelight.native.driver)
            }
        }
    }
}

// List each Android host (Robolectric) test in the build log, so CI shows what ran.
tasks.withType<Test>().matching { it.name == "testAndroidHostTest" }.configureEach {
    testLogging { events("passed", "skipped", "failed") }
}

// ---- zstd for iOS (decision D1 in docs/ios-port-plan.md). zstd-jni is JVM only and iOS has no
// public zstd, so the decompressor half of the official zstd C library is built here from a
// pinned, checksummed release, into one static library per iOS target, and bound with cinterop
// (src/nativeInterop/cinterop/zstd.def). The library is embedded in the cinterop klib, so the app
// framework links it without further setup. Only on a Mac (tt.ios).
if (iosEnabled) {
    val zstdVersion = libs.versions.libzstd.get()
    // SHA-256 of zstd-$zstdVersion.tar.gz, as published next to it (zstd-$zstdVersion.tar.gz.sha256).
    val zstdSha256 = "eb33e51f49a15e023950cd7825ca74a4a2b43db8354825ac24fc1b7ee09e6fa3"
    val zstdDir = layout.buildDirectory.dir("zstd")

    val downloadZstd = tasks.register<DownloadVerified>("downloadZstd") {
        url.set("https://github.com/facebook/zstd/releases/download/v$zstdVersion/zstd-$zstdVersion.tar.gz")
        sha256.set(zstdSha256)
        archive.set(zstdDir.map { it.file("zstd-$zstdVersion.tar.gz") })
    }
    // The public headers and the sources the decompressor needs (paths inside lib/).
    val zstdFiles = listOf("zstd.h", "zstd_errors.h", "common/**", "decompress/**")
    val extractZstd = tasks.register<Sync>("extractZstd") {
        // A nested spec's patterns are not task inputs by themselves.
        inputs.property("files", zstdFiles)
        from(downloadZstd.flatMap { it.archive }.map { tarTree(resources.gzip(it)) }) {
            include(zstdFiles.map { "zstd-$zstdVersion/lib/$it" })
            eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(2).toTypedArray()) }
            includeEmptyDirs = false
        }
        into(zstdDir.map { it.dir("lib") })
    }

    kotlin.targets.withType<KotlinNativeTarget>().configureEach {
        val target = this
        // clang target triple and SDK per Kotlin target; iOS 17 is the app's minimum (D4).
        val (sdk, triple) = when (target.name) {
            "iosArm64" -> "iphoneos" to "arm64-apple-ios17.0"
            "iosSimulatorArm64" -> "iphonesimulator" to "arm64-apple-ios17.0-simulator"
            else -> error("No zstd build for ${target.name}")
        }
        val buildZstd = tasks.register<BuildZstd>("buildZstd${target.name.replaceFirstChar(Char::uppercase)}") {
            dependsOn(extractZstd)
            sourceDir.set(zstdDir.map { it.dir("lib") })
            this.sdk.set(sdk)
            clangTarget.set(triple)
            outputDir.set(zstdDir.map { it.dir("out/${target.name}") })
        }
        target.compilations.getByName("main").cinterops.create("zstd") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/zstd.def"))
            includeDirs(zstdDir.map { it.dir("lib") })
            extraOpts("-libraryPath", zstdDir.get().dir("out/${target.name}").asFile.path)
            tasks.named(interopProcessingTaskName).configure { dependsOn(buildZstd, extractZstd) }
        }
    }
}

/** Downloads [url] to [archive] once and fails unless its SHA-256 is [sha256]. */
abstract class DownloadVerified : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:OutputFile abstract val archive: RegularFileProperty

    @TaskAction
    fun download() {
        val file = archive.get().asFile
        file.parentFile.mkdirs()
        val part = File(file.parentFile, file.name + ".part")
        URI(url.get()).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
        val actual = MessageDigest.getInstance("SHA-256").digest(part.readBytes()).joinToString("") { "%02x".format(it) }
        if (actual != sha256.get()) {
            part.delete()
            throw GradleException("Checksum mismatch for ${url.get()}: expected ${sha256.get()}, got $actual")
        }
        if (!part.renameTo(file)) throw GradleException("Cannot move $part to $file")
    }
}

/**
 * Compiles zstd's decompressor (lib/common + lib/decompress, no assembly, no legacy formats) with
 * Xcode's clang for one iOS target and archives it as `libzstd.a` in [outputDir].
 */
abstract class BuildZstd @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputDirectory abstract val sourceDir: DirectoryProperty
    @get:Input abstract val sdk: Property<String>
    @get:Input abstract val clangTarget: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun build() {
        val lib = sourceDir.get().asFile
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val objDir = File(out, "obj").apply { mkdirs() }
        val sources = listOf(
            "common/debug.c", "common/entropy_common.c", "common/error_private.c", "common/fse_decompress.c",
            "common/xxhash.c", "common/zstd_common.c",
            "decompress/huf_decompress.c", "decompress/zstd_ddict.c", "decompress/zstd_decompress.c",
            "decompress/zstd_decompress_block.c",
        )
        val objects = sources.map { src ->
            val obj = File(objDir, src.replace('/', '_').removeSuffix(".c") + ".o")
            exec.exec {
                commandLine(
                    "xcrun", "--sdk", sdk.get(), "clang", "-c", "-O3", "-fPIC",
                    "-target", clangTarget.get(),
                    // As zstd's own Makefile builds it, minus the x86-64 assembly and the
                    // pre-v0.8 frame formats a pack never uses.
                    "-DXXH_NAMESPACE=ZSTD_", "-DZSTD_DISABLE_ASM", "-DZSTD_LEGACY_SUPPORT=0", "-DZSTD_MULTITHREAD=0",
                    "-I", lib.path, "-I", File(lib, "common").path,
                    File(lib, src).path, "-o", obj.path,
                )
            }
            obj.path
        }
        exec.exec { commandLine(listOf("xcrun", "--sdk", sdk.get(), "libtool", "-static", "-o", File(out, "libzstd.a").path) + objects) }
    }
}
