import java.io.ByteArrayOutputStream
import java.util.Properties
import javax.inject.Inject
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// local.properties values (git-ignored): godot.bin, aptabase.appKey, telemetry.debug.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}

// Telemetry (#85). The env var wins over local.properties; blank when neither is set. The key
// is public-by-design in the APK but must never be committed.
val aptabaseAppKey: String = (System.getenv("APTABASE_APP_KEY")?.takeIf { it.isNotBlank() }
    ?: localProps.getProperty("aptabase.appKey"))?.trim().orEmpty()
val telemetryInDebug: Boolean = localProps.getProperty("telemetry.debug")?.trim() == "true"
// The published APK is built with -Popenride.release=true (see the release gate below). Aptabase
// keeps Debug and Release events apart (aptabase.com/docs/build-modes), so a debugReal built
// without the flag - a local install on a test bike - reports as Debug, not as real riders.
val isReleaseBuild: Boolean = providers.gradleProperty("openride.release").orNull == "true"

android {
    namespace = "dev.digitalducktape.openride"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.digitalducktape.openride"
        // Android 10 (API 29). The reference tablet runs Android 11, but some Gen 2 bikes are
        // still on an Android 10 firmware and cannot be updated. Nothing in the app calls an
        // API above 29 — see the audit note in docs/DEVICE.md.
        minSdk = 29
        targetSdk = 34
        versionCode = 12
        versionName = "1.6.0-rc4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // T3 / #3: toggle between MockBikeDataSource and the real (unverified-on-hardware)
        // Gen 2 sensor binding in AppContainer. Defaults to false (Mock) — flip only when
        // building for the actual bike tablet, see PelotonBikeDataSource's TODOs.
        buildConfigField("boolean", "USE_REAL_BIKE_SENSOR", "false")

        // T22 / #22: which release APK asset this build updates itself from. The self-updater
        // matches `openride-<infix>-<versionCode>.apk` in the latest GitHub release, so a mock
        // dev build never offers to install the real bike APK over itself. Only the `real`
        // asset is published, so the mock build simply finds nothing and stays quiet.
        buildConfigField("String", "UPDATE_APK_ASSET_INFIX", "\"mock\"")

        // Telemetry (#85). BuildConfig.DEBUG is true for debug AND debugReal, so it must not
        // decide whether to send; these per-build-type fields do (overridden below).
        buildConfigField("String", "APTABASE_APP_KEY", "\"$aptabaseAppKey\"")
        buildConfigField("boolean", "TELEMETRY_SEND", "false")
        buildConfigField("boolean", "TELEMETRY_DEBUG_EVENTS", "false")
    }

    buildTypes {
        // Mini-games (#32): the Godot engine ships one native library per ABI (~26 MB compressed
        // each). The bike tablets are arm64, so the builds that reach a bike carry only that;
        // the mock debug build also keeps x86_64 so it still runs games on an x86 emulator.
        debug {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
            // Mock build: sends nothing unless local.properties has telemetry.debug=true, and
            // then tags events as debug so they stay out of the release numbers.
            buildConfigField("boolean", "TELEMETRY_SEND", telemetryInDebug.toString())
            buildConfigField("boolean", "TELEMETRY_DEBUG_EVENTS", "true")
        }

        release {
            isMinifyEnabled = false
            ndk { abiFilters += "arm64-v8a" }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

        // T3/#3: the real-sensor build. Identical to debug but flips USE_REAL_BIKE_SENSOR on
        // so AppContainer wires PelotonBikeDataSource (the live Gen 2 affernet binding) instead
        // of MockBikeDataSource. Installs alongside the mock build via a .real applicationId
        // suffix so both can coexist on the tablet. Build/install the real-sensor APK with:
        //     ./gradlew :app:installDebugReal
        create("debugReal") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".real"
            versionNameSuffix = "-real"
            buildConfigField("boolean", "USE_REAL_BIKE_SENSOR", "true")
            // This is the build published to the bike, so it updates from the `real` asset.
            buildConfigField("String", "UPDATE_APK_ASSET_INFIX", "\"real\"")
            // The published bike build is the one that reports (once the rider opts in). Its events
            // count as Release only when built by the release recipe; other installs are Debug.
            buildConfigField("boolean", "TELEMETRY_SEND", "true")
            buildConfigField("boolean", "TELEMETRY_DEBUG_EVENTS", (!isReleaseBuild).toString())
            matchingFallbacks += "debug"
            // Bike-only build: arm64 alone (initWith copied debug's emulator ABI too).
            ndk {
                abiFilters.clear()
                abiFilters += "arm64-v8a"
            }
        }
    }

    // debugReal is created with initWith(debug), which copies build settings but not source
    // sets. Share the debug-only tools (the head-tracker bench and fixture logger, #33) with it
    // so they run on the bike with the real sensors. Release never sees them.
    sourceSets {
        getByName("debugReal") {
            java.srcDir("src/debug/java")
            manifest.srcFile("src/debug/AndroidManifest.xml")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        // T3/#3: the real Gen 2 sensor binding talks to Peloton's affernet system service
        // through a reconstructed AIDL interface (app/src/main/aidl/com/onepeloton/...),
        // so the AIDL toolchain generates the Stub/proxy with the correct transaction codes
        // and Parcel marshalling instead of hand-rolled Parcel.transact() guesses.
        aidl = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            // -Popenride.snapshots=<dir> writes design-review PNGs (FloatingCardSnapshots); off by default.
            val snapshots = providers.gradleProperty("openride.snapshots").orNull
            all { test -> if (snapshots != null) test.systemProperty("openride.snapshots", snapshots) }
        }
    }

    // Mini-games: store games.pck uncompressed in the APK. Godot reads the pack through the
    // Android asset manager with seeks; in a deflated asset over 1 MB every backward seek
    // re-inflates from the start, which made the engine's first start take ~75 s on the bike
    // (measured 2026-10-20). The pack barely compresses anyway (14.3 -> 13.5 MB).
    androidResources {
        noCompress += "pck"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // Mini-games (#32): store native libraries compressed (extracted at install) rather
        // than page-aligned and uncompressed, so the Godot engine adds ~26 MB to the APK the
        // self-updater downloads instead of ~71 MB.
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

/**
 * Mini-games (#32): exports the Godot project in `games/` to `games.pck`, which lands at the
 * root of the APK's assets where GameHostActivity loads it (`--main-pack res://games.pck`).
 * Needs the Godot editor whose version matches the `org.godotengine:godot` library: set
 * `GODOT_BIN` (or `godot.bin` in local.properties) to its binary. See docs/GAMES.md.
 */
abstract class ExportGamesPackTask @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val projectFiles: ConfigurableFileCollection

    @get:Internal
    abstract val projectDir: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val godotBin: Property<String>

    /** The `org.godotengine:godot` version; the editor must be the same release. */
    @get:Input
    abstract val godotVersion: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun export() {
        val bin = godotBin.orNull?.takeIf { it.isNotBlank() }
            ?: throw GradleException("GODOT_BIN is not set. ${installHelp()}")
        if (!File(bin).canExecute()) {
            throw GradleException("GODOT_BIN=$bin is not an executable file. ${installHelp()}")
        }
        val version = godot(bin, "--version").trim()
        if (!version.startsWith(godotVersion.get())) {
            throw GradleException(
                "GODOT_BIN is Godot $version, but the app embeds Godot ${godotVersion.get()}; " +
                    "the pack must be exported by the same release. ${installHelp()}",
            )
        }
        val games = projectDir.get().asFile.path
        val pack = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }.resolve("games.pck")
        // Import first: a fresh checkout has no .godot/ import cache, and export needs it.
        godot(bin, "--headless", "--path", games, "--import")
        godot(bin, "--headless", "--path", games, "--export-pack", "Android", pack.path)
        if (!pack.isFile || pack.length() == 0L) {
            throw GradleException("Godot did not write $pack; see its output above.")
        }
    }

    private fun godot(vararg args: String): String {
        val out = ByteArrayOutputStream()
        execOperations.exec {
            commandLine(*args)
            standardOutput = out
        }
        return out.toString()
    }

    private fun installHelp() =
        "The mini-games need the Godot ${godotVersion.get()} editor to export games/: install it " +
            "(`brew install --cask godot`, or https://godotengine.org/download/archive/), then " +
            "`export GODOT_BIN=/Applications/Godot.app/Contents/MacOS/Godot` (or add " +
            "`godot.bin=...` to local.properties). See docs/GAMES.md."
}

/**
 * APK/bundle packaging tasks of every variant. The pack is exported only when one of them is
 * scheduled, or when exportGamesPack is asked for by name.
 */
val apkPackagingTasks = mutableSetOf<String>()
var gamesPackNeeded = false
gradle.taskGraph.whenReady {
    gamesPackNeeded = allTasks.any { it.project == project && it.name in apkPackagingTasks } ||
        gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "exportGamesPack" }
}

val exportGamesPack = tasks.register<ExportGamesPackTask>("exportGamesPack") {
    group = "build"
    description = "Exports the Godot project in games/ to games.pck for the APK's assets."
    val games = rootProject.layout.projectDirectory.dir("games")
    projectDir.set(games)
    projectFiles.from(fileTree(games) { exclude(".godot/**", "tests/**") })
    val localGodotBin = localProps.getProperty("godot.bin")
    godotBin.set(providers.environmentVariable("GODOT_BIN").orElse(provider { localGodotBin }))
    godotVersion.set(libs.versions.godot.get())
    // Unit tests merge the variant's assets too, but must not need Godot: skip the export
    // unless this build packages an APK or bundle (assemble*, install*, bundle*) or the task
    // was asked for by name. Skipped, it leaves its output as it was.
    onlyIf("an APK or bundle is being packaged") { gamesPackNeeded }
}

// Every variant's assets include the pack, so asset merging runs exportGamesPack first.
androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(exportGamesPack, ExportGamesPackTask::outputDir)
        val name = variant.name.replaceFirstChar { it.uppercase() }
        apkPackagingTasks += listOf("package$name", "package${name}Bundle")
    }
}

// Release gate (#85): `-Popenride.release=true` refuses to build without an Aptabase key, so a
// published APK can't silently ship with telemetry dead. Ordinary builds may have a blank key.
if (isReleaseBuild) {
    tasks.configureEach {
        if (name == "preDebugRealBuild" || name == "preReleaseBuild") {
            doFirst {
                if (aptabaseAppKey.isBlank()) {
                    throw GradleException(
                        "Aptabase app key missing: set aptabase.appKey in local.properties or APTABASE_APP_KEY",
                    )
                }
                // The SDK picks its host from the key's region; the notice promises US storage.
                if (!aptabaseAppKey.startsWith("A-US-")) {
                    throw GradleException("Aptabase app key must be a US-region key (A-US-...)")
                }
            }
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.androidx.exifinterface)
    // The class player's document-start script (#73).
    implementation(libs.androidx.webkit)

    // Mini-games (#32): the Godot engine as an Android library; GameHostActivity embeds it.
    // Must match the editor version that exports games/ (checked by exportGamesPack).
    implementation(libs.godot)
    implementation(libs.androidx.fragment)

    // Mini-games head tracker (#33): CameraX image analysis (no preview) feeding MediaPipe
    // Tasks (Apache-2.0), with its model bundled in assets. lifecycle-process lets the camera
    // follow the app's foreground state.
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.mediapipe.tasks.vision)
    implementation(libs.androidx.lifecycle.process)

    // Opt-in usage telemetry (#85).
    // The SDK (0.0.9, and still 0.1.0) declares androidx.test:monitor as an `implementation`
    // dep by mistake; its main code imports nothing from androidx.test, so keep the test libs
    // out of the shipped APK.
    implementation(libs.aptabase.kotlin) { exclude(group = "androidx.test") }

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // Ride webhook deliveries (#105): queued so they survive the process being killed between rides.
    implementation(libs.androidx.work.runtime.ktx)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    // Telemetry tests reflect over the sealed event classes; tests only, never shipped.
    testImplementation(libs.kotlin.reflect)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    // Compose UI tests under Robolectric (the floating metrics card, #100). The manifest
    // artifact adds the empty test activity createComposeRule launches, to debug builds only.
    testImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)

    // Instrumented (on-device) tests. Used by SensorBindingInstrumentedTest to verify the
    // real Gen 2 affernet bind/decode pipeline on the physical bike tablet (T3/#3).
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation("androidx.test:runner:1.6.1")
}
