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
rootProject.name = "EasyDashcam"
include(":app")

// The Goke camera uses a separate protocol and needs locally built JNI libraries.
if (providers.gradleProperty("goke").isPresent) {
    include(":goke")
}
