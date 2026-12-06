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
        maven("https://download.linphone.org/releases/maven_repository")
        maven("https://download.linphone.org/maven_repository")
    }
}

rootProject.name = "BsnlVoipDialer"
include(":app")
