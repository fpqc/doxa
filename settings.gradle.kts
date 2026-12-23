pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
        maven("https://jogamp.org/deployment/maven")
        maven("https://jitpack.io")
    }
}

rootProject.name = "Reader"

include(":shared")
if (providers.gradleProperty("desktopOnly").orNull.toBoolean()) {
    include(":desktopApp")
} else {
    include(":compose-content")
    val renderer = file("third_party/compose-content/renderer").takeIf { it.isDirectory }
        ?: file("../compose-content/renderer")
    require(renderer.resolve("build.gradle.kts").isFile) {
        "Check out fpqc/compose-content alongside Doxa. See README.md for the tested revision."
    }
    project(":compose-content").projectDir = renderer
    include(":app", ":heurisplit", ":cloud-library")
    project(":heurisplit").projectDir = file("third_party/heurisplit")
}
