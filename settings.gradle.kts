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
    }
}

rootProject.name = "Reader"
rootProject.buildFileName = "gradle/root.gradle.kts"

include(":shared")
project(":shared").projectDir = file("modules/shared")
if (providers.gradleProperty("desktopOnly").orNull.toBoolean()) {
    include(":desktopApp")
    project(":desktopApp").projectDir = file("modules/desktopApp")
} else {
    include(":compose-content")
    val renderer = file("third_party/compose-content/renderer").takeIf { it.isDirectory }
        ?: file("../compose-content/renderer")
    require(renderer.resolve("build.gradle.kts").isFile) {
        "Check out fpqc/compose-content alongside Doxa. See README.md for the tested revision."
    }
    project(":compose-content").projectDir = renderer
    include(":app", ":heurisplit", ":cloud-library")
    project(":cloud-library").projectDir = file("modules/cloud-library")
    project(":heurisplit").projectDir = file("modules/heurisplit")
}
