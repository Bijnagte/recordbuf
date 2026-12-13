import java.util.zip.ZipFile

plugins {
    java
    id("io.github.bijnagte.recordbuf")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

// The pins below mirror gradle/libs.versions.toml of the repository root; the smoke build is a standalone
// adopter-style project, so it does not use the catalog.
dependencies {
    // The generated records call into the runtime; JSON and Avro are default-on bindings, so their support
    // libraries must be on the compile classpath too. The GraphQL wiring needs the graphql module.
    implementation("io.github.bijnagte.recordbuf:recordbuf-runtime")
    implementation("io.github.bijnagte.recordbuf:recordbuf-json")
    implementation("io.github.bijnagte.recordbuf:recordbuf-avro")
    implementation("io.github.bijnagte.recordbuf:recordbuf-graphql")
    implementation("org.jspecify:jspecify:1.0.1")
    implementation("com.google.protobuf:protobuf-java:4.36.2")
}

recordbuf {
    graphql = true
    // The protobuf-java reference classes keep the proto's package; the records go into its .rec sibling.
    packageSuffix = ".rec"
    sourceSets {
        named("main") {
            protobufJava = true
        }
    }
}

// Asserts what the plugin put into the jar: a generated record, the options message the records' descriptors
// import, and the GraphQL schema. Plain JVM code (java.util.zip) so it behaves the same on every OS.
val verifySmoke =
    tasks.register("verifySmoke") {
        group = "verification"
        description = "Checks that the jar holds the generated record, RecordbufOptions and the .graphqls."
        val jarFile = tasks.named<Jar>("jar").flatMap { it.archiveFile }
        inputs.file(jarFile)
        doLast {
            val entries =
                ZipFile(jarFile.get().asFile).use { zip ->
                    zip.entries().asSequence().map { it.name }.toList()
                }
            val expected =
                listOf(
                    "smoke/v1/rec/Greeting.class",
                    "recordbuf/RecordbufOptions.class",
                )
            val missing = expected.filter { it !in entries }.toMutableList()
            if (entries.none { it.endsWith(".graphqls") }) {
                missing.add("*.graphqls")
            }
            if (missing.isNotEmpty()) {
                throw GradleException("The smoke jar is missing $missing; it holds: $entries")
            }
        }
    }

tasks.named("check") {
    dependsOn(verifySmoke)
}
