import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
    // Activates the default Error Prone check set; NullAway is added via the
    // `errorprone` configuration below (mirrors :recordbuf-json).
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
    // JSpecify nullability annotations (mirrors :recordbuf-json).
    compileOnly(libs.jspecify)

    // NullAway runs as an Error Prone check (mirrors :recordbuf-json / :recordbuf-runtime).
    errorprone(libs.nullaway)
    errorprone(libs.error.prone.core)

    // graphql-java is PART of this module's API: generated wiring implements GraphQlFileWiring
    // against RuntimeWiring, DataFetchingEnvironment, DataLoader and friends.
    api(libs.graphql.java)

    // Jackson is mandatory for GraphQL-enabled files: the JSON scalar converts Jackson nodes
    // (dynamic well-known types) and leaf rendering matches the Jackson surface.
    api(project(":recordbuf-json"))

    // Format registry and holder types (Bytes, Unwrapable) the generated wiring uses.
    api(project(":recordbuf-runtime"))

    // Apollo Federation support for graphql-java: only RecordbufGraphQl.federated(...) touches
    // it, so it is compileOnly. Apps that serve federation entities add it themselves.
    compileOnly(libs.federation.graphql.java.support)

    testImplementation(libs.jspecify)
    testImplementation(libs.federation.graphql.java.support)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

// Configure Error Prone + NullAway, mirroring :recordbuf-json. OnlyNullMarked=true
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
