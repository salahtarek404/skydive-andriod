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
    }
}

rootProject.name = "skydive-android"

include(":app")
include(":agent")
include(":core:model")
include(":core:commands")
include(":core:safety")
include(":backend:official")
include(":device:accessibility")
include(":device:voice")
include(":proxy")
