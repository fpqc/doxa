import java.io.File

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kover) apply false
}

val test = tasks.register("test") {
    group = "verification"
    description = "Runs available unit tests for the included projects."
}

val verifyCodebaseArchitecture = tasks.register("verifyCodebaseArchitecture") {
    group = "verification"
    description = "Enforces production Kotlin size ratchets, source-set direction, and retired dumping grounds."

    val productionSources = files(
        fileTree("third_party/heurisplit/src/main/kotlin") { include("**/*.kt") },
        fileTree("app/src/main/kotlin") { include("**/*.kt") },
        fileTree("shared/src/commonMain/kotlin") { include("**/*.kt") },
        fileTree("shared/src/mobileMain/kotlin") { include("**/*.kt") },
        fileTree("shared/src/readerJvmMain/kotlin") { include("**/*.kt") },
        fileTree("shared/src/androidMain/kotlin") { include("**/*.kt") },
        fileTree("shared/src/iosMain/kotlin") { include("**/*.kt") },
    )
    inputs.files(productionSources)
    val repositoryRootPath = rootDir.absolutePath

    doLast {
        val defaultMaximumLines = 1_500
        // Per-file ceilings at the CI rollout. Lower them as files shrink.
        // Keep the 1,500-line default for new files and enforce import rules everywhere.
        val ratchetedExceptions = mapOf(
            "app/src/main/kotlin/pdf/PdfViewerScreen.kt" to 12_973,
            "app/src/main/kotlin/MainViewModel.kt" to 10_608,
            "shared/src/iosMain/kotlin/shared/ios/ReaderIosApp.kt" to 10_638,
            "app/src/main/kotlin/epubreader/EpubReaderScreen.kt" to 5_309,
            "shared/src/mobileMain/kotlin/shared/ui/SharedMobilePdfReaderScreen.kt" to 7_097,
            "shared/src/mobileMain/kotlin/shared/ui/SharedMobileEpubReader.kt" to 4_832,
            "app/src/main/kotlin/pdf/PdfPageComposable.kt" to 4_736,
            "app/src/main/kotlin/CloudFolderSyncWorker.kt" to 4_505,
            "app/src/main/kotlin/pdf/PdfVerticalReader.kt" to 3_798,
            "app/src/main/kotlin/paginatedreader/NativeVerticalReaderScreen.kt" to 3_504,
            "app/src/main/kotlin/paginatedreader/PaginatedReaderContent.kt" to 3_444,
            "shared/src/mobileMain/kotlin/shared/ui/SharedMobilePdfRendering.kt" to 3_425,
            "shared/src/mobileMain/kotlin/shared/ui/SharedMobileEpubChrome.kt" to 3_291,
            "app/src/main/kotlin/tts/TtsPlaybackManager.kt" to 3_272,
            "shared/src/mobileMain/kotlin/shared/ui/SharedMobileLibraryScreens.kt" to 3_114,
            "shared/src/mobileMain/kotlin/shared/ui/SharedMobileAudiobooksUi.kt" to 2_841,
            "shared/src/commonMain/kotlin/shared/pdf/SharedPdfRichText.kt" to 2_702,
            "app/src/main/kotlin/paginatedreader/Paginator.kt" to 2_399,
            "shared/src/iosMain/kotlin/shared/ios/IosEpubArchive.kt" to 2_398,
            "shared/src/commonMain/kotlin/shared/reader/SharedMeasuredEpubPaginator.kt" to 2_369,
            "shared/src/commonMain/kotlin/shared/reader/ReaderHtmlAnnotationScript.kt" to 2_301,
            "app/src/main/kotlin/epubreader/EpubReaderControls.kt" to 2_231,
            "app/src/main/kotlin/paginatedreader/BookPaginator.kt" to 2_141,
            "shared/src/iosMain/kotlin/shared/ios/IosBookTtsListening.kt" to 2_200,
            "shared/src/commonMain/kotlin/paginatedreader/CssParser.kt" to 2_195,
            "shared/src/commonMain/kotlin/shared/ui/SharedPdfAnnotationUi.kt" to 2_195,
            "app/src/main/kotlin/paginatedreader/PaginatedReaderSelection.kt" to 2_138,
            "shared/src/commonMain/kotlin/shared/reader/SharedEpubSemanticBlocks.kt" to 2_007,
            "shared/src/iosMain/kotlin/shared/ui/IosSharedMobileCloudTts.ios.kt" to 1_995,
            "shared/src/commonMain/kotlin/shared/CloudFolderSync.kt" to 1_944,
            "shared/src/readerJvmMain/kotlin/shared/reader/SharedJvmBookLoader.kt" to 1_938,
            "shared/src/mobileMain/kotlin/shared/ui/SharedMobileLibraryComponents.kt" to 1_923,
            "app/src/main/kotlin/pdf/PdfPageRendering.kt" to 1_901,
            "shared/src/readerJvmMain/kotlin/paginatedreader/HtmlParser.kt" to 1_881,
            "app/src/main/kotlin/AudiobooksUi.kt" to 1_865,
            "shared/src/iosMain/kotlin/shared/ui/SharedMobileEpubPlatform.ios.kt" to 1_855,
            "app/src/main/kotlin/tts/TtsService.kt" to 1_817,
            "shared/src/commonMain/kotlin/shared/ui/NonReaderScreens.kt" to 1_758,
            "app/src/main/kotlin/epub/SingleFileImporter.kt" to 1_735,
            "shared/src/commonMain/kotlin/shared/ReaderExtrasModels.kt" to 1_698,
            "shared/src/commonMain/kotlin/androidx/compose/material/icons/filled/FilledIcons.kt" to 1_620,
            "shared/src/commonMain/kotlin/shared/reader/ReaderHtmlNavigationScript.kt" to 1_617,
            "app/src/main/kotlin/data/LocalSyncUtils.kt" to 1_587,
            "shared/src/iosMain/kotlin/shared/ios/IosOpdsRepository.kt" to 1_549,
            "shared/src/commonMain/kotlin/shared/ui/SharedNativeVerticalRendering.kt" to 1_531,
            "shared/src/commonMain/kotlin/shared/ui/ReaderWorkspaceShell.kt" to 1_505,
        )
        val retiredDumpingGrounds = setOf("Common.kt")
        val forbiddenPortableImport = Regex("(?m)^import\\s+(android|java|javax)\\.")
        val forbiddenAndroidDependency = Regex("(?m)^import\\s+io\\.github\\.fpqc\\.doxa\\.(shared\\.ios|desktop)(\\.|$)")
        val violations = mutableListOf<String>()

        inputs.files.files.sortedBy { it.path }.forEach { source ->
            val relativePath = source.relativeTo(File(repositoryRootPath)).invariantSeparatorsPath
            val lineCount = source.useLines { it.count() }
            val maximumLines = ratchetedExceptions[relativePath] ?: defaultMaximumLines
            if (lineCount > maximumLines) {
                violations += "$relativePath has $lineCount lines; maximum is $maximumLines"
            }
            if (source.name in retiredDumpingGrounds) {
                violations += "$relativePath revives retired dumping ground ${source.name}"
            }

            val content = source.readText()
            if (relativePath.startsWith("app/src/main/kotlin/epub/stream/")) {
                val allowed = listOf("kotlin.", "java.text.", "java.util.", "io.github.fpqc.doxa.epub.stream.")
                val forbiddenTypes = Regex("""\b(?:androidx?\.|org\.jetbrains\.compose\.|io\.github\.fpqc\.doxa\.(?:paginatedreader|epubreader|shared\.ui)\.|[\w]*(?:Paginator|Viewport|Layout|Constraints|Density|PageCount)[\w]*\b)""")
                if (forbiddenTypes.containsMatchIn(content)) {
                    violations += "$relativePath references a layout or viewport type in the logical source map"
                }
                val imports = content.lineSequence().map { it.trim() }.filter { it.startsWith("import ") }
                for (line in imports) {
                    val name = line.removePrefix("import ").substringBefore(" as ")
                    if (name != "io.github.fpqc.doxa.epub.SourcePoint" &&
                        name != "io.github.fpqc.heurisplit.Heurisplit" && allowed.none { name.startsWith(it) }) {
                        violations += "$relativePath cannot depend on $name in the logical source map"
                    }
                }
            }
            val isPortableSharedSource = relativePath.startsWith("shared/src/commonMain/") ||
                relativePath.startsWith("shared/src/mobileMain/")
            if (isPortableSharedSource && forbiddenPortableImport.containsMatchIn(content)) {
                violations += "$relativePath imports an Android/JVM API from a portable source set"
            }
            if (relativePath.startsWith("app/src/main/") && forbiddenAndroidDependency.containsMatchIn(content)) {
                violations += "$relativePath imports an iOS/desktop implementation into Android"
            }
        }

        check(violations.isEmpty()) {
            "Codebase architecture verification failed:\n${violations.joinToString("\n") { "- $it" }}"
        }
    }
}

val check = tasks.register("check") {
    group = "verification"
    description = "Runs codebase architecture gates and project verification tasks."
    dependsOn("verifyCodebaseArchitecture")
}

subprojects {
    val rootTest = rootProject.tasks.named("test")
    val rootArchitectureCheck = rootProject.tasks.named("verifyCodebaseArchitecture")
    tasks.matching {
        it.name == "allTests" ||
            it.name == "desktopTest" ||
            it.name.endsWith("DebugUnitTest")
    }.configureEach {
        rootTest.configure {
            dependsOn(this@configureEach)
        }
    }
    tasks.withType<Test>().configureEach {
        maxHeapSize = "4g"
    }
    tasks.matching { it.name == "check" }.configureEach {
        dependsOn(rootArchitectureCheck)
    }
}
