pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The root-shell library (libsu) is published here.
        maven("https://jitpack.io")
    }
}
rootProject.name = "HermesSU"
include(":app")
