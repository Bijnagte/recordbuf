// The recordbuf Gradle plugin, an included build of the repository root (KTD5): the root settings
// add it with `pluginManagement { includeBuild("gradle-plugin") }`, so fixtures and benchmarks apply
// the plugin by id with no release. It is also a standalone build (`./gradlew -p gradle-plugin check`).
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "recordbuf-gradle-plugin"

// One version catalog for the whole repository: share the root's pins instead of keeping a copy.
dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
