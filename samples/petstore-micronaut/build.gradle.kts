import com.diffplug.gradle.spotless.SpotlessExtension
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.TimeUnit

// An ordinary Micronaut project, plus the recordbuf Gradle plugin, which generates the records from
// the protos and puts the generated sources, the GraphQL schema and the native-image metadata on the
// classpath.
plugins {
    java
    alias(libs.plugins.micronaut.application)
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

micronaut {
    version(libs.versions.micronaut.platform.get())
    runtime("netty")
    testRuntime("junit5")
    processing {
        incremental(true)
        annotations("io.github.bijnagte.petstore.*")
    }
}

// Opt-in: -Pserde swaps Jackson databind for Micronaut Serde, generates the records with the
// micronautSerde setting (Micronaut Serialization, micronaut-serde) and compiles src/serde/java (the
// Serde beans and the exception handler). The default build is unchanged. See SERDE.md.
val serdeMode = project.hasProperty("serde")

application {
    mainClass = "io.github.bijnagte.petstore.Application"
}

dependencies {
    // Keeps every io.grpc artifact on the version recordbuf-grpc builds against (see the catalog).
    implementation(platform(libs.grpc.bom))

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

    // JSON through Jackson databind, not Micronaut Serde, so recordbuf's RecordbufJsonModule
    // (Jackson annotations on the generated records) applies.
    if (serdeMode) {
        implementation("io.micronaut.serde:micronaut-serde-jackson")
        annotationProcessor("io.micronaut.serde:micronaut-serde-processor")
        testAnnotationProcessor("io.micronaut.serde:micronaut-serde-processor")
    } else {
        implementation("io.micronaut:micronaut-jackson-databind")
    }
    // Writes the OpenAPI document of the REST controllers at compile time (see openapi/OpenApiController).
    annotationProcessor("io.micronaut.openapi:micronaut-openapi")
    compileOnly("io.micronaut.openapi:micronaut-openapi-annotations")
    implementation("io.micronaut.graphql:micronaut-graphql")
    implementation("io.micronaut.grpc:micronaut-grpc-server-runtime")
    // Serves gRPC server reflection from the descriptors the generated stubs embed.
    implementation("io.grpc:grpc-services")
    // Validation: Hibernate Validator used directly as a Jakarta Validator (see README.md).
    implementation(libs.hibernate.validator)
    // Hibernate Validator evaluates message expressions with Jakarta EL.
    runtimeOnly(libs.expressly)
    // Only apps that serve federation entities need this: it adds _entities and _service.
    implementation(libs.federation.graphql.java.support)

    runtimeOnly("ch.qos.logback:logback-classic")

    testImplementation("io.grpc:grpc-inprocess")
    // Checks real responses against the served OpenAPI schemas (OpenApiScenarios).
    testImplementation(libs.json.schema.validator)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The generator comes from recordbufGenerator, whose default is the generator release matching the
// plugin version. Here settings.gradle.kts includes the repository build, which substitutes the
// in-repo generator for that coordinate, so the sample always runs the current generator.
recordbuf {
    // GraphQL comes from this setting, not from a file option: the proto is shared with samples that
    // do not serve GraphQL. The generated schema (graphql/<java package path>/petstore.graphqls) lands
    // in the resources, where the GraphQL bean (GraphQlConfig) reads it.
    graphql = true
    // GraalVM native-image metadata for the generated records and Avro wrappers (see "Native" in the
    // README). It lands in the resources (META-INF/native-image/recordbuf-generated/**), and
    // native-image reads it from the class path.
    nativeImage = true
    // The JSON Schema of the records' Jackson JSON
    // (jsonschema/<java package path>/petstore.schema.json, also in the resources). It is what
    // openapi/OpenApiController serves as the OpenAPI document's component schemas.
    jsonSchema = true
    // Experimental: shapes the generated Jackson surface for Micronaut Serde (no serializer or
    // null-handling attributes its processor rejects, a @JsonClassDescription on each record, a
    // visible jsonExtras, a nullable creator collection). See SERDE.md.
    if (serdeMode) {
        micronautSerde = true
    }
    sourceSets {
        named("main") {
            // The pet store proto is shared by every sample under samples/.
            srcDir("../proto")
            if (serdeMode) {
                // Sealed messages, for SealedSerdeTest.
                srcDir("src/serde/proto")
            }
        }
    }
}

sourceSets {
    main {
        if (serdeMode) {
            java {
                srcDir("src/serde/java")
            }
        }
    }
    test {
        java {
            // The black-box scenario suite shared by every sample: this sample serves every
            // transport, so it compiles all four directories. See ../scenarios/README.md.
            srcDir("../scenarios/src/common/java")
            srcDir("../scenarios/src/rest/java")
            srcDir("../scenarios/src/grpc/java")
            srcDir("../scenarios/src/graphql/java")
            if (serdeMode) {
                srcDir("src/serdeTest/java")
            }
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

// The External*ScenariosIT classes need a running app, so the JVM test task leaves them out. They run
// in nativeScenarioTest, against the native executable. See README.md (Native).
tasks.named<Test>("test") {
    exclude("**/External*ScenariosIT.class")
}

// Native image: Micronaut's plugin applies the GraalVM native build tools. The JDK that builds the image is
// the one GRAALVM_HOME names (GraalVM for JDK 25), not a toolchain search, and not the JDK that runs Gradle.
graalvmNative {
    toolchainDetection = false
    binaries {
        named("main") {
            imageName = "petstore-micronaut"
        }
    }
}

// Not part of check or build (no GraalVM is needed locally): builds the native executable, launches
// it on free HTTP and gRPC ports, runs the External*ScenariosIT classes against it, and stops it.
val nativeExecutable = layout.buildDirectory.file("native/nativeCompile/petstore-micronaut")
val nativeAppLog = layout.buildDirectory.file("native-scenarios/app.log")

/** The running native executable, shared by nativeScenarioTest and stopNativeApp. */
class NativeApp {
    var process: Process? = null
    var httpPort = 0
    var grpcPort = 0
}
val nativeApp = NativeApp()

fun freePort(): Int = ServerSocket(0).use { it.localPort }

val stopNativeApp = tasks.register("stopNativeApp") {
    doLast {
        val process = nativeApp.process
        if (process != null) {
            process.destroy()
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor()
            }
            nativeApp.process = null
        }
    }
}

tasks.register<Test>("nativeScenarioTest") {
    group = "verification"
    description = "Runs the External*ScenariosIT scenarios against the native executable (needs GraalVM, see README.md)."
    dependsOn("nativeCompile")
    finalizedBy(stopNativeApp)
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter {
        includeTestsMatching("*.External*ScenariosIT")
        isFailOnNoMatchingTests = true
    }
    outputs.upToDateWhen { false }

    doFirst {
        nativeApp.httpPort = freePort()
        nativeApp.grpcPort = freePort()
        val log = nativeAppLog.get().asFile
        log.parentFile.mkdirs()
        val builder = ProcessBuilder(
            nativeExecutable.get().asFile.absolutePath,
            "-Dmicronaut.server.port=${nativeApp.httpPort}",
            "-Dgrpc.server.port=${nativeApp.grpcPort}")
        builder.redirectErrorStream(true)
        builder.redirectOutput(log)
        val process = builder.start()
        nativeApp.process = process
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        var ready = false
        val client = HttpClient.newHttpClient()
        // A probe that gets no answer within 2 s counts as "not ready yet" (HttpTimeoutException is an
        // IOException), so one hung connection cannot outlast the overall deadline.
        val request = HttpRequest.newBuilder(URI.create("http://localhost:${nativeApp.httpPort}/pets"))
            .timeout(Duration.ofSeconds(2)).GET().build()
        while (!ready && process.isAlive && System.nanoTime() < deadline) {
            try {
                client.send(request, HttpResponse.BodyHandlers.discarding())
                ready = true
            } catch (e: java.io.IOException) {
                Thread.sleep(100)
            }
        }
        if (!ready) {
            throw GradleException("The native executable did not answer GET /pets; see $log")
        }
        // gRPC listens on its own port and may open after HTTP: wait for it with the same deadline.
        var grpcReady = false
        while (!grpcReady && process.isAlive && System.nanoTime() < deadline) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("localhost", nativeApp.grpcPort), 2000)
                }
                grpcReady = true
            } catch (e: java.io.IOException) {
                Thread.sleep(100)
            }
        }
        if (!grpcReady) {
            throw GradleException("The native executable did not open its gRPC port ${nativeApp.grpcPort}; see $log")
        }
        systemProperty("petstore.http.url", "http://localhost:${nativeApp.httpPort}")
        systemProperty("petstore.grpc.host", "localhost")
        systemProperty("petstore.grpc.port", nativeApp.grpcPort.toString())
        systemProperty("petstore.subscriptions", "graphql-ws")
    }
}

if (serdeMode) {
    // The serde environment switches off the beans that exist only for Jackson (JsonConfig).
    tasks.withType<Test>().configureEach {
        systemProperty("micronaut.environments", "serde")
    }
    tasks.named<JavaExec>("run") {
        systemProperty("micronaut.environments", "serde")
    }
}
