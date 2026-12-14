import com.diffplug.gradle.spotless.SpotlessExtension
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.gradle.process.ExecOperations

// An ordinary Quarkus project, plus the recordbuf Gradle plugin, which generates the records from the
// protos and puts the generated sources and the native-image metadata on the classpath.
plugins {
    java
    alias(libs.plugins.quarkus)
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

// protobuf-java, whose jar carries the well-known types (timestamp.proto) that protoc needs to write
// the descriptor sets for PetStoreProtoShapeTest (see protoShapeDescriptors below).
val shapeProtoImports = configurations.create("shapeProtoImports") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    implementation(platform(libs.quarkus.bom))
    // Keeps every io.grpc artifact on the version recordbuf-grpc builds against (see the catalog).
    implementation(platform(libs.grpc.bom))

    // recordbuf: the generated records call into the runtime; JSON and Avro are default-on
    // bindings, so their support libraries must be on the compile classpath too. There is no
    // recordbuf-graphql: this sample does not use the generated schema (SmallRye is code-first).
    implementation(libs.recordbuf.runtime)
    implementation(libs.recordbuf.json)
    implementation(libs.recordbuf.avro)
    // The gRPC stubs recordbuf generates for the proto's services run on this module (it brings
    // grpc-java). Generation is on by default for any file that declares a service.
    implementation(libs.recordbuf.grpc)
    implementation(libs.jspecify)
    // The generated codecs read and write the wire format with protobuf-java.
    implementation(libs.protobuf.java)

    implementation("io.quarkus:quarkus-arc")
    // REST with Jackson. Quarkus 4's Jackson is Jackson 3, the line recordbuf-json targets.
    implementation("io.quarkus:quarkus-rest-jackson")
    implementation("io.quarkus:quarkus-grpc")
    implementation("io.quarkus:quarkus-smallrye-graphql")
    implementation("io.quarkus:quarkus-hibernate-validator")
    // Serves gRPC server reflection from the descriptors the generated stubs embed.
    implementation("io.grpc:grpc-services")

    shapeProtoImports(libs.protobuf.java)

    testImplementation("io.quarkus:quarkus-junit")
    testImplementation("io.grpc:grpc-inprocess")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The generator comes from recordbufGenerator, whose default is the generator release matching the
// plugin version. Here settings.gradle.kts includes the repository build, which substitutes the
// in-repo generator for that coordinate, so the sample always runs the current generator.
recordbuf {
    // No graphql: SmallRye GraphQL is code-first and reads the records, so the generated schema and
    // wiring are not used here.
    // GraalVM native-image metadata for the generated records and Avro wrappers (see "Native" in the
    // README). It lands in the resources (META-INF/native-image/recordbuf-generated/**), and
    // native-image reads it from the class path.
    nativeImage = true
    sourceSets {
        named("main") {
            // This sample's copy of the pet store proto (the shared one is samples/proto, with the
            // same shapes and no SmallRye annotations; PetStoreProtoShapeTest compares them). It
            // lives outside src/main/proto on purpose: Quarkus's own gRPC code generation scans
            // that directory, and recordbuf generates the gRPC stubs here instead.
            setSrcDirs(listOf("src/main/recordbuf-proto"))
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

/**
 * Has protoc write a descriptor set (with its imports) for the shared pet store proto and for this
 * sample's copy, which PetStoreProtoShapeTest compares. The recordbuf plugin writes no descriptor
 * sets, so this task runs the protoc it resolves through recordbufProtoc itself.
 */
abstract class ProtoShapeDescriptors : DefaultTask() {
    /** The protoc executable, from the recordbufProtoc configuration. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val protoc: ConfigurableFileCollection

    /** Import roots besides each proto directory: the options proto and the well-known types. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val includeDirs: ConfigurableFileCollection

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sharedProtoDir: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val quarkusProtoDir: DirectoryProperty

    @get:OutputFile
    abstract val sharedDescriptor: RegularFileProperty

    @get:OutputFile
    abstract val quarkusDescriptor: RegularFileProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun describe() {
        // A file in the Gradle cache is not executable: run a copy that is.
        val source = protoc.singleFile
        val executable = File(temporaryDir, source.name)
        source.copyTo(executable, overwrite = true)
        executable.setExecutable(true)
        describe(executable, sharedProtoDir.get().asFile, sharedDescriptor.get().asFile)
        describe(executable, quarkusProtoDir.get().asFile, quarkusDescriptor.get().asFile)
    }

    private fun describe(executable: File, protoDir: File, descriptor: File) {
        val protos = protoDir.walk()
            .filter { it.isFile && it.extension == "proto" }
            .map { it.relativeTo(protoDir).invariantSeparatorsPath }
            .sorted()
            .toList()
        descriptor.parentFile.mkdirs()
        execOperations.exec {
            executable(executable.absolutePath)
            args("-I${protoDir.absolutePath}")
            args(includeDirs.files.map { "-I${it.absolutePath}" })
            args("--include_imports", "--descriptor_set_out=${descriptor.absolutePath}")
            args(protos)
        }
    }
}

val shapeWellKnownTypes = tasks.register<Sync>("shapeWellKnownTypes") {
    description = "Extracts the well-known type protos from the protobuf-java jar."
    from({ shapeProtoImports.map { zipTree(it) } }) {
        include("google/protobuf/*.proto")
    }
    into(layout.buildDirectory.dir("shape/include"))
}

val protoShapeDescriptors = tasks.register<ProtoShapeDescriptors>("protoShapeDescriptors") {
    description = "Writes the descriptor sets PetStoreProtoShapeTest compares."
    protoc.from(configurations.named("recordbufProtoc"))
    includeDirs.from(file("../../options/src/main/proto"), shapeWellKnownTypes)
    sharedProtoDir = file("../proto")
    quarkusProtoDir = file("src/main/recordbuf-proto")
    sharedDescriptor = layout.buildDirectory.file("shape/shared.desc")
    quarkusDescriptor = layout.buildDirectory.file("shape/quarkus.desc")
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
    // PetStoreProtoShapeTest compares these two descriptor sets, which protoc writes from this
    // sample's proto and from the shared one.
    dependsOn(protoShapeDescriptors)
    systemProperty("petstore.shape.shared", layout.buildDirectory.file("shape/shared.desc").get().asFile.path)
    systemProperty("petstore.shape.quarkus", layout.buildDirectory.file("shape/quarkus.desc").get().asFile.path)
    systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager")
}

// The External*ScenariosIT classes need a running app, so the JVM test task leaves them out. They run
// in nativeScenarioTest, against the native executable. See README.md (Native).
tasks.named<Test>("test") {
    exclude("**/External*ScenariosIT.class")
}

// Native image. quarkusBuild builds the native executable when quarkus.native.enabled is true, and
// the JDK that builds it is the one GRAALVM_HOME names (GraalVM for JDK 25), not the JDK that runs
// Gradle. Only a build that asks for nativeScenarioTest turns that on, so check and build never
// need GraalVM; an ordinary build still packages the JVM app.
gradle.taskGraph.whenReady {
    if (hasTask(":nativeScenarioTest")) {
        quarkus.quarkusBuildProperties.put("quarkus.native.enabled", "true")
    }
}

// Not part of check or build: builds the native executable, launches it on a free port (Quarkus 4
// serves HTTP, GraphQL and gRPC on the same one), runs the External*ScenariosIT classes against it,
// and stops it.
val nativeExecutable = layout.buildDirectory.file("${project.name}-${project.version}-runner")
val nativeAppLog = layout.buildDirectory.file("native-scenarios/app.log")

/** The running native executable, shared by nativeScenarioTest and stopNativeApp. */
class NativeApp {
    var process: Process? = null
    var port = 0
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
    dependsOn("quarkusBuild")
    finalizedBy(stopNativeApp)
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter {
        includeTestsMatching("*.External*ScenariosIT")
        isFailOnNoMatchingTests = true
    }
    outputs.upToDateWhen { false }

    doFirst {
        nativeApp.port = freePort()
        val log = nativeAppLog.get().asFile
        log.parentFile.mkdirs()
        val builder = ProcessBuilder(
            nativeExecutable.get().asFile.absolutePath,
            "-Dquarkus.http.port=${nativeApp.port}")
        builder.redirectErrorStream(true)
        builder.redirectOutput(log)
        val process = builder.start()
        nativeApp.process = process
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        var ready = false
        val client = HttpClient.newHttpClient()
        // A probe that gets no answer within 2 s counts as "not ready yet" (HttpTimeoutException is an
        // IOException), so one hung connection cannot outlast the overall deadline.
        val request = HttpRequest.newBuilder(URI.create("http://localhost:${nativeApp.port}/pets"))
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
        systemProperty("petstore.http.url", "http://localhost:${nativeApp.port}")
        systemProperty("petstore.grpc.host", "localhost")
        systemProperty("petstore.grpc.port", nativeApp.port.toString())
        systemProperty("petstore.subscriptions", "graphql-ws")
    }
}
