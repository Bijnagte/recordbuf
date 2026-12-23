// :recordbuf-bom -- the recordbuf bill of materials (a Gradle/Maven platform, no code).
//
// Import it once and the recordbuf modules and the third-party libraries they share can be declared
// without versions, so every jar in a project resolves to the same version:
//
//   implementation(platform("io.github.bijnagte.recordbuf:recordbuf-bom:<version>"))
//   implementation("io.github.bijnagte.recordbuf:recordbuf-runtime")
//
// The constraints are the release's own versions: the recordbuf modules at the co-released version,
// and the third-party versions this build is tested against (catalog pins). Nothing here adds a
// runtime dependency; it only fixes versions for whatever a consumer already depends on.
plugins {
    `java-platform`
}

dependencies {
    constraints {
        // Every published recordbuf module, co-versioned with this BOM. The generator is the thin jar; its fat jar and jlink zips ship only as GitHub release assets.
        api(project(":recordbuf-runtime"))
        api(project(":recordbuf-json"))
        api(project(":recordbuf-avro"))
        api(project(":recordbuf-graphql"))
        api(project(":recordbuf-grpc"))
        api(project(":recordbuf-options"))
        api(project(":recordbuf-codegen"))
        api(project(":recordbuf-generator"))

        // Libraries the recordbuf modules depend on at compile or run time.
        api(libs.protobuf)
        api(libs.jakarta.validation.api)
        api(libs.jspecify)
        api(libs.jackson.databind)
        api(libs.jackson.core)
        // Aligned to 2.22, not the catalog's 2.21 pin: see `jackson-annotations-aligned` in libs.versions.toml.
        api(libs.jackson.annotations.aligned)
        api(libs.avro)
        // Raised past advisories in the versions Avro brings. Maven sees them only here.
        api(libs.jackson2.core)
        api(libs.jackson2.databind)
        api(libs.graphql.java)
        api(libs.federation.graphql.java.support)
        api(libs.grpc.api)
        api(libs.grpc.stub)
        api(libs.grpc.protobuf)
    }
}
