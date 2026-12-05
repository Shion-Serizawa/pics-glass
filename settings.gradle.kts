pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Sabera App SDK（認証不要）
        maven("https://sdk.sabera.glass/maven")
    }
}

rootProject.name = "pics-glass"
include(":app")
