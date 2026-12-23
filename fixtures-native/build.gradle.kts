import java.io.File
import java.math.BigDecimal
import net.ltgt.gradle.errorprone.errorprone
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.register

// The native fixture module: the fixtures' protos generated with the recordbuf plugin in
// proto_mode=native plus avro_mode=native (protobuf-java reference and Interop, no
// codec), and the shared golden
// framework, case sources and native-only tests compiled against that output. Proto is
// verified through the Interop classes and the protobuf-java oracle; the direct module
// verifies it through the recordbuf codecs. Nothing is copied: the protos, the sources and
// the goldens are read from fixtures/. Never published.
//
// U2 (feat-nullaway-generated-code): run NullAway (an Error Prone check) on every Java
// compile task, scoped (OnlyNullMarked=true) to the generated @NullMarked output packages.
// Resolved from the Gradle Plugin Portal (the default plugin management), mirroring
// :recordbuf-runtime / :recordbuf-generator.
plugins {
    `java-library`
    jacoco
    alias(libs.plugins.gradle.errorprone)
    // The recordbuf Gradle plugin (included build gradle-plugin/, KTD5) generates this module's
    // records and the protobuf-java reference; plain Exec tasks run protoc for the parity
    // reference and the protoc-gen-grpc-java reference stubs.
    id("io.github.bijnagte.recordbuf")
}

// The protos of editions files and their tests, left out when -Pcompat selects a protoc that cannot read them.
val withEditions = !extra.has("withoutEditions")

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

// KTD5/R3 (2026-11-01-002): recordbuf_options.proto is NOT a Gradle dependency of
// the generator; the options proto is produced by :recordbuf-options as a plain
// text include directory consumed at generation time.
val optionsProtoDir = project(":recordbuf-options").layout.projectDirectory.dir("src/main/proto")

// KTD12: the parity reference uses the :recordbuf-generator installDist launcher directly,
// by path the plugin was built for — never a glob.

repositories {
    mavenCentral()
}

// A proto_mode=native/both run generates a protobuf-java REFERENCE whose descriptor embeds
// the recordbuf options extension and therefore references recordbuf.RecordbufOptions. The
// recordbuf plugin's protoMode run adds the options proto as an extra --java_out input, so
// that class (package `recordbuf`) is generated with the rest of the reference.
sourceSets {
    main {
        java {
            srcDir("../fixtures/src/main/java")
        }
    }
    test {
        java {
            srcDir("../fixtures/src/test/java")
            if (withEditions) srcDir("../fixtures/src/test/java-editions")
            // Codec-only tests: they drive the generated record codec (fromBytes, toByteArray,
            // *Codec.decode/encode and decode limits) that proto_mode=native does not generate.
            // They run in :recordbuf-fixtures-direct and :recordbuf-fixtures-both, where the
            // codec exists; the native wire path is covered through Interop instead. Case
            // sources and the golden matrix stay: they use the mode-agnostic Interop fallback.
            exclude(
                "bijnagte/recordbuf/fixture/DecodeLimitsTest.java",
                "bijnagte/recordbuf/fixture/wideshapes/WideShapesTest.java",
                "bijnagte/recordbuf/fixture/javatype/FormatFieldTest.java",
                "bijnagte/recordbuf/fixture/javatype/JdkFormatFieldTest.java",
                "bijnagte/recordbuf/fixture/validation/ProtocolErrorTest.java",
                "bijnagte/recordbuf/fixture/validation/WireTypeMismatchTest.java",
                "bijnagte/recordbuf/fixture/validation/WireViolationTest.java",
                "bijnagte/recordbuf/fixture/combined/CompatInteropTest.java",
                "bijnagte/recordbuf/fixture/combined/UnknownFieldRoundTripTest.java",
                "bijnagte/recordbuf/fixture/doccomments/DocCommentsDoclintTest.java",
                "bijnagte/recordbuf/fixture/mapvalues/MapValuesEntryTest.java",
                "bijnagte/recordbuf/fixture/validation/ConstrainedRecordRoundTripTest.java",
                "bijnagte/recordbuf/fixture/view/ViewStructureTest.java",
                "bijnagte/recordbuf/fixture/view/ViewTest.java",
                "bijnagte/recordbuf/fixture/validation/WireTypeSweepTest.java",
                "bijnagte/recordbuf/fixture/all/AllCasesCollectionsTest.java",
                "bijnagte/recordbuf/fixture/all/AllCasesJsonTest.java",
                "bijnagte/recordbuf/fixture/all/AllCasesUnknownFieldsTest.java",
            )
        }
        resources {
            srcDir("../fixtures/src/test/resources")
            if (withEditions) srcDir("../fixtures/src/test/resources-editions")
        }
    }
}

// The recordbuf generation (R20, KTD8): every fixture file gets its GraphQL schema and wiring
// (KTD14; jackson_off.proto opts out), its JSON Schema (jackson_off.proto opts out), and GraalVM
// native-image metadata for every generated class (the fixtures run no native image;
// NativeImageMetadataTest checks it against the generated classes). Main records go to the `.rec`
// sibling package, beside the protobuf-java reference in the natural one; test records stay in the
// natural package. The plugin adds the generated resources (.graphqls, .schema.json, native-image
// metadata) to each source set's resources, so the tests find them on the classpath.
recordbuf {
    // Set by the root build for -Pcompat with a protobuf version: its classes come from the matching protoc.
    if (extra.has("compatProtoc")) {
        protocVersion = extra["compatProtoc"] as String
    }
    graphql = true
    jsonSchema = true
    nativeImage = true
    avroMode = "native"
    sourceSets {
        named("main") {
            srcDir("../fixtures/src/main/proto")
            if (withEditions) srcDir("../fixtures/src/main/proto-editions")
            packageSuffix = ".rec"
            // Proto native: records, protobuf-java reference classes and the Interop adapter,
            // with no recordbuf codec; the interop and gRPC tests compile against it.
            protoMode = "native"
        }
        named("test") {
            srcDir("../fixtures/src/test/proto")
        }
    }
}

dependencies {
    // AE4/R21: the plugin runs the generator from this build's own project, never a published one.
    recordbufGenerator(project(":recordbuf-generator"))
    // The runtime is a compile dependency, not a generated type: generated records
    // are pure Java that only import bijnagte.recordbuf.runtime.*.
    implementation(project(":recordbuf-runtime"))
    // R5/option B (2026-11-06): the recordbuf bridge now also emits Avro-specific records
    // (generated in-process by Avro's own SpecificCompiler into the same output dir). Those
    // specific records reference org.apache.avro.* on their COMPILE classpath; recordbuf-avro
    // already api-exposes Avro core, so that transitive provides it. This is a runtime
    // dependency, not a build task -- the user's steer was "no gradle task", not no dep.
    implementation(project(":recordbuf-avro"))
    // Default-ON Jackson JSON surface (2026-11-20 Jackson plan): every .rec record generated for
    // this module carries the Jackson surface (@JsonProperty wire names, the retained-unknown
    // jsonExtras map, node-typed dynamic WKTs), so the Jackson node/annotation types must be on
    // the COMPILE classpath. :recordbuf-json api-exposes the 3.x databind + the 2.21.x
    // annotations jar (BOM-pinned), which provides everything the generated code imports.
    implementation(project(":recordbuf-json"))
    // GraphQL bridge (KTD14): every fixture file is generated with graphql=on, so its
    // <FileStem>GraphQlWiring compiles against :recordbuf-graphql (which api-exposes graphql-java).
    implementation(project(":recordbuf-graphql"))
    // gRPC stubs: every fixture file that declares a service gets its <Service>Grpc, which compiles
    // against :recordbuf-grpc (it api-exposes grpc-api and grpc-stub). grpc-protobuf is for the
    // protoc-gen-grpc-java reference stubs generated next to the protobuf-java reference, which
    // the interop tests call the recordbuf stubs from and to.
    implementation(project(":recordbuf-grpc"))
    implementation(libs.grpc.protobuf)
    // Generated records annotate optional/presence fields with @org.jspecify.annotations.Nullable;
    // the annotation is on the compile classpath so the generated code compiles.
    implementation(libs.jspecify)
    // The format-field fixture's generated record holds a com.github.f4b6a3.ulid.Ulid component
    // (the custom-format dogfood); the value type itself lives only here.
    implementation(libs.ulid.creator)
    // The protobuf-java reference (byte-compat oracle, R8), generated by the recordbuf plugin's
    // protoMode run, not by a protobuf Gradle plugin. Also the source
    // of the WKT .protos (descriptor.proto) needed to compile recordbuf_options.
    implementation(libs.protobuf)
    // The parity reference's protoc run takes the WKT .protos its test protos import from this jar,
    testImplementation(libs.junit.jupiter)
    // The gRPC tests run servers and channels in-process; grpc-services has the reflection service
    // and the reflection client stubs the reflection test uses.
    testImplementation(libs.grpc.inprocess)
    testImplementation(libs.grpc.services)
    // The federation tests build a federated schema (RecordbufGraphQl.federated); the runtime only
    // compiles against Apollo's library, so the test set supplies it.
    testImplementation(libs.federation.graphql.java.support)
    // SLF4J for the golden seeder's report (GoldenSeeder.main logs through it). slf4j-simple is the
    // binding; it writes to stderr, so a seedGoldens run shows the report there. Mirrors
    // :recordbuf-generator.
    testImplementation(libs.slf4j.api)
    testRuntimeOnly(libs.slf4j.simple)
    // The proto3-JSON oracle for the canonical-format tests: JsonFormat prints a .rec record's
    // wire bytes (parsed through the protobuf-java reference) as canonical JSON. TEST-ONLY --
    // generated .rec code never imports it (R22), so it stays off the main compile classpath.
    testImplementation(libs.protobuf.java.util)
    // The JSON Schema validator: loads the generated *.schema.json and validates the Jackson output
    // of the fixture records against them (the schemas themselves against the metaschema too).
    // TEST-ONLY -- adopters of the bridge get a JSON file, not a dependency.
    testImplementation(libs.json.schema.validator)
    // Hibernate Validator runs the generated Jakarta constraints against fixture records
    // (ConstraintAnnotationTest); expressly is the EL implementation it needs for messages.
    // TEST-ONLY: the generated code needs only jakarta.validation-api, which the runtime exposes.
    testImplementation(libs.hibernate.validator)
    testRuntimeOnly(libs.expressly)
    testRuntimeOnly(libs.junit.platform.launcher)

    // U2: Error Prone + NullAway prove the generated codec is nullness-safe by construction
    // once a package-info carries @NullMarked (U1). error-prone-core loads Error Prone;
    // nullaway is the nullness check. Mirrors :recordbuf-runtime / :recordbuf-generator.
    errorprone(libs.nullaway)
    errorprone(libs.error.prone.core)
}

// Extract the Well-Known-Types (.proto) shipped inside the managed protobuf-java jar so
// recordbuf_options.proto resolves during the protoc runs below.
val wktIncludeDir: org.gradle.api.provider.Provider<org.gradle.api.file.Directory> =
    layout.buildDirectory.dir("wkt-include")
// Only the protobuf-java jar holds the WKT .proto files; a dedicated configuration keeps
// extractWkt off the runtime classpath (and its implicit task dependencies).
val wktProtos = configurations.create("wktProtos")
wktProtos.isCanBeResolved = true
wktProtos.isCanBeConsumed = false
dependencies { add("wktProtos", libs.protobuf) }
val extractWkt =
    tasks.register<Copy>("extractWkt") {
        // The WKT .proto files inside the protobuf-java jar, expanded out of it.
        from(configurations.named<Configuration>("wktProtos").map { c -> zipTree(c.singleFile) })
        include("google/protobuf/*.proto")
        into(wktIncludeDir)
    }

// The protoc executable the recordbuf plugin resolves for its own runs, reused here.
val protocExe = configurations.named<Configuration>("recordbufProtoc").get().files.first()
// Every Exec task here runs it, and a downloaded protoc is not executable until something marks it.
tasks.withType<Exec>().configureEach { doFirst { protocExe.setExecutable(true) } }

// protoc-gen-grpc-java, for the reference stubs the gRPC interop tests call the recordbuf
// stubs from and to. The protoc-gen-grpc-java executable for this platform (a classified
// .exe artifact, like protoc).
val grpcClassifier =
    run {
        val os = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch")
        val cpu = if (arch == "aarch64" || arch == "arm64") "aarch_64" else "x86_64"
        when {
            os.contains("mac") -> "osx-$cpu"
            os.contains("win") -> "windows-$cpu"
            else -> "linux-$cpu"
        }
    }
val grpcReferenceConfig = configurations.create("grpcReference")
grpcReferenceConfig.isCanBeResolved = true
grpcReferenceConfig.isCanBeConsumed = false
dependencies {
    add(
        "grpcReference",
        "io.grpc:protoc-gen-grpc-java:${libs.versions.grpc.get()}:$grpcClassifier@exe",
    )
}
val grpcReferenceDir = layout.buildDirectory.dir("grpc-reference")
val extractGrpcReference =
    tasks.register<Copy>("extractGrpcReference") {
        from(configurations.named<Configuration>("grpcReference").get().files)
        into(grpcReferenceDir)
        doLast {
            File(
                    grpcReferenceDir.get().asFile,
                    "protoc-gen-grpc-java-${libs.versions.grpc.get()}-$grpcClassifier.exe",
                )
                .setExecutable(true)
        }
    }

// The reference stubs for the main protos: protoc + protoc-gen-grpc-java, no Gradle plugin
// in between. Compiled with main; nothing else reads this tree.
val grpcReferenceOut = layout.buildDirectory.dir("generated/sources/grpc-reference")
val mainProtos = fileTree("../fixtures/src/main/proto") { include("*.proto") }
val editionsProtos =
    fileTree("../fixtures/src/main/proto-editions") { if (withEditions) include("*.proto") else exclude("**") }
tasks.register<Exec>("generateGrpcReferenceStubs") {
    description = "Generates the protoc-gen-grpc-java reference stubs for the main protos."
    dependsOn(extractGrpcReference, extractWkt)
    inputs.files(mainProtos)
    inputs.files(configurations.named<Configuration>("grpcReference"))
    inputs.dir(optionsProtoDir)
    inputs.files(fileTree(wktIncludeDir.get().asFile) { include("google/protobuf/*.proto") })
    outputs.dir(grpcReferenceOut)
    doFirst { grpcReferenceOut.get().asFile.mkdirs() }
    commandLine(
        listOf(
                protocExe.absolutePath,
                "--plugin=protoc-gen-grpc=" +
                    File(
                            grpcReferenceDir.get().asFile,
                            "protoc-gen-grpc-java-${libs.versions.grpc.get()}-$grpcClassifier.exe",
                        )
                        .absolutePath,
                "--grpc_out=${grpcReferenceOut.get().asFile.absolutePath}",
                "-I",
                "../fixtures/src/main/proto",
                "-I",
                optionsProtoDir.asFile.absolutePath,
                "-I",
                wktIncludeDir.get().asFile.absolutePath,
            ) +
            mainProtos.files.sorted().map { relativePath(it) },
    )
}

// The reference descriptor set the tests read as their protobuf-java reference
// (ReferenceMessages): the main and test protos with their imports, so tests name messages
// dynamically instead of compiling against generated protobuf-java classes.
val referenceDescriptorOut = layout.buildDirectory.dir("reference-descriptors")
tasks.register<Exec>("generateReferenceDescriptorSet") {
    description = "Generates reference/fixtures.dsc from the main and test protos."
    dependsOn(extractWkt)
    inputs.files(mainProtos + editionsProtos)
    inputs.files(fileTree("../fixtures/src/test/proto") { include("*.proto") })
    inputs.dir(optionsProtoDir)
    inputs.files(fileTree(wktIncludeDir.get().asFile) { include("google/protobuf/*.proto") })
    outputs.file(referenceDescriptorOut.get().file("reference/fixtures.dsc"))
    doFirst { referenceDescriptorOut.get().asFile.mkdirs() }
    commandLine(
        listOf(
            protocExe.absolutePath,
            "--descriptor_set_out=${referenceDescriptorOut.get().file("reference/fixtures.dsc").asFile.absolutePath}",
            "--include_imports",
            "-I",
            "../fixtures/src/main/proto",
            "-I",
            "../fixtures/src/main/proto-editions",
            "-I",
            "../fixtures/src/test/proto",
            "-I",
            optionsProtoDir.asFile.absolutePath,
            "-I",
            wktIncludeDir.get().asFile.absolutePath,
        ) +
            ((mainProtos + editionsProtos).files.sorted() + fileTree("../fixtures/src/test/proto") { include("*.proto") }.files.sorted()).map { relativePath(it) },
    )
}
sourceSets.getByName("test").resources.srcDir(referenceDescriptorOut)
tasks.named("processTestResources") { dependsOn("generateReferenceDescriptorSet") }
sourceSets.getByName("main").java.srcDir(grpcReferenceOut)
tasks.named<JavaCompile>("compileJava") { dependsOn("generateGrpcReferenceStubs") }

// The parity reference: all test protos through one raw protoc invocation with the plugin
// launcher, with the options the recordbuf plugin passes for the test set. No Gradle plugin
// mediates the run, so GradlePluginParityTest and CliParityTest diff the recordbuf plugin and
// the CLI against an independent protoc invocation. Files are passed in sorted order, like the
// recordbuf plugin's own request, so generated doc comments name the same source file.
// installDist is a dependency and its output dir an input, so a rebuilt generator regenerates
// the reference instead of reporting it up-to-date.
val recordbufInstallDir =
    project(":recordbuf-generator").layout.buildDirectory
        .dir("install/protoc-gen-recordbuf")
        .get()
        .asFile
val recordbufLauncher = File(recordbufInstallDir, "bin/protoc-gen-recordbuf")
val parityReferenceOut = layout.buildDirectory.dir("generated/sources/parityReference")
val testProtos = fileTree("../fixtures/src/test/proto") { include("*.proto") }
tasks.register<Exec>("generateParityReference") {
    description = "Generates the parity reference: test protos through protoc and the plugin launcher."
    dependsOn(":recordbuf-generator:installDist", extractWkt)
    inputs.dir(recordbufInstallDir)
    inputs.files(testProtos)
    inputs.dir(optionsProtoDir)
    inputs.files(fileTree(wktIncludeDir.get().asFile) { include("google/protobuf/*.proto") })
    outputs.dir(parityReferenceOut)
    doFirst {
        // Clear the previous tree: a deleted proto's files must not linger in the reference.
        parityReferenceOut.get().asFile.deleteRecursively()
        parityReferenceOut.get().asFile.mkdirs()
    }
    commandLine(
        listOf(
                protocExe.absolutePath,
                "--plugin=protoc-gen-recordbuf=${recordbufLauncher.absolutePath}",
                "--recordbuf_out=${parityReferenceOut.get().asFile.absolutePath}",
                "--recordbuf_opt=graphql=on,jsonschema=on,native_image=on,avro_mode=native",
                "-I",
                "../fixtures/src/test/proto",
                "-I",
                optionsProtoDir.asFile.absolutePath,
                "-I",
                wktIncludeDir.get().asFile.absolutePath,
            ) +
            testProtos.files.sorted().map { relativePath(it) },
    )
}

// AE4/R21: the generator classpath is this build's plain generator jar with its runtime dependencies
// (slf4j-simple among them), never the Shadow fat jar.
val recordbufGeneratorClasspath = files(configurations.named<Configuration>("recordbufGenerator"))
tasks.register("verifyRecordbufGeneratorClasspath") {
    group = "verification"
    description = "Checks that recordbufGenerator resolves the plain generator jar, not the fat jar."
    inputs.files(recordbufGeneratorClasspath).withPropertyName("recordbufGeneratorClasspath")
    doLast {
        val names = recordbufGeneratorClasspath.files.map { it.name }
        if (names.none { it.matches(Regex("recordbuf-generator-.*\\.jar")) && !it.endsWith("-all.jar") }) {
            throw GradleException("recordbufGenerator has no plain generator jar: $names")
        }
        if (names.none { it.startsWith("slf4j-simple-") }) {
            throw GradleException("recordbufGenerator has no slf4j-simple: $names")
        }
        if (names.any { it.endsWith("-all.jar") }) {
            throw GradleException("recordbufGenerator has a fat jar: $names")
        }
    }
}
tasks.named("check") { dependsOn(tasks.named("verifyRecordbufGeneratorClasspath")) }

// U2 (feat-nullaway-generated-code): run NullAway (plus all other default EP checks)
// on both compile tasks, scoped to the @NullMarked recordbuf .rec packages. The
// protobuf-java REFERENCE output (proto/main/java/, un-suffixed natural package) is
// UNMARKED and out of scope for NullAway; it is also excluded from all EP checks by
// excludedPaths in compileJava, where it contains false positives on
// GeneratedMessage.BuilderParent etc. that are upstream issues, not ours. The .rec
// output remains in full EP scope as a forward-looking guard against regressions in
// the generator — as the generator is refactored, EP catches issues in our output
// early. JSpecifyMode is NOT passed: 0.14.x auto-detects JSpecify on the project's
// JDK 21+ toolchain, so the flag is rejected as invalid on this toolchain combo and
// is omitted (mirrors :recordbuf-runtime / :recordbuf-generator).
//
// compileJava (main source set): the main source set compiles both the protobuf-java
// reference output (proto/main/java/, produced by protoc --java_out) and the recordbuf
// .rec output (recordbuf/main/java/, generated by the recordbuf plugin).  We exclude the
// protobuf-java and grpc-java references by path; all other EP checks run on the .rec output.
//
// compileTestJava (test source set): the test source set has only recordbuf/test/java/
// (no protobuf-java reference is generated for it), so run all EP checks unconditionally.

// Native mode: Avro's SpecificCompiler classes are third-party code, out of EP scope, as are
// the protobuf-java and grpc-java references; the .rec records stay in full scope.
val nativeOutputExclusions =
    ".*/grpc-reference/.*|.*/protobuf-java/.*|.*Avro.java|.*RecordbufUnknownField.java|.*RecordbufOneofValue.java|" +
        ".*RecordbufDynamicWkt.java|.*avro/wkt/.*"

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
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        // SUGGESTION-tier EP checks escalated to error (experimental in EP 2.51.0; the
        // error(...) calls both enable each check and make it build-failing under -Werror).
        curatedErrorProneChecks.forEach { error(it) }
        // UndefinedEquals flags the generated converters' Map<String, _> -> Map<CharSequence, _>
        // boundary (avro strings are CharSequence; the record side is String). The keys ARE
        // Strings -- well-defined equality -- so the check is a false positive on the generated
        // .rec output and is scoped OFF here.
        disable("UndefinedEquals")
        // Exclude the protobuf-java and grpc-java references (proto/main/java/, proto/main/grpc/:
        // unmarked, upstream FQN false positives). The recordbuf output stays in full EP scope,
        // the Avro wrappers and carriers (class-level @NullMarked) with it (R6).
        // Note: excludedPaths is matched against the FULL file path, so a package prefix must end
        // in ".../" + a trailing ".*" to also match the files inside it.
        excludedPaths = nativeOutputExclusions
    }
}

tasks.named<JavaCompile>("compileTestJava") {
    options.errorprone {
        error("UnnecessarilyFullyQualified")
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        // SUGGESTION-tier EP checks escalated to error (experimental in EP 2.51.0; the
        // error(...) calls both enable each check and make it build-failing under -Werror).
        curatedErrorProneChecks.forEach { error(it) }
        // See the compileJava block above: scoped OFF on the generated .rec converters.
        disable("UndefinedEquals")
        excludedPaths = nativeOutputExclusions
    }
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    outputs.upToDateWhen { false }
    // U11 (2026-11-23-001, KTD7): GapLedgerTest scans the vendored protos for GAP(<id>) markers.
    systemProperty("recordbuf.fixtures.protoDir", file("../fixtures/src/main/proto").absolutePath)
    // DocCommentsDoclintTest reads the generated sources from the main source set's output.
    systemProperty(
        "recordbuf.fixtures.generatedMainJavaDir",
        layout.buildDirectory.dir("generated/sources/recordbuf/main/java").get().asFile.absolutePath,
    )
    // Avro 1.11+ ClassSecurityValidator: generated specific record classes must be
    // explicitly trusted for binary write/read via SpecificDatumWriter/Reader.
    // The fixture package is safe to trust in a test environment.
    jvmArgs("-Dorg.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.fixture,bijnagte.recordbuf.avro.wkt")
    // CliParityTest runs the real fat jar over the test protos and GradlePluginParityTest reads the
    // recordbuf plugin's test-set output; both diff against what generateParityReference wrote
    // through protoc and the plugin launcher (KTD12).
    dependsOn(":recordbuf-generator:shadowJar", "generateParityReference")
    systemProperty(
        "recordbuf.cli.jar",
        project(":recordbuf-generator")
            .layout.buildDirectory.file("libs/recordbuf-generator-${project.version}-all.jar")
            .get()
            .asFile
            .absolutePath,
    )
    systemProperty("recordbuf.cli.protoDir", file("../fixtures/src/test/proto").absolutePath)
    systemProperty(
        "recordbuf.cli.expectedDir",
        layout.buildDirectory.dir("generated/sources/parityReference").get().asFile.absolutePath,
    )
    systemProperty(
        "recordbuf.plugin.javaDir",
        layout.buildDirectory.dir("generated/sources/recordbuf/test/java").get().asFile.absolutePath,
    )
    systemProperty(
        "recordbuf.plugin.resourcesDir",
        layout.buildDirectory.dir("generated/resources/recordbuf/test").get().asFile.absolutePath,
    )
}

// Coverage gate for this module alone: the runtime/json/avro/graphql/grpc module classes plus
// this module's generated .rec output, measured from this module's test run only (the generator
// and codegen have their own gates). Measured 2026-12-20: LINE 18363/22778 = 0.8062,
// BRANCH 6918/9239 = 0.7488. Minimums are locked just below those, with a small margin;
// do not lower them without re-measuring.
jacoco {
    toolVersion = libs.versions.jacoco.get()
}

val coveredModules =
    listOf(":recordbuf-runtime", ":recordbuf-json", ":recordbuf-avro", ":recordbuf-graphql", ":recordbuf-grpc")
val generatedMainJavaDir = layout.buildDirectory.dir("generated/sources/recordbuf/main/java")
val coveredClassDirectories =
    files(
        coveredModules.map { project(it).layout.buildDirectory.dir("classes/java/main") },
        files(sourceSets["main"].output.classesDirs)
            .asFileTree
            .matching {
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
        coveredModules.map { project(it).layout.projectDirectory.dir("src/main/java") },
        layout.buildDirectory.dir("generated/sources/recordbuf/main/java"),
    )
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

// Measured 2026-12-21 after the proto_mode=native switch: the native module generates no
// record codec, so the codec-only tests run in direct/both and the Interop path covers less
// Re-measured 2026-12-21 after the U4/U5 retirements: LINE 0.6641, BRANCH 0.5453.
// Locked just below the measured levels with a margin, per the fixture-split
// precedent (each module's gate is measured from its own tests).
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
                minimum = BigDecimal("0.65")
            }
            limit {
                counter = "BRANCH"
                value = "COVEREDRATIO"
                minimum = BigDecimal("0.53")
            }
        }
    }
}

tasks.named("check") { dependsOn(tasks.named("jacocoTestCoverageVerification")) }

tasks.named("test") { finalizedBy(tasks.named("jacocoTestReport")) }

// U10 (2026-11-23-001, KTD6): seed golden files that do not exist yet, from each format's
// independent source, into the SOURCE tree (not build/). Write-missing-only: it never overwrites a
// golden and fails if asked to. Deliberately not wired into check/build. Review the printed report,
// above all the Jackson goldens it flags, before committing what it wrote.
tasks.register<JavaExec>("seedGoldens") {
    group = "verification"
    description = "Writes missing golden files for the registered cases; never overwrites."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass = "bijnagte.recordbuf.fixture.golden.GoldenSeeder"
    args(layout.projectDirectory.dir("../fixtures/src/test/resources/golden").asFile.absolutePath)
    jvmArgs("-Dorg.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.fixture,bijnagte.recordbuf.avro.wkt")
}
