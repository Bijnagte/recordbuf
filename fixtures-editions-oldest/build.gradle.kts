// The codec of editions files on the oldest protobuf-java the runtime supports. That version has no
// protoc that reads editions, so the other fixture modules leave them out under -Pcompat=oldest. Here the
// current protoc and generator write codec-only records, which compile and run on the old version. Never
// published.
plugins {
    java
    id("io.github.bijnagte.recordbuf")
}

repositories { mavenCentral() }

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

// The editions files, and the one proto3 file they use types of.
val protos =
    tasks.register<Sync>("collectProtos") {
        from("../fixtures/src/main/proto-editions")
        from("../fixtures/src/main/proto") { include("unrecognized_enums.proto") }
        into(layout.buildDirectory.dir("protos"))
    }

recordbuf {
    grpc = false
    option("avro=off")
    sourceSets {
        named("main") {
            srcDir(protos)
            packageSuffix = ".rec"
        }
    }
}

// The records here are generated and compiled again by the modules with every gate.
tasks.withType<Checkstyle>().configureEach { enabled = false }

configurations.matching { it.name.endsWith("Classpath") && !it.name.startsWith("recordbuf") }.configureEach {
    resolutionStrategy.force("com.google.protobuf:protobuf-java:${libs.versions.oldest.protobuf.get()}")
}

dependencies {
    recordbufGenerator(project(":recordbuf-generator"))
    implementation(project(":recordbuf-runtime"))
    implementation(project(":recordbuf-json"))
    implementation(libs.jspecify)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test { useJUnitPlatform() }
