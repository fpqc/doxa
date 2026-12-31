@file:Suppress("UnstableApiUsage")

import com.android.build.api.artifact.SingleArtifact
import java.util.Properties
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.GradleException
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.xml.sax.InputSource

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.ksp)
    id("com.diffplug.spotless") version "8.2.1"
    alias(libs.plugins.kover)
}

val localProperties = Properties()
abstract class DoxaAssets : Sync() {
    @get:org.gradle.api.tasks.OutputDirectory
    abstract val generated: org.gradle.api.file.DirectoryProperty
}

val stageLibreRemote = tasks.register<Exec>("stageLibreRemote") {
    val helper = rootProject.file("tools/doxa-remote")
    workingDir(helper)
    inputs.files(fileTree(helper) {
        include("src/**/*.rs", ".cargo/config.toml", "Cargo.*", "canonical-vectors.json", "package.sh", "reproduce.py")
    }).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(layout.buildDirectory.dir("generated/doxaRemote/assets"))
    if (System.getProperty("os.name").startsWith("Windows")) {
        commandLine("wsl.exe", "-d", "Ubuntu-Calibre", "--", "bash", "package.sh")
    } else {
        commandLine("bash", "package.sh")
    }
}

val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { localProperties.load(it) }
}

// Pinned so every machine (dev, CI, release pipeline) links the office_oxide crate
// with the same NDK clang. CI greps this line and installs that NDK before Gradle
// runs, because the cargo target linker is resolved at configuration time.
val androidNdkVersion = "30.0.16248370"
val androidCmakeVersion = "4.4.5"
val androidBuildToolsVersion = "37.0.0"

fun configuredAppLocaleTags(): Set<String> {
    val localesConfigXml = providers
        .fileContents(layout.projectDirectory.file("src/main/res/xml/locales_config.xml"))
        .asText
        .get()
    val androidNamespace = "http://schemas.android.com/apk/res/android"
    val document = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(InputSource(StringReader(localesConfigXml)))
    val localeNodes = document.getElementsByTagName("locale")

    return buildSet {
        for (index in 0 until localeNodes.length) {
            val name = localeNodes.item(index)
                .attributes
                ?.getNamedItemNS(androidNamespace, "name")
                ?.nodeValue
                ?.takeIf { it.isNotBlank() }
            if (name != null) add(name)
            // Keep the public BCP 47 tag and the Android resource qualifier for Hebrew.
            if (name == "he") add("iw")
        }
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

android {
    namespace = "io.github.fpqc.doxa"
    compileSdk = 37
    compileSdkMinor = providers.gradleProperty("composeSdkMinor").get().toInt()
    ndkVersion = androidNdkVersion
    buildToolsVersion = androidBuildToolsVersion

    defaultConfig {
        applicationId = "io.github.fpqc.doxa"
        minSdk = 35
        targetSdk = 36
        versionCode = 80
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        externalNativeBuild {
            cmake {
                cppFlags += ""
            }
        }
        buildConfigField("boolean", "IS_PRO", "false")
        buildConfigField("boolean", "IS_OFFLINE", "false")
    }

    flavorDimensions += "version"
    productFlavors {
        listOf("oss", "libre").forEach { edition ->
            create(edition) {
                dimension = "version"
                versionNameSuffix = "-$edition"
                if (edition == "libre") applicationIdSuffix = ".libre"
                else isDefault = true
            }
        }
    }
    sourceSets.getByName("main").kotlin.srcDir("src/community/kotlin")

    packaging {
        jniLibs {
            excludes += "**/libbrotlienc.so"
            excludes += "**/libbrotlidec.so"
            excludes += "**/libbrotlicommon.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Bouncy Castle ships the same license in bcprov, bcpkix and bcutil.
            merges += "META-INF/LICENSE.md"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/services/io.grpc.LoadBalancerProvider"
            excludes += "composeResources/**"
        }
    }

    signingConfigs {
        create("release") {
            val storePath = localProperties.getProperty("MYAPP_RELEASE_STORE_FILE")
            if (!storePath.isNullOrEmpty()) {
                storeFile = file(storePath)
                storePassword = localProperties.getProperty("MYAPP_RELEASE_STORE_PASSWORD")
                keyAlias = localProperties.getProperty("MYAPP_RELEASE_KEY_ALIAS")
                keyPassword = localProperties.getProperty("MYAPP_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            val storePath = localProperties.getProperty("MYAPP_RELEASE_STORE_FILE")
            if (!storePath.isNullOrEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

        create("fastRelease") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".fast"
            externalNativeBuild.cmake.arguments.add("-DDOXA_TURN_HINT_TRIAL=ON")
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            isShrinkResources = false
            isMinifyEnabled = false
        }

        create("releaseOffline") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "IS_OFFLINE", "true")
            isShrinkResources = true
        }
    }

    for (type in listOf("release", "fastRelease", "releaseOffline")) {
        sourceSets.getByName(type).kotlin.srcDir("src/nonDebug/kotlin")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    androidResources {
        localeFilters += configuredAppLocaleTags()
            .map { it.toAndroidResourceConfiguration() }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    publishing {
        singleVariant("release") {
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = providers.gradleProperty("doxa.fdroidCmakeVersion").getOrElse(androidCmakeVersion)
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.maxHeapSize = "4g"
            it.jvmArgs("-Xss2m")
            // The resource-contract tests (launcher icon, string resources) read src/main/res
            // straight off disk rather than through the merged resources, so Gradle sees no
            // input change when only an asset does and skips them as up-to-date. That leaves
            // the launcher icon's own contract green against an icon it no longer describes,
            // which is the one case it exists to catch -- regenerating the icon changes nothing
            // else the test task depends on.
            it.inputs.dir(layout.projectDirectory.dir("src/main/res"))
                .withPathSensitivity(PathSensitivity.RELATIVE)
                .optional()
        }
    }
    configurations {
        named("testImplementation") {
            exclude(group = "org.slf4j", module = "slf4j-android")
        }
    }
}

androidComponents {
    onVariants(selector().all()) { variant ->
        val flavor = variant.productFlavors.firstOrNull()?.second.orEmpty()
        val notices = tasks.register<DoxaAssets>("wire${variant.name.replaceFirstChar { it.uppercase() }}Notices") {
            from(rootProject.file("docs/licensing")) {
                include("README.md", "credits.md", "LICENSE*", "APACHE-2.0.txt", "FONTS.txt", "native/**", "jvm/**", "office/NOTICES.txt")
                into("licensing")
            }
            into(generated)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(notices, DoxaAssets::generated)
        if (flavor == "libre") {
            val assets = tasks.register<DoxaAssets>("wire${variant.name.replaceFirstChar { it.uppercase() }}RemoteAssets") {
                from(stageLibreRemote)
                into(generated)
            }
            variant.sources.assets?.addGeneratedSourceDirectory(assets, DoxaAssets::generated)
        }
        variant.androidTest?.let { test ->
            val samples = tasks.register<DoxaAssets>("wire${test.name.replaceFirstChar { it.uppercase() }}MobiSamples") {
                from("src/main/cpp/libmobi/tests/samples") {
                    include("sample-unicode-huffdic.mobi", "sample-unicode-uncompressed.mobi")
                }
                into(generated)
            }
            test.sources.assets?.addGeneratedSourceDirectory(samples, DoxaAssets::generated)
        }
        val buildType = variant.buildType.orEmpty()
        val versionName = variant.outputs.single().versionName
        val taskName = "copy${variant.name.replaceFirstChar { it.uppercase() }}Apk"

        val mergedManifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
        tasks.withType<Test>().configureEach {
            if (name == "test${variant.name.replaceFirstChar { it.uppercase() }}UnitTest") {
                inputs.file(mergedManifest)
                systemProperty("doxa.test.mergedManifest", mergedManifest.get().asFile.absolutePath)
            }
        }

        val copyApk = tasks.register<Copy>(taskName) {
            from(variant.artifacts.get(SingleArtifact.APK))
            include("*.apk")
            into(layout.buildDirectory.dir("outputs/renamed-apk/${variant.name}"))
            rename {
                "Doxa-$flavor-v${versionName.get()}-$buildType.apk"
            }
        }

        val assembleTaskName = "assemble${variant.name.replaceFirstChar { it.uppercase() }}"
        tasks.configureEach {
            if (name == assembleTaskName) {
                finalizedBy(copyApk)
            }
        }
    }
}

fun String.toAndroidResourceConfiguration(): String {
    if (this == "id") return "in"

    val languageTagParts = split("-")
    return if (languageTagParts.size == 2 && languageTagParts[1].length == 2) {
        "${languageTagParts[0]}-r${languageTagParts[1].uppercase()}"
    } else {
        this
    }
}

// ===================================================================
// office_oxide_bridge (Rust) — see modules/office-oxide-bridge
// ===================================================================
// Cargo target triple per Android ABI this app ships. x86_64 is included so
// debug builds on an x86_64 emulator keep working; the release packaging step
// still strips x86 ABIs (see the androidComponents block below).
val officeOxideAbis = mapOf(
    "arm64-v8a" to "aarch64-linux-android",
    "armeabi-v7a" to "armv7-linux-androideabi",
    "x86_64" to "x86_64-linux-android",
    // 32-bit x86 is only ever built for debug emulators; release packaging
    // strips x86 ABIs (see the androidComponents block below).
    "x86" to "i686-linux-android",
)

val officeOxideCrateDir = rootProject.layout.projectDirectory.dir("modules/office-oxide-bridge")
val officeOxideJniLibsDir = layout.buildDirectory.dir("generated/officeOxideJni")
fun resolveCargoExecutable(): String? {
    val executable = if (File.separatorChar == '\\') "cargo.exe" else "cargo"
    val pathEntries = System.getenv("PATH").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }
    val candidates = buildList {
        addAll(pathEntries.map { File(it, executable) })
        add(File(resolveCargoHome(), "bin/$executable"))
    }
    return candidates.firstOrNull { it.canExecute() }?.absolutePath
}

/** The `CARGO_HOME` cargo will use, resolved the same way cargo resolves it. */
fun resolveCargoHome(): String = System.getenv("CARGO_HOME")
    ?.takeIf { it.isNotBlank() }
    ?: File(System.getProperty("user.home"), ".cargo").absolutePath

/**
 * `rustup` installs the toolchain pinned by `rust-toolchain.toml` on the first
 * cargo invocation, and it is not safe against several processes doing that at
 * the same time: they race renaming the same `downloads/<sha>.partial` and the
 * losers fail the build with "component download failed … could not rename
 * downloaded file". Every per-ABI cargo build therefore waits for this single
 * warm-up, which also installs the Android targets declared in that file.
 */
val officeOxideToolchainWarmUp = tasks.register<Exec>("warmOfficeOxideToolchain") {
    group = "build"
    description = "Installs the Rust toolchain pinned by rust-toolchain.toml, before the per-ABI cargo builds."
    val cargo: String? = resolveCargoExecutable()
    onlyIf("Rust toolchain (cargo) is installed") { cargo != null }
    workingDir = officeOxideCrateDir.asFile
    commandLine(cargo ?: "cargo", "--version")
}

/**
 * Builds `liboffice_oxide_bridge.so` for one ABI with cargo, then stages it into
 * `build/generated/officeOxideJni/<abi>/`, which the Android plugin packages as
 * a jniLib. Staging (rather than pointing at cargo's own output directory) keeps
 * the packaged path ABI-shaped and lets Gradle model the dependency.
 */
fun registerOfficeOxideLibrary(abi: String, cargoTriple: String): TaskProvider<Sync> {
    val label = abi.replaceFirstChar { it.uppercase() }

    // Everything below is resolved here, at configuration time, into plain
    // Strings: the tasks themselves then carry no closures, which keeps them
    // compatible with the configuration cache (org.gradle.configuration-cache=true).
    //
    // Resolution is deliberately lenient: a machine without the Rust toolchain
    // (IDE sync, partial builds) must still configure. The tasks simply skip
    // via onlyIf, and CMake fails later with an actionable message if the .so
    // is actually needed but missing.
    val cargo: String? = resolveCargoExecutable()
    if (cargo == null) {
        logger.warn(
            "office_oxide: cargo not found; :app:buildOfficeOxide* tasks will skip. " +
                "Install the Rust toolchain from https://rustup.rs to build native Office support."
        )
    }
    // The NDK's clang wrapper is the only linker that understands the flags
    // rustc emits for Android. Without this cargo falls back to the host `cc`
    // and fails with `ld: unknown options: --version-script ...`.
    // On Windows the target wrappers are cmd scripts. Invoke clang directly so
    // rustc can pass long argument lists without going through cmd.exe.
    val windows = hostNdkPrebuilt() == "windows-x86_64"
    val ndk = resolveOfficeNdk(abi)
    val missingLinker = "Missing Android NDK $androidNdkVersion linker for $abi. " +
        "Install it before running Gradle with sdkmanager \"ndk;$androidNdkVersion\"."

    val cargoBuild = tasks.register<Exec>("buildOfficeOxide$label") {
        group = "build"
        description = "Builds the office_oxide Rust bridge for $abi ($cargoTriple)."
        onlyIf("Rust toolchain (cargo) is installed") { cargo != null }
        dependsOn(officeOxideToolchainWarmUp)
        workingDir = officeOxideCrateDir.asFile

        inputs.dir(officeOxideCrateDir.dir("src"))
        inputs.files(
            officeOxideCrateDir.file("Cargo.toml"),
            officeOxideCrateDir.file("Cargo.lock"),
            officeOxideCrateDir.file("rust-toolchain.toml"),
        )
        outputs.dir(officeOxideCrateDir.dir("target/$cargoTriple/release"))

        // Environment variables are not part of an Exec task's up-to-date check, so
        // fold the linker and the remapped registry prefix into the cache key.
        val cargoRustflags = buildList {
            add("--remap-path-prefix=${resolveCargoHome()}/registry=/cargo/registry")
            if (windows) add("-Clink-arg=--target=${abiToNdkClang(abi).removeSuffix("-clang")}")
        }.joinToString("\u001f")
        inputs.property("androidNdkVersion", androidNdkVersion)
        inputs.property("cargoTargetLinker", ndk?.second?.absolutePath.orEmpty())
        inputs.property("cargoEncodedRustflags", cargoRustflags)

        commandLine(
            cargo ?: "cargo",
            "build",
            "--locked",
            "--release",
            "--lib",
            "--target", cargoTriple,
            // Keep the artifact out of Gradle's way; the Sync task below
            // copies only what gets packaged.
            "--target-dir", "${officeOxideCrateDir.asFile}/target",
        )
        if (ndk == null) {
            // Keep IDE sync and non-native tasks usable, but never link with host cc.
            doFirst { throw GradleException(missingLinker) }
        } else {
            val (sourceProperties, linker) = ndk
            inputs.file(sourceProperties).withPathSensitivity(PathSensitivity.NONE)
            environment(
                "CARGO_TARGET_${cargoTriple.uppercase().replace('-', '_')}_LINKER",
                linker.absolutePath,
            )
        }
        // Cargo compiles every dependency's panic locations into the cdylib as
        // absolute paths into the registry (141 of them for this dependency graph),
        // so two machines with different CARGO_HOME (/root vs /home/vagrant) link
        // byte-different .so files and F-Droid's "compare with the published
        // binary" step fails. Remap that prefix to a fixed path so a given commit
        // produces identical binaries anywhere.
        environment("CARGO_ENCODED_RUSTFLAGS", cargoRustflags)
    }

    return tasks.register<Sync>("stageOfficeOxide${label}JniLibs") {
        group = "build"
        description = "Stages liboffice_oxide_bridge.so for $abi into the packaged jniLibs."
        onlyIf("Rust toolchain (cargo) is installed") { cargo != null }
        dependsOn(cargoBuild)
        from(officeOxideCrateDir.file("target/$cargoTriple/release/liboffice_oxide_bridge.so"))
        into(officeOxideJniLibsDir.map { it.dir(abi) })
    }
}

/** NDK clang wrapper name for an ABI. */
fun abiToNdkClang(abi: String): String = when (abi) {
    "arm64-v8a" -> "aarch64-linux-android26-clang"
    "armeabi-v7a" -> "armv7a-linux-androideabi26-clang"
    "x86" -> "i686-linux-android26-clang"
    "x86_64" -> "x86_64-linux-android26-clang"
    else -> throw GradleException("No NDK clang wrapper known for ABI '$abi'")
}

/** NDK prebuilt directory name for this host OS. */
fun hostNdkPrebuilt(): String = if (System.getProperty("os.name").startsWith("Mac", ignoreCase = true)) {
    "darwin-x86_64"
} else if (File.separatorChar == '\\') {
    "windows-x86_64"
} else {
    "linux-x86_64"
}

/** Return the revision file and linker for the NDK pinned by the Android plugin.
 * Prefer its side-by-side installation. Standalone paths must prove the same revision.
 */
fun resolveOfficeNdk(abi: String): Pair<File, File>? {
    val sdkDir = localProperties.getProperty("sdk.dir")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: File(System.getProperty("user.home"), "Library/Android/sdk").absolutePath
    val roots = buildList {
        add(File(sdkDir, "ndk/$androidNdkVersion"))
        localProperties.getProperty("ndk.dir")?.takeIf(String::isNotBlank)?.let { add(File(it)) }
        for (key in listOf("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "NDK_HOME", "NDK_ROOT")) {
            System.getenv(key)?.takeIf(String::isNotBlank)?.let { add(File(it)) }
        }
    }
    val host = hostNdkPrebuilt()
    val name = if (host == "windows-x86_64") "clang.exe" else abiToNdkClang(abi)
    for (root in roots.distinct()) {
        val source = File(root, "source.properties")
        val linker = File(root, "toolchains/llvm/prebuilt/$host/bin/$name")
        if (!source.isFile || !linker.isFile || !linker.canExecute()) continue
        val revision = runCatching {
            val metadata = Properties()
            source.inputStream().use { metadata.load(it) }
            metadata.getProperty("Pkg.Revision")?.trim()
        }.getOrNull()
        if (revision == androidNdkVersion) return source to linker
    }
    return null
}

android {
    sourceSets {
        getByName("main") {
            // Cargo output staged by the stageOfficeOxide*JniLibs tasks.
            // `srcDir` is deprecated in AGP 9; `directories` is its replacement.
            jniLibs.directories.add(officeOxideJniLibsDir.get().asFile.absolutePath)
        }
    }
}

val officeOxideStagingTasks = officeOxideAbis.map { (abi, triple) ->
    registerOfficeOxideLibrary(abi, triple)
}

// Every variant's native build links the Rust .so, and every merge has to see the
// staged copy in jniLibs before packaging.
tasks.matching { it.name.startsWith("buildCMake") }.configureEach {
    dependsOn(officeOxideStagingTasks)
}
// CMakeLists.txt hard-fails when the .so is absent, so the per-ABI configure step
// must run after cargo produced it. Ordering it against buildCMake alone is not
// enough: configure* is an input of buildCMake*, so the two can be scheduled in
// either order (and in parallel), which broke clean builds with
// "Missing liboffice_oxide_bridge.so for <abi>".
tasks.matching { it.name.startsWith("configureCMake") }.configureEach {
    dependsOn(officeOxideStagingTasks)
}
// Both consumers of the staged jniLibs: merge*NativeLibs (packaging) and
// merge*JniLibFolders (source-set merging). Without the explicit dependsOn,
// Gradle fails validation with an "implicit dependency" error.
tasks.matching {
    it.name.startsWith("merge") &&
        (it.name.endsWith("NativeLibs") || it.name.contains("JniLibFolders"))
}.configureEach {
    dependsOn(officeOxideStagingTasks)
}

// One task to warm every ABI, mirroring the message CMake prints when the .so is
// missing. `./gradlew :app:buildOfficeOxideLibraries` is the documented entry point.
tasks.register("buildOfficeOxideLibraries") {
    group = "build"
    description = "Builds the office_oxide Rust bridge for every shipped Android ABI."
    dependsOn(officeOxideStagingTasks)
}

kover {
    reports {
        filters {
            excludes {
                classes(
                    "*.BuildConfig",
                    "*.ComposableSingletons*",
                    "*_Impl",
                    "*Database_Impl",
                    "*Dao_Impl"
                )
            }
        }
    }
}
//noinspection UseTomlInstead
dependencies {
    implementation(project(":compose-content"))
    implementation(project(":heurisplit"))
    implementation(project(":cloud-library"))

    implementation(project(":shared"))

    implementation(libs.androidx.core.ktx)
    // Installs the bundled baseline profile on first run and lets Play/cloud profiles
    // refresh it without waiting for an app update.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    val composeBom = "androidx.compose:compose-bom:" + providers.gradleProperty("bom").get()
    implementation(platform(composeBom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material3.window.size)
    implementation(libs.androidx.credentials)

    androidTestImplementation(libs.jsch)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(composeBom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation(libs.androidx.espresso.web)
    androidTestImplementation(libs.truth)
    androidTestImplementation(libs.androidx.navigation.testing)
    androidTestImplementation(libs.mockk.android) {
        exclude(group = "org.junit.jupiter")
    }
    androidTestImplementation(libs.kotlinx.coroutines.test)

    debugImplementation(libs.androidx.ui.test.manifest)
    implementation(libs.zxing)
    add("testDebugImplementation", libs.jsch)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)

    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.appcompat)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation("androidx.compose.material3.adaptive:adaptive")

    implementation(libs.jsoup)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.serialization.protobuf)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.network.cache.control)
    implementation(libs.coil.svg)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)

    implementation(libs.androidx.work.runtime.ktx)
    implementation("androidx.compose.runtime:runtime-livedata")

    implementation("org.slf4j:slf4j-android:1.7.36")

    implementation(libs.commonmark)

    implementation("com.jakewharton.timber:timber:5.0.1")

    implementation(libs.libarchive)

    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.room.paging)

    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.browser)

    implementation(libs.pdfium)
    implementation(libs.mammoth)

    implementation(libs.material.kolor)

    debugImplementation(libs.litert.runtime)
    debugImplementation(libs.litert.support)
    debugImplementation(libs.litert.gpu.runtime)
    debugImplementation(libs.litert.gpu.api)

    implementation("androidx.core:core-splashscreen:1.2.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.truth)
    testImplementation(libs.mockk.android)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("org.json:json:20261213")
    testImplementation(libs.robolectric)
    testImplementation("org.slf4j:slf4j-nop:2.0.20")
}

spotless {
    kotlin {
        target("src/main/kotlin/**/*.kt")
        licenseHeaderFile(rootProject.file("gradle/spotless/copyright.kt"))
    }
    cpp {
        target("src/main/cpp/mobi_jni_bridge.c", "src/main/cpp/Woff2Converter.cpp")
        licenseHeaderFile(rootProject.file("gradle/spotless/copyright.kt"))
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("fastRelease")) { variant ->
        variant.enable = variant.flavorName == "oss"
    }

    onVariants { variant ->
        if (variant.buildType != "debug") {
            variant.externalNativeBuild?.abiFilters?.set(setOf("arm64-v8a", "armeabi-v7a"))
            variant.packaging.jniLibs.excludes.addAll(
                setOf("**/x86/**", "**/x86_64/**")
            )
        }
    }
}
