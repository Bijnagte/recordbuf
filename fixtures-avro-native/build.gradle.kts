import net.ltgt.gradle.errorprone.errorprone

// Verifies the native Avro mode (avroNative = true: Avro's SpecificCompiler classes and the
// generated converters) against the same goldens the fixtures check the wrappers with. The fixtures
// generate wrappers; this module generates the fixtures' own protos once more in native mode, and
// compiles the fixtures' golden framework and case sources (shared source directories, as
// samples/scenarios is shared) against that output. Nothing is copied: the protos, the sources and
// the goldens are read from fixtures/. Never published.
plugins {
    `java-library`
    alias(libs.plugins.gradle.errorprone)
    // The recordbuf Gradle plugin (included build gradle-plugin/) generates the records, the native
    // Avro classes and the protobuf-java reference the golden framework compares against.
    id("io.github.bijnagte.recordbuf")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

// The same settings as the fixtures' main and test sets, except the Avro mode. Main records go to
// the `.rec` sibling package beside the protobuf-java reference; the test protos' records stay in
// their natural package.
recordbuf {
    graphql = true
    jsonSchema = true
    nativeImage = true
    avroNative = true
    sourceSets {
        named("main") {
            srcDir("../fixtures/src/main/proto")
            packageSuffix = ".rec"
            protobufJava = true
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
    implementation(libs.grpc.protobuf)
    implementation(libs.jspecify)
    implementation(libs.ulid.creator)
    implementation(libs.protobuf)

    testImplementation(libs.junit.jupiter)
    // The golden framework's proto3-JSON oracle and the Jackson goldens' JSON comparison.
    testImplementation(libs.protobuf.java.util)
    testImplementation(libs.federation.graphql.java.support)
    testRuntimeOnly(libs.junit.platform.launcher)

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
        resources {
            // The goldens, read where they are committed, and the format provider the format_fields
            // cases need (see UlidFormat below).
            srcDir("../fixtures/src/test/resources")
            include("golden/**", "META-INF/services/**")
        }
    }
}

// The fixtures' golden framework and case sources, compiled here against the native output. They
// join the compile task rather than the source set, because a source set's include list would also
// filter the generated records out. The framework's own tests and the golden seeder stay in fixtures.
tasks.named<JavaCompile>("compileTestJava") {
    source(
        fileTree("../fixtures/src/test/java") {
            include("**/golden/**", "**/*Cases.java", "**/javatype/UlidFormat.java")
            exclude("**/golden/**/*Test.java", "**/golden/GoldenSeeder.java")
        }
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
        "VarWithPrimitive"
    )

// Error Prone and NullAway at the project's defaults. The records are the same ones the fixtures
// compile (and check) in full; Avro's SpecificCompiler classes are third-party code and, with the
// protobuf-java reference, stay out of scope.
val nativeOutputExclusions =
    ".*/protobuf-java/.*|.*Avro.java|.*RecordbufUnknownField.java|.*RecordbufOneofValue.java|" +
        ".*RecordbufDynamicWkt.java|.*avro/wkt/.*"

tasks.named<JavaCompile>("compileJava") {
    options.errorprone {
        error("UnnecessarilyFullyQualified")
        curatedErrorProneChecks.forEach { error(it) }
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        // The generated converters' Map<String, _> to Map<CharSequence, _> boundary: the keys are
        // Strings, so the check is a false positive on generated output.
        disable("UndefinedEquals")
        excludedPaths = nativeOutputExclusions
    }
}

tasks.named<JavaCompile>("compileTestJava") {
    options.errorprone {
        error("UnnecessarilyFullyQualified")
        curatedErrorProneChecks.forEach { error(it) }
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        disable("UndefinedEquals")
        excludedPaths = nativeOutputExclusions
    }
}

tasks.test {
    useJUnitPlatform()
    // Only the Avro formats run: the matrix test checks every case's Avro goldens, and the other
    // formats are the fixtures' business.
    systemProperty("recordbuf.golden.formats", "avro.hex,avro.json")
    // Avro refuses to instantiate a specific record class it does not trust.
    jvmArgs("-Dorg.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.fixture")
}
