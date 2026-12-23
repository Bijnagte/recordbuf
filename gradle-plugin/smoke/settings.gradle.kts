// A minimal adopter-style build that applies the recordbuf Gradle plugin from this repository and runs the
// real generator (U8): the proof that the plugin works end to end, including on Windows. It is a separate
// build, not part of gradle-plugin's own build, so run it as `./gradlew -p gradle-plugin/smoke check`
// from the repository root. This block must be first in the file.
pluginManagement {
    includeBuild("..")
}

rootProject.name = "recordbuf-smoke"

// Substitute the recordbuf modules (runtime, json, avro, graphql, and the plugin's default generator
// dependency) with the ones in this repository. A user's own project would depend on the released
// io.github.bijnagte.recordbuf artifacts instead.
includeBuild("../..") {
    name = "recordbuf-root"
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    // The repository root's pins, so a version bump reaches this build too.
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
        }
    }
}
