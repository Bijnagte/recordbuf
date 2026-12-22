import net.ltgt.gradle.errorprone.errorprone

// The native Avro benchmarks: the converter path (record -> generated converter -> Avro's
// SpecificCompiler class -> SpecificDatumWriter) and the native classes alone, the two baselines the
// wrapper benchmarks in :recordbuf-benchmarks are measured against (see
// benchmarks/results/avro-wrappers.md). It generates the same benchmark protos (read from
// benchmarks/, nothing copied) with the same settings except avroMode = "native": the wrapper and the
// native mode cannot share a module, because the shared wkt carrier classes would collide. Never
// published.
plugins {
    `java-library`
    alias(libs.plugins.gradle.errorprone)
    alias(libs.plugins.jmh)
    // The recordbuf Gradle plugin (included build gradle-plugin/) generates the records, the native
    // Avro classes, the converters and the protobuf-java reference.
    id("io.github.bijnagte.recordbuf")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

jmh {
    // benchmarks/run_benchmarks.py reads the JSON results.
    resultFormat.set("JSON")
    // Allocation profiler: measures bytes allocated per operation.
    profilers.add("gc")
    // A failing benchmark (a setup assertion) fails the build instead of leaving its rows out.
    failOnError = true
    // -PjmhForks=<n> overrides the single fork of the benchmarks' annotations.
    providers.gradleProperty("jmhForks").orNull?.let { fork.set(it.toInt()) }
    // -PjmhIncludes=<regex> runs only the matching benchmarks.
    providers.gradleProperty("jmhIncludes").orNull?.let { includes.add(it) }
}

repositories {
    mavenCentral()
}

// Records go to the `.rec` sibling package, beside the protobuf-java reference in the natural one.
recordbuf {
    avroMode = "native"
    sourceSets {
        named("main") {
            srcDir("../benchmarks/src/main/proto")
            packageSuffix = ".rec"
            // Proto both: records, codec, protobuf-java reference and Interop adapter.
            protoMode = "both"
        }
    }
}

dependencies {
    recordbufGenerator(project(":recordbuf-generator"))
    implementation(project(":recordbuf-runtime"))
    implementation(project(":recordbuf-json"))
    implementation(project(":recordbuf-avro"))
    implementation(libs.jspecify)
    implementation(libs.protobuf)

    errorprone(libs.nullaway)
    errorprone(libs.error.prone.core)
}

// The Avro datum codec and the workload builders the wrapper benchmarks use too, compiled here from where it is committed.
tasks.named<JavaCompile>("compileJmhJava") {
    source(fileTree("../benchmarks/src/jmh/java") {
        include("**/AvroDatumCodec.java", "**/Workloads.java")
    })
    options.errorprone {
        disableAllChecks = true
    }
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

// Error Prone and NullAway on the generated .rec output (mirrors benchmarks). Avro's SpecificCompiler
// classes are third-party code and, with the protobuf-java reference, stay out of scope.
tasks.named<JavaCompile>("compileJava") {
    options.errorprone {
        error("UnnecessarilyFullyQualified")
        curatedErrorProneChecks.forEach { error(it) }
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        // The generated converters' Map<String, _> to Map<CharSequence, _> boundary: the keys are
        // Strings, so the check is a false positive on generated output.
        disable("UndefinedEquals")
        excludedPaths =
            ".*/recordbuf/main/protobuf-java/.*|.*Avro.java|.*RecordbufUnknownField.java|" +
                ".*RecordbufOneofValue.java|.*RecordbufDynamicWkt.java|.*avro/wkt/.*"
    }
}
