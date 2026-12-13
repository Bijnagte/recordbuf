// The recordbuf Gradle plugin, built from this repository (gradle-plugin/), so the sample applies it by
// id with no release. A user's own project would resolve the released plugin instead. This block must
// be first in the file.
pluginManagement {
    includeBuild("../../gradle-plugin")
}

rootProject.name = "petstore-micronaut"

// Substitute the recordbuf modules with the ones in this repository, so the sample always builds
// against the current generator and runtime: the plugin's default recordbufGenerator dependency and
// the recordbuf libraries resolve to the projects here. A user's own project would not need this
// block: it would depend on the released io.github.bijnagte.recordbuf artifacts instead.
includeBuild("../..") {
    name = "recordbuf-root"
}

// The scenario suite shared by every sample is test source, not a build. It is a project here only
// so Spotless can format it (see build.gradle.kts); the sample compiles its directories itself.
include("scenarios")
project(":scenarios").projectDir = file("../scenarios")
