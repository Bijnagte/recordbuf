// net.ltgt.gradle.errorprone: brings the `options.errorprone { … }` DSL into
// scope for the `JavaCompile` tasks below (required in *.gradle.kts scripts).
import net.ltgt.gradle.errorprone.errorprone
import org.jreleaser.model.Active
import org.jreleaser.model.api.deploy.maven.MavenCentralMavenDeployer

plugins {
    java
    application
    jacoco
    // Activates the default Error Prone check set; NullAway is added via the
    // `errorprone` configuration below. The plugin auto-forks javac and adds
    // the --add-exports/--add-opens JEP 396 needs (JDK 16+), so NullAway's
    // scope flag reaches error-prone correctly. NullAway options are passed
    // through the blessed `options.errorprone { … }` DSL -- NOT as raw
    // `compilerArgs.add("-XepOpt:…")`, which hand-feeds the flag to javac and
    // is rejected as "invalid flag" on this plugin/toolchain combo.
    // Version comes from the catalog via `alias` (libs.plugins.gradle.errorprone).
    alias(libs.plugins.gradle.errorprone)
    // Compiles recordbuf_options.proto to Java, so the model loader reads the recordbuf options as
    // typed extensions. The version is pinned inline, not in libs.versions.toml.
    id("com.google.protobuf") version "0.10.1"
    // Builds the executable fat jar (`shadowJar`); see the end of this file.
    alias(libs.plugins.shadow)
    // Builds the jlink runtime zips and creates the GitHub release; see the end of this file.
    alias(libs.plugins.jreleaser)
}

java {
    // Pin the JDK via toolchain, not sourceCompatibility/targetCompatibility. Gradle reuses the
    // active Temurin 25 without a separate install.
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // Protobuf runtime: used by the plugin (FileDescriptorProto) to parse the CodeGeneratorRequest,
    // and on the generated code's classpath (CodedInputStream/CodedOutputStream). 4.36.2 matches
    // the protoc 36.2 that generated PluginProtos.java.
    implementation(libs.protobuf)

    // The pure-Java, proto-agnostic Java-source AST the generator renders through
    // (bijnagte.recordbuf.codegen.source). implementation, not api: the emitted .rec code stays
    // dependency-free.
    implementation(project(":recordbuf-codegen"))

    // The json module (bijnagte.recordbuf.json) hosts the temporal (de)serializers that a generated
    // record's temporal field references. The generator resolves them (JavaTimeTemporal.forType) at
    // annotation-emit time, so :recordbuf-json must be on the plugin's classpath to read the Class
    // constants. implementation, not api, like :recordbuf-codegen: the emitted .rec code stays
    // dependency-free, and its consumer pulls :recordbuf-json in transitively.
    implementation(project(":recordbuf-json"))

    // Avro's specific-record compiler, generation-time only. The plugin runs SpecificCompiler
    // in-process over the per-file .avsc it emits, reads back the generated XSpecific.java, and
    // emits it as a CodeGeneratorResponse.File alongside the .avsc and the XAvro converter. One
    // protoc invocation writes everything to the same output dir, with no build-system task. This
    // puts avro-compiler (with its transitive Velocity and Jackson) on the plugin's main classpath,
    // a deliberate one-way coupling. The generated .rec code stays dependency-free; avro core
    // remains the only runtime dependency of the consumed types.
    implementation(libs.avro.compiler)

    constraints {
        implementation(libs.jackson2.core) { because("advisories in the version Avro brings") }
        implementation(libs.jackson2.databind) { because("advisories in the version Avro brings") }
        implementation("com.google.guava:guava:${libs.versions.guava.get()}-jre") { because("advisory in the version google-java-format brings") }
    }
    // Jackson: the .avsc schema is built as a Jackson JSON tree and serialized via its pretty
    // printer in AvroSchemaGenerator; tests parse the emitted .avsc back with the same ObjectMapper
    // and assert structurally rather than by brittle string matching. It is already on the plugin's
    // classpath transitively via avro-compiler (2.22.1); declared explicit to name the generator's
    // direct use. The generated .rec output stays dependency-free; this is a generator concern.
    implementation(libs.jackson.databind)
    // graphql-java's language AST (graphql.language.*) and AstPrinter: GraphQlSchemaGenerator builds
    // a file's SDL as a Document and prints it, instead of concatenating text. Generation-time
    // only: the generated .rec surface never references it, and the generated GraphQL *wiring*
    // class compiles against it from the consumer's own :recordbuf-graphql dependency.
    implementation(libs.graphql.java)
    // JSpecify nullability annotations. compileOnly because the generated
    // record/codec types (independent modules) pull JSpecify transitively.
    compileOnly(libs.jspecify)

    // Google Java Format: the generator-side default Formatter that the plugin's rendered source
    // passes through. It is generation-time only, so implementation is not api and the generated
    // .rec surface stays dependency-free. GJF pokes com.sun.tools.javac.* reflectively, so
    // --add-exports jdk.compiler/... is required whenever its code runs (the shared `gjfJvmArgs`
    // set, wired onto the test and launched JVMs below).
    implementation(libs.google.java.format)
    // SLF4J: the generator-side logging the plugin's internal diagnostics run through (Main's
    // request handling, CodeGenerator's per-file generation). `slf4j-simple` is the binding: its
    // ONLY output channel is stderr, so it can never touch the protoc plugin's stdout
    // CodeGeneratorResponse protocol; its default level INFO keeps the launched plugin quiet
    // (development debug is -Dorg.slf4j.simpleLogger.defaultLogLevel=debug). runtimeOnly because
    // the sources only import the API; the binding still ships in installDist's lib/ and on the
    // test runtime classpath.
    // Generator-only: the generated .rec surface stays dependency-free.
    // picocli -- the standalone CLI (generate / verify) that Main dispatches to when it is run with arguments
    // instead of as a protoc plugin. Generator-only: the generated .rec surface never sees it.
    implementation(libs.picocli)
    // recordbuf_options.proto as a classpath resource (the module is resource-only). The CLI extracts it to its
    // include directory so `import "recordbuf_options.proto";` resolves without any -I flag.
    implementation(project(":recordbuf-options"))
    // The same proto compiled to Java (package `recordbuf`): the typed option extensions the model loader reads.
    protobuf(project(":recordbuf-options"))
    implementation(libs.slf4j.api)
    runtimeOnly(libs.slf4j.simple)

    // Record-builder generates <Record>With interfaces for the plugin's OWN
    // model records (Field/Message/Enum/ProtoFile/EnumConstant), NOT for
    // generated user-facing output (that stays dependency-free). core carries
    // the @RecordBuilder/@RecordBuilder.* annotations onto the compile classpath;
    // processor is the annotation processor itself.
    compileOnly(libs.record.builder.core)
    annotationProcessor(libs.record.builder.processor)

    // NullAway runs as an Error Prone check: it registers via the errorprone
    // configuration (the net.ltgt.errorprone plugin puts that configuration on
    // the annotation-processor path of every compile task). error-prone-core
    // is on the plugin path so Error Prone itself loads; nullaway is the
    // nullness check we actually care about. JSpecify (via its transitive dep
    // on nullaway) provides the @NullMarked / @Nullable annotations NullAway
    // honors; JSpecifyMode is NOT a flag we set (0.14.x auto-detects it).
    errorprone(libs.nullaway)
    errorprone(libs.error.prone.core)

    // JUnit Jupiter + plain assertions only (the plugin/model tests).
    // Avro core is a test-only dependency here: the schema emitter (AvroSchemaGenerator) is
    // unit-tested against Avro's own parser, so a generated .avsc is guaranteed to be valid schema
    // JSON that the runtime bridge and SpecificCompiler can consume.
    testImplementation(libs.avro)

    testImplementation(project(":recordbuf-runtime"))

    // The wrapper tests compile the generated Avro wrappers in-process against the wrapper runtime
    // (RecordWrapper, WrapperWire, WrapperValues) and compare them with the native mode's output.
    testImplementation(project(":recordbuf-avro"))

    // The GraphQL bridge's schema generator is tested against graphql-java's own SDL parser, so an
    // emitted .graphqls is guaranteed parseable and, together with the runtime's shared scalars
    // resource, buildable into a schema. :recordbuf-graphql supplies that resource and the runtime
    // types (Scalars, Edges, EntityHandler, ...) the generated wiring is compiled and run against.
    testImplementation(project(":recordbuf-graphql"))

    // The gRPC bridge's generated <Service>Grpc classes are compiled and called in-process against
    // the :recordbuf-grpc runtime they target.
    testImplementation(project(":recordbuf-grpc"))
    testImplementation(libs.grpc.inprocess)

    // The JSON Schema bridge's composite definitions are validated against flat Jackson JSON with the
    // same networknt validator (Jackson 3 line) the fixtures' golden validation uses.
    testImplementation(libs.json.schema.validator)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    // Optional scalar @Nullable support needs JSpecify on the test classpath, so that
    // assertCompilesWithRuntime (which compiles against the test runtime classpath) resolves the
    // @Nullable annotation emitted in the generated record header.
    testImplementation(libs.jspecify)
}

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:${libs.versions.protobuf.get()}" }
}

// The --add-exports jdk.compiler/... set google-java-format 2.0.0 needs on this project's JDK 25
// toolchain. GJF's `Formatter.formatSource` parses source into a com.sun.tools.javac compiler tree
// (JEP 396 module boundary), so the JVM that runs GJF (the generator's `test` JVM and the launched
// plugin, `run`/`installDist`) must export these packages. The whole tree is exported rather than a
// minimal subset, because GJF's cleanup phase can reach `comp`/`jvm`/`model` when re-parsing
// certain source shapes, and the set is sensitive to the exact shape parsed. Add a package here
// only if a new shape triggers an `IllegalAccessError` naming it.
val javacPackages =
    listOf(
        "",
        "api",
        "main",
        "tree",
        "util",
        "file",
        "code",
        "parser",
        "comp",
        "jvm",
        "model",
        "resources",
        "platform",
    )

val gjfJvmArgs: List<String> =
    javacPackages
        .map { "--add-exports=jdk.compiler/com.sun.tools.javac${if (it.isEmpty()) "" else "." + it}=ALL-UNNAMED" }
        .toList()

application {
    mainClass = "bijnagte.recordbuf.plugin.Main"
    applicationName = "protoc-gen-recordbuf"
    // applicationDefaultJvmArgs is baked into `run` and into the `installDist` launcher script, so
    // the launched plugin JVM exports the GJF set the plugin's formatter needs at runtime.
    applicationDefaultJvmArgs = gjfJvmArgs
}

// `META-INF/recordbuf/jvm.args`: the `--add-exports` set as a classpath resource, one argument per line, written
// from `gjfJvmArgs`. Build-tool plugins read it from the generator's classpath to start the JVM that runs the
// generator, so their list cannot drift from this one. It lands in the plain jar and so in the fat jar.
val stageJvmArgsResource by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("generated/jvm-args-resources"))
    from(resources.text.fromString(gjfJvmArgs.joinToString("\n", postfix = "\n"))) {
        into("META-INF/recordbuf")
        rename { "jvm.args" }
    }
}

sourceSets.main {
    resources.srcDir(stageJvmArgsResource)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    // The generator's test JVM needs the same --add-exports jdk.compiler/... set as the launched
    // plugin (the launched plugin's set lives in the `application` block above) so GJF can run here
    // too. Both reference the same `gjfJvmArgs` fact, so they cannot drift.
    jvmArgs(gjfJvmArgs)
    // Avro 1.12 only instantiates a specific record class by schema name from a trusted package: the
    // generated Avro classes of the wrapper tests live in these.
    jvmArgs("-Dorg.apache.avro.SERIALIZABLE_PACKAGES=wrapfx,wrapfar,sharedoneof,bijnagte.recordbuf.avro.wkt")
    // JvmArgsResourceTest compares the META-INF/recordbuf/jvm.args resource with this same list.
    systemProperty("recordbuf.test.gjfJvmArgs", gjfJvmArgs.joinToString(","))
}

// Coverage over this module's own unit tests. Scope = the hand-written plugin classes. Two sets of
// classes that land in the same classes directory are generated, not ours, and are out:
//   - recordbuf/**: the protobuf-java output of recordbuf_options.proto (the typed option extensions);
//   - bijnagte/recordbuf/plugin/model/*Builder.class and *Builder$*.class: the record-builder
//     annotation processor's `<Record>Builder` factories and nested `With` interfaces. The model
//     package holds no hand-written class with that suffix (cli.RequestBuilder is hand-written and
//     in another package, so it stays in scope).
// The one FileCollection is shared by jacocoTestReport and jacocoTestCoverageVerification, so the
// gate measures exactly what the report shows.
jacoco {
    toolVersion = libs.versions.jacoco.get()
}

val coveredClassDirectories: FileCollection =
    files(sourceSets.main.map { it.output.classesDirs }).asFileTree.matching {
        exclude("recordbuf/**")
        exclude("bijnagte/recordbuf/plugin/model/*Builder.class")
        exclude("bijnagte/recordbuf/plugin/model/*Builder$*.class")
    }

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    classDirectories.setFrom(coveredClassDirectories)
    reports {
        xml.required = true
        html.required = true
    }
}

// The gate minimums were recorded on 2026-12-05 from the module's own unit tests over the scope above
// (jacocoTestReport counters: LINE 6759 covered / 636 missed = 0.9139; BRANCH 3065 covered / 739
// missed = 0.8057), each floored to 2 decimal places. Lowering either minimum is a stop condition:
// escalate rather than relax the gate.
tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    classDirectories.setFrom(coveredClassDirectories)
    violationRules {
        rule {
            element = "BUNDLE"
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.92".toBigDecimal()
            }
            limit {
                counter = "BRANCH"
                value = "COVEREDRATIO"
                minimum = "0.83".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(tasks.jacocoTestCoverageVerification)
}

tasks.test {
    finalizedBy(tasks.jacocoTestReport)
}

// NullAway via `options.errorprone { … }` (the DSL the plugin needs on JDK 16+;
// raw `compilerArgs.add("-XepOpt:NullAway:…")` is an invalid flag there).
// NullAway 0.14.3 has NO default scope - its scanner crashes at init unless it
// is told a scope. Our generator packages carry JSpecify `@NullMarked`, so
// `OnlyNullMarked=true` restricts NullAway to those and keeps the un-annotated
// generated `com.google.protobuf.compiler` shim out of NullAway's scope. `JSpecifyMode`
// is NOT set: NullAway 0.14.x auto-detects JSpecify on JDK 22+, so passing it
// is an unknown-flag rejection. The record-builder-generated `*Builder`/`*With`
// classes live in our `@NullMarked` `model` package but don't propagate
// `@Nullable`; NullAway would flag ~25 lines of *generator output*, so
// `excludedPaths` excludes `.*build/generated/.*`.
//
// The full Error Prone default check set runs (no `disableAllChecks`); both
// `error("NullAway")` and `error("UnnecessarilyFullyQualified")` promote
// their respective checks to build-failing severity, and all remaining default
// checks run at their natural severity.
tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        error("UnnecessarilyFullyQualified")
        error("NullAway")
        // `OnlyNullMarked=true` restricts NullAway to our `@NullMarked` packages. 0.14.x
        // auto-detects JSpecify; `JSpecifyMode` is NOT set.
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
        // The @RecordBuilder-generated *Builder/*With interfaces live in our
        // @NullMarked `model` package but do NOT propagate @Nullable; NullAway
        // would flag ~25 lines of *generated* output, so exclude them.
        excludedPaths.set(".*build/generated/.*")
        disableWarningsInGeneratedCode = true
    }
}

// The plugin is consumed by `protoc` via:
//
//   protoc --plugin=protoc-gen-recordbuf=$PWD/generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf \
//          --recordbuf_out=src/main/java src/main/proto/hello.proto
//
// After `./gradlew :recordbuf-generator:installDist` that script lives at
// generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf and is the self-contained
// launcher that actually runs (it puts the project classpath on `$CLASSPATH` and execs
// `java -cp ... bijnagte.recordbuf.plugin.Main`). Point protoc at this `install/.../bin/` launcher.
// The same task also emits a generator/build/scripts/protoc-gen-recordbuf, but that is a staging
// artifact, not the launched launcher -- its `APP_HOME` resolves to `generator/build` and looks for
// a `generator/build/lib` that does not exist, so it cannot load `Main` in place.
tasks.named<Jar>("jar") {
    manifest {
        attributes(
            "Main-Class" to "bijnagte.recordbuf.plugin.Main",
            "Implementation-Title" to "recordbuf-gen",
            "Implementation-Version" to project.version,
        )
    }
}

// Only the plain jar is published; the fat jar below stays out of the Maven Central `java` component.
shadow {
    addShadowVariantIntoJavaComponent = false
}

// The executable fat jar: `java -jar protoc-gen-recordbuf-<version>-all.jar` runs the plugin with every
// dependency inside. It is not published to Maven Central: the fat jar is the input of the jlink zips that the
// GitHub release ships (see the end of this file). The plain `jar` above is the library jar that `installDist`,
// the tests and Maven Central publishing use (its libraries are POM dependencies); Shadow's runtime variant is
// kept out of the published `java` component by `addShadowVariantIntoJavaComponent` below.
//
// `Add-Exports` is the manifest equivalent of the `--add-exports` flags in `gjfJvmArgs`: google-java-format
// reaches into com.sun.tools.javac.*, and `java -jar` cannot take JVM flags from the jar, but the JVM does
// read this attribute from the main jar's manifest. It is derived from `javacPackages`, so the launcher
// script and the fat jar share one list.
//
// `mergeServiceFiles()` keeps the META-INF/services entries of every bundled library (the slf4j binding
// is found through one), which would otherwise overwrite each other.
tasks.shadowJar {
    // The service-file transformer only sees a file if the duplicate is not already excluded, so the default
    // EXCLUDE would drop the extra copies first (Shadow warns about exactly that): the slf4j, Jackson and
    // Avro service registrations must all be merged. Scoped to META-INF/services so other duplicates
    // (LICENSE, DEPENDENCIES) are still excluded rather than repeated in the jar.
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()
    manifest {
        attributes(
            "Add-Exports" to
                javacPackages.joinToString(" ") {
                    "jdk.compiler/com.sun.tools.javac${if (it.isEmpty()) "" else "." + it}"
                },
            "Implementation-Title" to "recordbuf-gen",
            "Implementation-Version" to project.version,
        )
    }
}

// The protoc the CLI shells out to for descriptors, bundled per platform in the fat jar ONLY (not the plain jar,
// installDist or anything published): the plugin run by protoc itself never needs it. The artifact is the same
// managed `com.google.protobuf:protoc` the fixtures use, at the catalog's protobuf version, one binary per
// classifier. Each lands at `protoc/<os>-<arch>/protoc[.exe]` (the directory name is the classifier), next to a
// `protoc/VERSION` file the CLI uses to key its extraction cache. A detached configuration per platform keeps
// the five artifacts apart without a classifier-aware dependency.
val protocVersion = libs.versions.protobuf.get()
val protocPlatforms =
    listOf(
        "linux-x86_64" to "protoc",
        "linux-aarch_64" to "protoc",
        "osx-x86_64" to "protoc",
        "osx-aarch_64" to "protoc",
        "windows-x86_64" to "protoc.exe",
    )

fun protocArtifact(classifier: String) =
    configurations.detachedConfiguration(
        dependencies.create("com.google.protobuf:protoc:$protocVersion:$classifier@exe"),
    )

val stageProtoc by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("generated/protoc-resources"))
    protocPlatforms.forEach { (classifier, exe) ->
        from(protocArtifact(classifier)) {
            into("protoc/$classifier")
            rename { exe }
        }
    }
    from(resources.text.fromString(protocVersion)) {
        into("protoc")
        rename { "VERSION" }
    }
}

tasks.shadowJar {
    from(stageProtoc)
    // protoc is BSD-3-Clause: redistributing its binaries means shipping its license text with them.
    from("src/shadow/protobuf-LICENSE.txt") { into("META-INF/licenses") }
}

// The generator's tests run the CLI against a real protoc: the host platform's binary from the same artifact.
val hostProtocClassifier: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val osName = when {
        "mac" in os -> "osx"
        "windows" in os -> "windows"
        else -> "linux"
    }
    val archName = if (arch == "aarch64" || arch == "arm64") "aarch_64" else "x86_64"
    "$osName-$archName"
}
val hostProtoc = protocArtifact(hostProtocClassifier)
tasks.test {
    inputs.files(hostProtoc)
    doFirst { systemProperty("recordbuf.test.protoc", hostProtoc.singleFile.absolutePath) }
    // Keep the CLI's extraction cache inside the build directory so tests never touch the user's.
    systemProperty("recordbuf.cache.dir", layout.buildDirectory.dir("test-cache").get().asFile.absolutePath)
}

// Build the fat jar as part of `assemble`/`build` so CI exercises it on every change.
tasks.assemble {
    dependsOn(tasks.shadowJar)
}

// JReleaser does two independent jobs for a version tag, each run by its own workflow:
//  - Maven Central (`signing` and `deploy` below, .github/workflows/publish.yml): signs the modules that
//    `maven-publish` staged (see the root build) and uploads them as one Portal deployment. This module (its
//    thin jar, not the fat jar) and :recordbuf-codegen are among them.
//  - GitHub release (`assemble` and `release` below, .github/workflows/release.yml): jlink runtime zips
//    (Linux, macOS and Windows, built natively per platform). Each zip holds a trimmed Java runtime plus the plugin, so it
//    runs with no JDK installed: unzip it and point protoc at `bin/protoc-gen-recordbuf` (`.bat` on Windows).
//
// Each platform's zip is built on a runner of that platform (the `assemble` job of release.yml, a matrix):
// jlink then links from the JDK running Gradle, with that platform's own native libraries, and the zip name
// carries the platform (protoc-gen-recordbuf-<version>-<platform>.zip). The release job downloads the five
// zips into `build/release-assets` and `files` below uploads and checksums them. `files` is off when that
// directory does not exist, so the assemble jobs and local runs are unaffected.
val releaseAssetsDir = layout.buildDirectory.dir("release-assets")

// The `--add-exports` flags as a JVM argument file, one per line: `java @conf/jvm.args`. Written from `gjfJvmArgs`
// so the launcher script, the fat jar manifest and this file stay one list.
val jvmArgsDir = layout.buildDirectory.dir("jreleaser-extra")
val writeJvmArgs by tasks.registering {
    val file = jvmArgsDir.map { it.file("jvm.args") }
    inputs.property("jvmArgs", gjfJvmArgs)
    outputs.file(file)
    doLast { file.get().asFile.writeText(gjfJvmArgs.joinToString("\n", postfix = "\n")) }
}

jreleaser {
    // The git repository root is the parent of this module.
    gitRootSearch.set(true)

    project {
        description.set("protoc plugin that generates Java records and protobuf codecs from .proto files")
        copyright.set("2026 Dylan Bijnagte")
        authors.add("Dylan Bijnagte")
        license.set("MIT")
        inceptionYear.set("2026")
        links {
            homepage.set("https://github.com/Bijnagte/recordbuf")
        }
    }

    assemble {
        jlink {
            register("protoc-gen-recordbuf") {
                // Off in the release job: the zips arrive there pre-built (`files`), and the release step
                // would otherwise demand this host's own zip as well.
                active.set(if (releaseAssetsDir.get().asFile.isDirectory) Active.NEVER else Active.ALWAYS)
                executable.set("protoc-gen-recordbuf")
                imageName.set("protoc-gen-recordbuf-{{projectVersion}}")

                // The fat jar is the input; its Main-Class and every dependency are inside it.
                mainJar { path.set(tasks.shadowJar.flatMap { it.archiveFile }) }
                // `conf/jvm.args`, the JVM argument file the Windows launcher reads (see below). Added to
                // every zip so the layout is the same everywhere.
                fileSet {
                    input.set(jvmArgsDir.map { it.asFile.absolutePath })
                    output.set("conf")
                }
                java {
                    mainClass.set("bijnagte.recordbuf.plugin.Main")
                    // The jlink image runs the jar on the classpath, where the manifest `Add-Exports`
                    // of the fat jar does not apply, so the launcher needs the same --add-exports flags
                    // as the installDist launcher (one list: `gjfJvmArgs`).
                    //
                    // They go in as the launcher script's DEFAULT_JAVA_OPTS, NOT through `jvmOptions`:
                    // JReleaser forwards `jvmOptions` to jlink as one quoted `--add-options="..."`
                    // string, which jlink bakes into the runtime as a single garbled option and the JVM
                    // then warns "Unknown module: ALL-UNNAMED --add-exports=..." on every run.
                    //
                    // Windows differs: its stock .bat template HTML-escapes the value and wraps it in
                    // quotes, and JReleaser does not apply a custom template over the stock one on a
                    // Windows host (it resolves the file as `bin\launcher.bat.tpl` next to the stock
                    // `bin/launcher.bat.tpl` and writes both). So the Windows launcher is left stock and
                    // given a value that survives it: a JVM argument file, `@conf\jvm.args`, which has
                    // no `=` to escape and is one token. The file holds the same `gjfJvmArgs` and is added
                    // to every zip by the `fileSet` below.
                    environmentVariables {
                        universal.put("DEFAULT_JAVA_OPTS", gjfJvmArgs.joinToString(" "))
                        windows.put("DEFAULT_JAVA_OPTS", "@%BASEDIR%\\conf\\jvm.args")
                    }
                }

                // google-java-format uses jdk.compiler, which jdeps cannot see through the reflective
                // access, so it is listed explicitly. The fat jar bundles optional dependencies that
                // are not all on the module path, hence ignoreMissingDeps.
                additionalModuleNames.addAll("jdk.compiler", "java.logging")
                // The fat jar is multi-release (bundled dependencies ship versioned classes), which jdeps
                // refuses to scan without a --multi-release setting; `base` scans the unversioned classes.
                jdeps {
                    ignoreMissingDeps.set(true)
                    multiRelease.set("base")
                }
            }
        }
    }

    // The zips built on the matrix runners, attached to the GitHub release and included in its checksums.
    files {
        active.set(if (releaseAssetsDir.get().asFile.isDirectory) Active.ALWAYS else Active.NEVER)
        glob {
            pattern.set("${releaseAssetsDir.get().asFile}/*.zip")
        }
    }

    // Signing is for the Maven Central deployment below. It is on only when a key is supplied
    // (JRELEASER_GPG_SECRET_KEY, set by publish.yml), so the GitHub release job, which has no key, and
    // local runs are unaffected. `verify` is off because it would need the public key as another secret;
    // Central itself validates every signature when the deployment is uploaded.
    signing {
        val hasKey = providers.environmentVariable("JRELEASER_GPG_SECRET_KEY").isPresent
        active.set(if (hasKey) Active.ALWAYS else Active.NEVER)
        pgp {
            armored.set(true)
            verify.set(false)
        }
    }

    // Maven Central, through the Central Portal publisher API. The modules are staged into one directory
    // by `maven-publish` (see the root build), so this uploads them as a SINGLE deployment.
    //   applyMavenCentralRules: signs and checksums what is staged and checks each POM and that every
    //     module has its sources and javadoc jars, before anything is uploaded. The one exception is the
    //     pom-only recordbuf-bom, which is overridden below (artifactOverride) and has no jars to check.
    //   stage UPLOAD: upload and stop. The deployment waits in the Portal until someone clicks Publish
    //     (FULL would also publish it), keeping the review step the Central releases have always had.
    //   namespace: the namespace registered in the Portal, which is shorter than the groupId.
    // Credentials come from JRELEASER_MAVENCENTRAL_SONATYPE_USERNAME / _PASSWORD (a Portal user token).
    deploy {
        maven {
            mavenCentral {
                register("sonatype") {
                    // On only when the Central credentials are defined (publish.yml defines them), because
                    // JReleaser validates every section on every run and would otherwise demand a token from
                    // the GitHub release job too. publish.yml always defines the variable, even when the
                    // secret is missing (then empty), so a missing secret fails validation loudly instead of
                    // quietly skipping the upload. RELEASE: never for a snapshot, which Central rejects.
                    val hasCredentials =
                        providers.environmentVariable("JRELEASER_MAVENCENTRAL_SONATYPE_USERNAME").isPresent
                    active.set(if (hasCredentials) Active.RELEASE else Active.NEVER)
                    url.set("https://central.sonatype.com/api/v1/publisher")
                    namespace.set("io.github.bijnagte")
                    applyMavenCentralRules.set(true)
                    // The BOM is a platform: a POM with no jar, so it has no -sources.jar or -javadoc.jar to
                    // stage or verify. Without this override the rules expect both and the BOM is not verified.
                    artifactOverride {
                        artifactId.set("recordbuf-bom")
                        jar.set(false)
                        sourceJar.set(false)
                        javadocJar.set(false)
                    }
                    stage.set(MavenCentralMavenDeployer.Stage.UPLOAD)
                    stagingRepository(rootProject.layout.buildDirectory.dir("staging-deploy").get().asFile.absolutePath)
                }
            }
        }
    }

    release {
        github {
            repoOwner.set("Bijnagte")
            name.set("recordbuf")
            // The tag is the trigger, so it already exists; JReleaser must not create or move it.
            skipTag.set(true)
            // CI checks out the tag (a detached HEAD), so name the branch instead of letting JReleaser
            // read it from git.
            branch.set("main")
            // The repository's releases are immutable once published: upload to a draft, then publish it.
            immutableRelease.set(true)
            // Overwriting would delete a published release, and GitHub never allows its tag again.
            overwrite.set(false)
            changelog {
                formatted.set(Active.ALWAYS)
                preset.set("conventional-commits")
            }
        }
    }
}

// The mainJar above is a plain path, so Gradle does not know the assemble step needs the fat jar built
// first. Without this a stale jar from an earlier build would be bundled.
tasks.withType<org.jreleaser.gradle.plugin.tasks.AbstractJReleaserTask>().configureEach {
    dependsOn(tasks.shadowJar, writeJvmArgs)
}
