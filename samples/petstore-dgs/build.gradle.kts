import com.diffplug.gradle.spotless.SpotlessExtension
import org.springframework.boot.gradle.plugin.SpringBootPlugin

// An ordinary Spring Boot + Netflix DGS project, plus the recordbuf Gradle plugin, which generates
// the records from the protos and puts the generated sources and the GraphQL schema on the classpath.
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
    // The DGS BOM manages every DGS artifact (and imports the Spring Boot BOM too).
    implementation(platform(libs.dgs.platform.dependencies))

    // recordbuf: the generated records call into the runtime and the JSON support (default-on),
    // and the generated wiring calls into the GraphQL runtime, which brings graphql-java. The
    // generator is run with grpc and avro off, so neither runtime is needed.
    implementation(libs.recordbuf.runtime)
    implementation(libs.recordbuf.json)
    implementation(libs.recordbuf.graphql)
    implementation(libs.jspecify)
    // The generated codecs read and write the wire format with protobuf-java.
    implementation(libs.protobuf.java)

    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation(libs.dgs.starter)
    // Only apps that serve federation entities need this: it adds _entities and _service.
    implementation(libs.federation.graphql.java.support)

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The generator comes from recordbufGenerator, whose default is the generator release matching the
// plugin version. Here settings.gradle.kts includes the repository build, which substitutes the
// in-repo generator for that coordinate, so the sample always runs the current generator.
recordbuf {
    // GraphQL comes from this setting, not from a file option: the proto is shared with samples
    // that do not serve GraphQL. The generated schema (graphql/<java package path>/petstore.graphqls)
    // lands in the resources, where the DGS schema locations (application.properties) find it. This
    // sample serves no gRPC and keeps no Avro event log, so those two generators are off and only the
    // records, their codecs, the JSON support, the schema and the wiring are generated.
    graphql = true
    grpc = false
    avro = false
    sourceSets {
        named("main") {
            // The pet store proto is shared by every sample under samples/.
            srcDir("../proto")
        }
    }
}

sourceSets {
    test {
        java {
            // The black-box scenario suite shared by every sample: this sample serves GraphQL
            // only, so it compiles the common and graphql directories and no REST or gRPC
            // scenario. See ../scenarios/README.md.
            srcDir("../scenarios/src/common/java")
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
