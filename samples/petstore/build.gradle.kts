import com.diffplug.gradle.spotless.SpotlessExtension
import org.springframework.boot.gradle.plugin.SpringBootPlugin

// An ordinary Spring Boot project, plus the recordbuf Gradle plugin, which generates the records from
// the protos and puts the generated sources and the GraphQL schema on the classpath.
plugins {
    java
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spotless)
    // No version: settings.gradle.kts includes the plugin build from this repository.
    id("io.github.bijnagte.recordbuf")
}

group = "io.github.bijnagte.petstore"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))

    // recordbuf: the generated records call into the runtime; JSON and Avro are default-on
    // bindings, so their support libraries must be on the compile classpath too.
    implementation(libs.recordbuf.runtime)
    implementation(libs.recordbuf.json)
    implementation(libs.recordbuf.avro)
    // The GraphQL bridge's runtime. Generated wiring needs it, and it brings graphql-java.
    implementation(libs.recordbuf.graphql)
    // The gRPC stubs recordbuf generates for the proto's services run on this module (it brings
    // grpc-java). Generation is on by default for any file that declares a service.
    implementation(libs.recordbuf.grpc)
    implementation(libs.jspecify)
    // The generated codecs read and write the wire format with protobuf-java.
    implementation(libs.protobuf.java)

    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-grpc-server")
    // With grpc-services present, Spring serves gRPC reflection; it reads the descriptors the
    // generated stubs embed, so grpcurl can list and call the services.
    implementation("io.grpc:grpc-services")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-graphql")
    // Only apps that serve federation entities need this: it adds _entities and _service.
    implementation(libs.federation.graphql.java.support)
    // Serves the OpenAPI document of the REST endpoints at /v3/api-docs, and Swagger UI.
    implementation(libs.springdoc.openapi.starter.webmvc.ui)

    testImplementation("io.grpc:grpc-inprocess")
    // Prints the proto3 JSON the docs site compares with the records' own JSON.
    testImplementation("com.google.protobuf:protobuf-java-util")
    // Checks real responses against the served OpenAPI schemas.
    testImplementation(libs.json.schema.validator)
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-graphql-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The generator comes from recordbufGenerator, whose default is the generator release matching the
// plugin version. Here settings.gradle.kts includes the repository build, which substitutes the
// in-repo generator for that coordinate, so the sample always runs the current generator.
recordbuf {
    sourceSets {
        named("main") {
            // The pet store proto is shared by every sample under samples/.
            srcDir("../proto")
            // GraphQL comes from this setting, not from a file option: the proto is shared with
            // samples that do not serve GraphQL. The generated schema
            // (graphql/<java package path>/petstore.graphqls) lands in the resources, where Spring
            // for GraphQL scans for graphql/**/*.graphqls. The test-only legacy proto
            // (src/test/proto) stays without it.
            graphql = true
            // The JSON Schema of the records' Jackson JSON
            // (jsonschema/<java package path>/petstore.schema.json, also in the resources). It is
            // what openapi/OpenApiConfig serves as the OpenAPI document's component schemas.
            jsonSchema = true
        }
    }
}

sourceSets {
    test {
        java {
            // The black-box scenario suite shared by every sample: this sample serves every
            // transport, so it compiles all four directories. See ../scenarios/README.md.
            srcDir("../scenarios/src/common/java")
            srcDir("../scenarios/src/rest/java")
            srcDir("../scenarios/src/grpc/java")
            srcDir("../scenarios/src/graphql/java")
        }
    }
}

spotless {
    java {
        target("src/**/*.java")
        googleJavaFormat(libs.versions.google.java.format.get())
    }
}

// Spotless only formats files inside its own project directory, so the shared scenario sources get a
// Gradle project of their own that carries nothing but the formatter. check and spotlessApply here
// run it too, so this build formats and checks the suite along with the sample.
project(":scenarios") {
    apply(plugin = "com.diffplug.spotless")
    repositories {
        mavenCentral()
    }
    extensions.configure<SpotlessExtension> {
        java {
            target("src/**/*.java")
            googleJavaFormat(libs.versions.google.java.format.get())
        }
    }
}
tasks.named("check") {
    dependsOn(":scenarios:spotlessCheck")
}
tasks.named("spotlessApply") {
    dependsOn(":scenarios:spotlessApply")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

// Calls a running pet store over gRPC: ./gradlew runGrpcClient
tasks.register<JavaExec>("runGrpcClient") {
    group = "application"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "io.github.bijnagte.petstore.grpc.ExampleClient"
}
