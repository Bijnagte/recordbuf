import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
    // Activates the default Error Prone check set; NullAway is added via the
    // `errorprone` configuration below (mirrors :recordbuf-graphql).
    alias(libs.plugins.gradle.errorprone)
}

group = "io.github.bijnagte.recordbuf"

java {
    // Pin the JDK via toolchain, matching the other modules (Temurin 25).
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // JSpecify nullability annotations (mirrors :recordbuf-graphql).
    compileOnly(libs.jspecify)

    errorprone(libs.nullaway)
    errorprone(libs.error.prone.core)

    // grpc-java is PART of this module's API: the generated <Service>Grpc classes extend its stub
    // base types, bind through ServerCalls/ClientCalls and build its MethodDescriptors.
    api(libs.grpc.api)
    api(libs.grpc.stub)
    constraints {
        // The -android jar, as grpc-java has it; a -jre one an app has still wins.
        api("com.google.guava:guava:${libs.versions.guava.get()}-android") { because("advisory in the version grpc-java brings") }
    }
    // The reflection descriptor-supplier interfaces (ProtoFileDescriptorSupplier and friends) that
    // ProtoReflectionService looks for on a service's schema descriptor.
    implementation(libs.grpc.protobuf)

    // ProtobufMarshaller, ProtobufMessage and the well-known-type codecs the marshallers use.
    api(project(":recordbuf-runtime"))

    testImplementation(libs.jspecify)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

// Configure Error Prone + NullAway, mirroring :recordbuf-graphql. OnlyNullMarked=true
// restricts NullAway to our @NullMarked package.
tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        error("UnnecessarilyFullyQualified")
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        // SUGGESTION-tier EP checks escalated to error (experimental in EP 2.51.0; the
        // error(...) calls both enable each check and make it build-failing under -Werror).
        error("ConstantField")
        error("FieldCanBeFinal")
        error("FieldCanBeLocal")
        error("FieldCanBeStatic")
        error("MethodCanBeStatic")
        error("MissingBraces")
        error("MixedArrayDimensions")
        error("MultiVariableDeclaration")
        error("MultipleTopLevelClasses")
        error("PublicApiNamedStreamShouldReturnStream")
        error("SwitchDefault")
        error("SymbolToString")
        error("ThrowsUncheckedException")
        error("TypeParameterNaming")
        error("TypeToString")
        error("UnnecessaryBoxedAssignment")
        error("UnnecessaryBoxedVariable")
        error("UseEnumSwitch")
        error("VarWithPrimitive")
    }
}
