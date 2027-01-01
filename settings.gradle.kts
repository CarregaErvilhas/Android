pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "ocarroeletrico-android"

include(
    ":core:common",
    ":core:voltaria",
    ":core:network",
    ":core:pricing",
    ":core:oop",
    ":ui-kit",
    ":apps:carro",
    ":apps:cabosolto",
    ":apps:renovaveis",
)
