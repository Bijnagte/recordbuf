import net.ltgt.gradle.errorprone.errorprone

// The direct fixture module: the fixtures' protos generated with the recordbuf plugin only
// (Avro wrappers; protobuf-java reference classes generated only so Interop compiles), and the shared golden framework and
// case sources compiled against that output. Proto is verified through the recordbuf codecs
// against the frozen goldens; the protobuf-java oracle, interop, conformance and parity tests
// live in :recordbuf-fixtures-native. Nothing is copied: the protos, the sources and the
// goldens are read from fixtures/. Never published.

plugins {
    `java-library`
    alias(libs.plugins.gradle.errorprone)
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

recordbuf {
    graphql = true
    jsonSchema = true
    nativeImage = true
    sourceSets {
        named("main") {
            srcDir("../fixtures/src/main/proto")
            packageSuffix = ".rec"
            // Reference classes are generated so the records' nested Interop classes compile;
            // direct runs no oracle or interop tests against them.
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
            // The shared test sources, compiled here against the direct output.
            srcDir("../fixtures/src/test/java")
        }
        resources {
            // The goldens, read where they are committed.
            // No include filter: the recordbuf plugin adds its generated resources (native-image
            // metadata, schemas) to this set, and they must reach the classpath too.
            srcDir("../fixtures/src/test/resources")
        }
    }
}
// Spotless and Checkstyle scope each module's own src/; the shared tree is a non-module now,
// so include it explicitly here (and in fixtures-native).
extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
    java {
        target("../fixtures/src/**/*.java")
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
    options.errorprone {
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
    // Avro refuses to instantiate a specific record class it does not trust.
    jvmArgs("-Dorg.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.fixture")
}
