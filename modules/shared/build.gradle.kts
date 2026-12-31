import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.gradle.api.plugins.ExtensionAware

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

compose.resources {
    publicResClass = false
    packageOfResClass = "io.github.fpqc.doxa.shared.generated.resources"
    generateResClass = always
}

val rollingPageGenerator = layout.projectDirectory.file("src/buildTools/java/GenerateRollingPageSamples.java")
val rollingPageSources = layout.buildDirectory.dir("generated/rollingPageSamples/kotlin")
val generateRollingPageSamples = tasks.register<JavaExec>("generateRollingPageSamples") {
    description = "Generates the reader's rolling curl samples from its fitted model."
    javaLauncher.set(project.extensions.getByType<JavaToolchainService>().launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
    })
    inputs.file(rollingPageGenerator).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(rollingPageSources)
    mainClass.set(rollingPageGenerator.asFile.absolutePath)
    args(rollingPageSources.get().asFile.absolutePath)
}

apply(plugin = "com.android.kotlin.multiplatform.library")

kotlin {
    (this as ExtensionAware).extensions.configure<KotlinMultiplatformAndroidLibraryTarget>("android") {
        namespace = "io.github.fpqc.doxa.shared"
        compileSdk {
            version = release(37) { minorApiLevel = providers.gradleProperty("composeSdkMinor").get().toInt() }
        }
        minSdk {
            version = release(35)
        }
        androidResources {
            enable = true
        }
        withHostTest {
            isReturnDefaultValues = true
        }
    }
    jvmToolchain(21)

    sourceSets {
        val commonMain = getByName("commonMain")
        commonMain.kotlin.srcDir(generateRollingPageSamples)

        val mobileMain = create("mobileMain") {
            dependsOn(commonMain)
        }
        val readerJvmMain = create("readerJvmMain") {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.jsoup)
                // Charset detection for legacy "ANSI" text files (GBK, Big5,
                // Shift-JIS, EUC-KR, windows-125x).
                implementation(libs.chardet)
            }
        }
        val androidMain = getByName("androidMain") {
            dependencies {
                implementation(libs.androidx.core.ktx)
                implementation(libs.coil.core)
                implementation(libs.coil.svg)
                implementation(libs.pdfium)
            }
        }
        androidMain.dependsOn(mobileMain)
        androidMain.dependsOn(readerJvmMain)
        val mobileTest = create("mobileTest") {
            dependsOn(commonTest.get())
            dependencies {
                implementation(kotlin("test"))
            }
        }
        getByName("androidHostTest").dependsOn(mobileTest)

        commonMain.dependencies {
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3.multiplatform)
            implementation(libs.compose.ui)
            implementation(libs.compose.resources)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.serialization.protobuf)
            implementation(libs.material.kolor)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

val verifyPortableSharedSources = tasks.register("verifyPortableSharedSources") {
    group = "verification"
    description = "Rejects platform APIs from portable shared source sets."
    val portableSources = files(
        fileTree("src/commonMain/kotlin") { include("**/*.kt") },
        fileTree("src/mobileMain/kotlin") { include("**/*.kt") },
    )
    inputs.files(portableSources)
    doLast {
        val forbiddenImport = Regex("(?m)^import\\s+(android|java|javax)\\.")
        val violations = inputs.files.files
            .filter { forbiddenImport.containsMatchIn(it.readText()) }
            .map { it.path }
            .sorted()
        check(violations.isEmpty()) {
            "Portable shared sources must use expect/actual or platform ports; forbidden imports: ${violations.joinToString()}"
        }
    }
}

tasks.matching { it.name == "check" }.configureEach {
    dependsOn(verifyPortableSharedSources)
}
