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
    include(":content-compose")
    val renderer = file("third_party/content-compose/renderer").takeIf { it.isDirectory }
        ?: file("../content-compose/renderer")
    require(renderer.resolve("build.gradle.kts").isFile) {
        "Check out fpqc/content-compose alongside Doxa. See README.md for the tested revision."
    }
    project(":content-compose").projectDir = renderer
    include(":app", ":heurisplit", ":cloud-library")
    project(":heurisplit").projectDir = file("third_party/heurisplit")
}
