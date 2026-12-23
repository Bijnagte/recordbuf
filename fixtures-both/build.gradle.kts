import java.math.BigDecimal
import net.ltgt.gradle.errorprone.errorprone

// The both fixture module: the fixtures' protos generated with proto_mode=both (records, the
// recordbuf codec, protobuf-java reference classes and the Interop adapter) and avro_mode=direct
// (Avro wrappers), and the shared golden framework and case sources compiled against that output.
// The shared golden matrix runs here with every format applicable, including proto3 JSON through
// Interop; this module's seedGoldens writes the missing goldens (missing only) that the
// run-wide modes newly make applicable. Nothing is copied: the protos, the sources and the
// goldens are read from fixtures/. Never published.

plugins {
    `java-library`
    alias(libs.plugins.gradle.errorprone)
    id("io.github.bijnagte.recordbuf")
    jacoco
}

// The protos of editions files and their tests, left out when -Pcompat selects a protoc that cannot read them.
val withEditions = !extra.has("withoutEditions")

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

recordbuf {
    graphql = true
    jsonSchema = true
    nativeImage = true
    avroMode = "direct"
    sourceSets {
        named("main") {
            srcDir("../fixtures/src/main/proto")
            if (withEditions) srcDir("../fixtures/src/main/proto-editions")
            packageSuffix = ".rec"
            // Proto both for main: records, codec, protobuf-java reference and Interop adapter.
            // The test source set stays direct: its protos bake *.rec into java_package.
            protoMode = "both"
        }
        named("test") {
            srcDir("../fixtures/src/test/proto")
        }
    }
}

dependencies {
    recordbufGenerator(project(":recordbuf-generator"))
    implementation(project(":recordbuf-runtime"))
    implementation(project(":recordbuf-avro"))
    implementation(project(":recordbuf-json"))
    implementation(project(":recordbuf-graphql"))
    implementation(project(":recordbuf-grpc"))
    implementation(libs.jspecify)
    implementation(libs.ulid.creator)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.grpc.inprocess)
    testImplementation(libs.grpc.services)
    // The proto3-JSON format compiles against JsonFormat; it reports not applicable here
    // because no reference classes are generated.
    testImplementation(libs.protobuf.java.util)
    testImplementation(libs.federation.graphql.java.support)
    testImplementation(libs.json.schema.validator)
    testImplementation(libs.hibernate.validator)
    testRuntimeOnly(libs.expressly)
    testRuntimeOnly(libs.junit.platform.launcher)
    // SLF4J for the golden seeder's report (GoldenSeeder.main logs through it), as in native.
    testImplementation(libs.slf4j.api)
    testRuntimeOnly(libs.slf4j.simple)

    errorprone(libs.nullaway)
    errorprone(libs.error.prone.core)
}

sourceSets {
    main {
        java {
            // The hand-written types the generated records name (java_annotations and java_interface
            // options); the fixtures' main Java is only these.
            srcDir("../fixtures/src/main/java")
        }
    }
    test {
        java {
            // The shared test sources, compiled here against the both output.
            srcDir("../fixtures/src/test/java")
            if (withEditions) srcDir("../fixtures/src/test/java-editions")
            // The binary conformance mirror, compiled here against the codec (proto_mode=both)
            // so the codec's parse strictness is exercised, not only the Interop path in native.
            srcDir("../fixtures-native/src/test/java/bijnagte/recordbuf/fixture/conformance")
            // The codec tests of generated merging and naming: both mode has the codec too.
            srcDir("../fixtures-direct/src/test/java/bijnagte/recordbuf/fixture/all")
        }
        resources {
            // The goldens, read where they are committed.
            // No include filter: the recordbuf plugin adds its generated resources (native-image
            // metadata, schemas) to this set, and they must reach the classpath too.
            srcDir("../fixtures/src/test/resources")
            if (withEditions) srcDir("../fixtures/src/test/resources-editions")
        }
    }
}
// Spotless and Checkstyle scope each module's own src/; the shared tree is a non-module now,
// so include it explicitly here (and in fixtures-native).
extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
    java {
        target("../fixtures/src/**/*.java", "src/**/*.java")
    }
}
tasks.named<org.gradle.api.plugins.quality.Checkstyle>("checkstyleMain") {
    source(
        project.fileTree(
            mapOf(
                "dir" to project.projectDir,
                "include" to
                    arrayOf(
                        "../fixtures/src/main/**/*.java",
                        "build/generated/sources/recordbuf/main/java/**/*.java",
                    ),
            ),
        ),
    )
}
tasks.named<org.gradle.api.plugins.quality.Checkstyle>("checkstyleTest") {
    source(
        project.fileTree(
            mapOf(
                "dir" to project.projectDir,
                "include" to
                    arrayOf(
                        "../fixtures/src/test/**/*.java",
                        "src/test/**/*.java",
                        "build/generated/sources/recordbuf/test/java/**/*.java",
                    ),
            ),
        ),
    )
}

// The curated advisory Error Prone checks the fixtures and the other Error Prone modules promote to
// error (see fixtures/build.gradle); each error(...) both enables the check and makes it
// build-failing under -Werror.
val curatedErrorProneChecks =
    listOf(
        "ConstantField",
        "FieldCanBeFinal",
        "FieldCanBeLocal",
        "FieldCanBeStatic",
        "MethodCanBeStatic",
        "MissingBraces",
        "MixedArrayDimensions",
        "MultiVariableDeclaration",
        "MultipleTopLevelClasses",
        "PublicApiNamedStreamShouldReturnStream",
        "SwitchDefault",
        "SymbolToString",
        "ThrowsUncheckedException",
        "TypeParameterNaming",
        "TypeToString",
        "UnnecessaryBoxedAssignment",
        "UnnecessaryBoxedVariable",
        "UseEnumSwitch",
        "VarWithPrimitive",
    )

// Error Prone and NullAway on the generated .rec output: the Avro wrappers and carriers are
// recordbuf output and stay in scope, as in fixtures/build.gradle. No protobuf-java reference
// or SpecificCompiler classes exist here to exclude.
tasks.named<JavaCompile>("compileJava") {
    // protobuf-java's own classes for a field in the group encoding call its deprecated group API. The records of
    // the same protos keep the check in :recordbuf-fixtures-editions-oldest, which compiles them alone.
    options.compilerArgs.replaceAll { if (it == "-Xlint:deprecation,unchecked") "-Xlint:unchecked" else it }
    options.errorprone {
        // Google's proto2 conformance schema: a message that requires itself, which no code can build, and two oneofs
        // of one name in a message and one nested in it.
        disable("InfiniteRecursion")
        disable("SameNameButDifferent")
        error("UnnecessarilyFullyQualified")
        curatedErrorProneChecks.forEach { error(it) }
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        // The generated converters' Map<String, _> to Map<CharSequence, _> boundary: the keys are
        // Strings, so the check is a false positive on generated output.
        disable("UndefinedEquals")
        // The protobuf-java reference classes (generated only so Interop compiles) are upstream
        // code, out of scope; the .rec records and Avro wrappers stay in scope.
        excludedPaths = ".*/recordbuf/main/protobuf-java/.*"
    }
}

tasks.named<JavaCompile>("compileTestJava") {
    options.errorprone {
        error("UnnecessarilyFullyQualified")
        curatedErrorProneChecks.forEach { error(it) }
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        disable("UndefinedEquals")
    }
}

tasks.test {
    useJUnitPlatform()
    outputs.upToDateWhen { false }
    // GapLedgerTest scans the vendored protos for GAP(<id>) markers.
    systemProperty("recordbuf.fixtures.protoDir", file("../fixtures/src/main/proto").absolutePath)
    // DocCommentsDoclintTest reads the generated sources from the main source set's output.
    systemProperty(
        "recordbuf.fixtures.generatedMainJavaDir",
        layout.buildDirectory.dir("generated/sources/recordbuf/main/java").get().asFile.absolutePath,
    )
    // Avro refuses to instantiate a specific record class it does not trust.
    jvmArgs("-Dorg.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.fixture")
}

// Coverage gate for this module alone: the runtime/json/avro/graphql/grpc module classes plus
// this module's generated .rec output, measured from this module's test run only (the generator
// and codegen have their own gates). Measured 2026-12-20: LINE 27259/35660 = 0.7644,
// BRANCH 9610/14123 = 0.6805. Minimums are locked just below those, with a small margin;
// do not lower them without re-measuring.
jacoco {
    toolVersion = libs.versions.jacoco.get()
}

val coveredModules =
    listOf(":recordbuf-runtime", ":recordbuf-json", ":recordbuf-avro", ":recordbuf-graphql", ":recordbuf-grpc")

coveredModules.forEach { evaluationDependsOn(it) }

val generatedMainJavaDir = layout.buildDirectory.dir("generated/sources/recordbuf/main/java")

val coveredClassDirectories =
    files(
        // The covered projects' main classes dirs (layout only; no evaluation needed).
        coveredModules.map { project(it).layout.buildDirectory.dir("classes/java/main") },
        files(extensions.getByType(SourceSetContainer::class.java)["main"].output.classesDirs).asFileTree.matching {
            include("**/rec/**")
            include { element: FileTreeElement ->
                if (element.isDirectory || !element.name.endsWith(".class")) {
                    return@include false
                }
                val outer =
                    element.relativePath.pathString
                        .replace(Regex("\\.class$"), "")
                        .replace(Regex("\\$.*"), "")
                File(generatedMainJavaDir.get().asFile, "$outer.java").exists()
            }
            exclude("**/protobuf_test_messages/**")
        },
    )

tasks.named<JacocoReport>("jacocoTestReport") {
    dependsOn(tasks.named("test"))
    executionData(tasks.named<Test>("test").get())
    classDirectories.setFrom(coveredClassDirectories)
    sourceDirectories.setFrom(
        coveredModules.map { project(it).layout.projectDirectory.dir("src/main/java") } +
            listOf(layout.buildDirectory.dir("generated/sources/recordbuf/main/java")),
    )
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

// Re-measured 2026-12-21 after the U4/U5 retirements (all folded families into
// all_cases.proto): LINE 0.7927, BRANCH 0.7406. Minimums locked just below, with a small
// margin; the both module runs the shared tests only, so the direct-module all-cases
// tests do not lift its generated-code coverage.
tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
    dependsOn(tasks.named("test"))
    executionData(tasks.named<Test>("test").get())
    classDirectories.setFrom(coveredClassDirectories)
    violationRules {
        rule {
            element = "BUNDLE"
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = BigDecimal("0.77")
            }
            limit {
                counter = "BRANCH"
                value = "COVEREDRATIO"
                minimum = BigDecimal("0.72")
            }
        }
    }
}

tasks.named("check") {
    dependsOn(tasks.named("jacocoTestCoverageVerification"))
}

tasks.named("test") {
    finalizedBy(tasks.named("jacocoTestReport"))
}

// Seed golden files that do not exist yet, from each format's independent source, into the
// SOURCE tree (not build/). Write-missing-only: it never overwrites a golden and fails if asked
// to. Deliberately not wired into check/build. Review the printed report, above all the Jackson
// goldens it flags, before committing what it wrote. This module seeds the shared golden
// registry only (GoldenCaseRegistry); the native-only registry stays with fixtures-native.
tasks.register<JavaExec>("seedGoldens") {
    group = "verification"
    description = "Writes missing golden files for the registered cases; never overwrites."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass = "bijnagte.recordbuf.fixture.golden.GoldenSeeder"
    args(layout.projectDirectory.dir("../fixtures/src/test/resources/golden").asFile.absolutePath)
    jvmArgs("-Dorg.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.fixture")
}

// The reference descriptor set the tests read as their protobuf-java reference
// (ReferenceMessages): the main and test protos with their imports, so tests name messages
// dynamically instead of compiling against generated protobuf-java classes.
val descriptorWktProtos = configurations.create("descriptorWktProtos")
descriptorWktProtos.isCanBeResolved = true
descriptorWktProtos.isCanBeConsumed = false
dependencies { add("descriptorWktProtos", libs.protobuf) }
val descriptorWktDir = layout.buildDirectory.dir("descriptor-wkt-include")
val extractDescriptorWkt =
    tasks.register<Copy>("extractDescriptorWkt") {
        from(configurations.named<Configuration>("descriptorWktProtos").map { c -> zipTree(c.singleFile) })
        include("google/protobuf/*.proto")
        into(descriptorWktDir)
    }
val descriptorOut = layout.buildDirectory.dir("reference-descriptors")
val mainDescriptorProtos =
    fileTree("../fixtures/src/main/proto") { include("*.proto") } +
        fileTree("../fixtures/src/main/proto-editions") { if (withEditions) include("*.proto") else exclude("**") }
val testDescriptorProtos = fileTree("../fixtures/src/test/proto") { include("*.proto") }
tasks.register<Exec>("generateReferenceDescriptorSet") {
    description = "Generates reference/fixtures.dsc from the main and test protos."
    dependsOn(extractDescriptorWkt)
    inputs.files(mainDescriptorProtos)
    inputs.files(testDescriptorProtos)
    inputs.dir(project(":recordbuf-options").layout.projectDirectory.dir("src/main/proto"))
    inputs.files(fileTree(descriptorWktDir.get().asFile) { include("google/protobuf/*.proto") })
    outputs.file(descriptorOut.get().file("reference/fixtures.dsc"))
    doFirst {
        descriptorOut.get().asFile.mkdirs()
        // A downloaded protoc is not executable until something marks it.
        configurations.named<Configuration>("recordbufProtoc").get().files.first().setExecutable(true)
    }
    commandLine(
        listOf(
            configurations.named<Configuration>("recordbufProtoc").get().files.first().absolutePath,
            "--descriptor_set_out=${descriptorOut.get().file("reference/fixtures.dsc").asFile.absolutePath}",
            "--include_imports",
            "-I",
            "../fixtures/src/main/proto",
            "-I",
            "../fixtures/src/main/proto-editions",
            "-I",
            "../fixtures/src/test/proto",
            "-I",
            project(":recordbuf-options").layout.projectDirectory.dir("src/main/proto").asFile.absolutePath,
            "-I",
            descriptorWktDir.get().asFile.absolutePath,
        ) +
            (mainDescriptorProtos.files.sorted() + testDescriptorProtos.files.sorted())
                .map { relativePath(it) },
    )
}
sourceSets.getByName("test").resources.srcDir(descriptorOut)
tasks.named("processTestResources") { dependsOn("generateReferenceDescriptorSet") }
