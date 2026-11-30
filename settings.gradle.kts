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
rootProject.name = "bold-keys"
include(":app")
if (providers.gradleProperty("playFeatureDelivery").orElse("false").get().toBooleanStrict()) {
    include(":parakeet_runtime")
}
