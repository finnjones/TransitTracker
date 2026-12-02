import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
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
            namespace = "app.transittracker.timetable"
            compileSdk = libs.versions.android.compileSdk.get().toInt()
            minSdk = libs.versions.android.minSdk.get().toInt()
            compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
            // Robolectric tests of the read-only pack driver (src/androidHostTest).
            withHostTest { isIncludeAndroidResources = true }
        }
    }
    if (iosEnabled) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            // The system SQLite, for the read-only pack driver (iosMain); iOS's own libsqlite3.
            target.compilations.getByName("main").cinterops.create("sqlite3") {
                definitionFile.set(project.file("src/nativeInterop/cinterop/sqlite3.def"))
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared:model"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain.dependencies {
            // api: the pipeline writes packs through JvmTimetables and opens them with the same driver.
            api(libs.sqldelight.sqlite.driver)
            api(libs.sqlite.jdbc)
        }
        if (androidEnabled) {
            getByName("androidHostTest").dependencies {
                implementation(kotlin("test-junit"))
                implementation(libs.junit4)
                implementation(libs.robolectric)
                implementation(libs.androidx.test.core)
                // The tests write packs the way the pipeline does (JDBC SQLite + PackWriter).
                implementation(libs.sqldelight.sqlite.driver)
                implementation(libs.sqlite.jdbc)
            }
        }
        if (iosEnabled) {
            // iosMain opens packs with its own read-only driver over the system SQLite
            // (platform.sqlite3). The tests write packs the way the pipeline does, through
            // SQLDelight's native driver, then open them with that read-only driver.
            iosTest.dependencies {
                implementation(libs.sqldelight.native.driver)
            }
        }
    }
}

sqldelight {
    databases {
        create("TimetableDb") {
            packageName.set("app.transittracker.timetable.db")
        }
    }
}

// List each Android host (Robolectric) test in the build log, so CI shows what ran.
tasks.withType<Test>().matching { it.name == "testAndroidHostTest" }.configureEach {
    testLogging { events("passed", "skipped", "failed") }
}
