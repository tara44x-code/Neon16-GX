pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // LibretroDroid (libretro frontend used to run the Snes9x / FCEUmm / Genesis Plus GX cores)
        maven("https://jitpack.io")
    }
}
rootProject.name = "Neon16-GX"
include(":app")
