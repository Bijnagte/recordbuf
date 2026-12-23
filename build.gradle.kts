// recordbuf — root aggregator.
//
// This is a pure aggregator: no `java`/`application` plugin, no `src/`, no
// `dependencies` block. It (1) wires the subprojects via settings.gradle.kts,
// (2) co-versions them from a single version of truth (KTD3), and (3) hosts any
// cross-project wiring. The plugin itself lives in :recordbuf-generator, the
// codec-helper runtime in :recordbuf-runtime, the options .proto in
// :recordbuf-options, and the interop/interface fixtures in :recordbuf-fixtures.
//
// The plugin is consumed by `protoc` via:
//
//   protoc --plugin=protoc-gen-recordbuf=$PWD/generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf \
//          --recordbuf_out=src/main/java src/main/proto/hello.proto
//
// After `./gradlew :recordbuf-generator:installDist` that script lives at
// generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf and is a self-contained
// launcher. Use this `install/.../bin/` launcher -- NOT the sibling
// `build/scripts/protoc-gen-recordbuf` the same task also emits, whose `APP_HOME` resolves to
// `generator/build` and looks for a non-existent `generator/build/lib`.

// Spotless is applied to every subproject that has a `java` source set (see the
// `subprojects { pluginManager.withPlugin("java") … }` block below). Declared
// here with `apply false` so the version is pinned once in the catalog
// (libs.plugins.spotless) without applying it to this aggregating root, which has
// no Java source set of its own.
plugins {
    // `base` gives this aggregating root a `check` lifecycle task, which hooks up the sample below.
    base
    alias(libs.plugins.spotless) apply false
}

// KTD3: one version of truth for every subproject, inherited from the root. By construction the
// generator and the runtime its generated code calls into are the same version, so no mismatch is
// possible within this co-release. The version is `releaseVersion` (a Gradle property): the publish
// workflow sets it from the pushed tag (`v0.0.2` -> `0.0.2`); local builds get a SNAPSHOT so they
// are never mistaken for a release. Pass `-PreleaseVersion=x.y.z` to build a specific version.
val releaseVersion: String = providers.gradleProperty("releaseVersion").getOrElse("0.0.1-SNAPSHOT")

// The version and group are set once here; the published modules inherit them (no per-module version).
subprojects {
    group = "io.github.bijnagte.recordbuf"
    version = releaseVersion
}

// Maven Central publishing, in two halves that use no third-party Gradle plugin besides JReleaser:
//
//  1. Here: Gradle's built-in `maven-publish` stages every published module (jar, sources, javadoc, POM,
//     Gradle module metadata) into ONE local Maven-layout directory, build/staging-deploy.
//  2. In generator/build.gradle.kts: JReleaser signs what is staged and uploads it to the Central Portal
//     as a single deployment (`jreleaserDeploy`). Credentials and the GPG key are read there from
//     JRELEASER_* environment variables; see RELEASING.md.
//
// Only the modules a consumer puts on a classpath, a protoc include path or a build tool's plugin classpath are
// published. `fixtures` (the compatibility suite) is never released. `generator` is published as its thin jar
// (its libraries are POM dependencies; the Shadow variant is kept out of the published component, see
// generator/build.gradle.kts) together with `codegen`, which it depends on. The fat jar and the per-platform jlink
// zips stay GitHub-release-only (see generator/build.gradle.kts), which keeps its large jars off Maven Central.
// `options` ships recordbuf_options.proto as a resource in a plain jar (see
// options/build.gradle.kts). `bom` is a java-platform (pom packaging, no jars of its own). Coordinates are
// the inherited group/version above, i.e. io.github.bijnagte.recordbuf:<module>:<version>.
val publishedModules =
    setOf(
        ":recordbuf-runtime",
        ":recordbuf-json",
        ":recordbuf-avro",
        ":recordbuf-graphql",
        ":recordbuf-grpc",
        ":recordbuf-options",
        ":recordbuf-codegen",
        ":recordbuf-generator",
        ":recordbuf-bom",
    )

// Shared with generator/build.gradle.kts, which points JReleaser at it.
val stagingDeployDir: File = layout.buildDirectory.dir("staging-deploy").get().asFile

// POM metadata shared by every published module, jar or platform.
fun MavenPublication.recordbufPom(pomName: String, pomDescription: String) {
    pom {
        name.set(pomName)
        description.set(pomDescription)
        url.set("https://github.com/Bijnagte/recordbuf")
        inceptionYear.set("2026")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/license/mit")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("Bijnagte")
                name.set("Dylan Bijnagte")
                url.set("https://github.com/Bijnagte")
            }
        }
        scm {
            url.set("https://github.com/Bijnagte/recordbuf")
            connection.set("scm:git:https://github.com/Bijnagte/recordbuf.git")
            developerConnection.set("scm:git:ssh://git@github.com/Bijnagte/recordbuf.git")
        }
    }
}

fun PublishingExtension.recordbufStagingRepository() {
    repositories {
        maven {
            name = "staging"
            url = uri(stagingDeployDir)
        }
    }
}

// The version and group are set once above; the published modules inherit them (no per-module version).
subprojects {
    if (path !in publishedModules) return@subprojects
    // Waits for the module's own plugin (`java`/`java-library` or `java-platform`), which is applied after this root script.
    pluginManager.withPlugin("java") {
        apply(plugin = "maven-publish")
        // Central requires a -sources.jar and a -javadoc.jar next to every jar.
        configure<JavaPluginExtension> {
            withSourcesJar()
            withJavadocJar()
        }
        // doclint stays on for everything that breaks a javadoc (bad HTML, broken {@link}/{@code}, wrong tags,
        // which fail the publish), but not its `missing` group: a missing @param/@return/comment is not a
        // defect here (record components, accessors and default constructors are self-describing) and
        // reported hundreds of warnings per build, capped at 100 per module so real ones could hide.
        tasks.withType<Javadoc>().configureEach {
            (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
        }
        configure<PublishingExtension> {
            publications {
                create<MavenPublication>("maven") {
                    from(components["java"])
                    recordbufPom(
                        project.name,
                        "recordbuf: Protobuf-to-Java records and protobuf-compatible codecs (${project.name})."
                    )
                }
            }
            recordbufStagingRepository()
        }
    }
    // The BOM is a platform: it has no jars, so no sources or javadoc jars are attached (Central requires
    // those only for jar packaging). Its POM lists the recordbuf modules and the aligned third-party versions.
    pluginManager.withPlugin("java-platform") {
        apply(plugin = "maven-publish")
        configure<PublishingExtension> {
            publications {
                create<MavenPublication>("maven") {
                    from(components["javaPlatform"])
                    recordbufPom(
                        project.name,
                        "recordbuf: bill of materials aligning the recordbuf modules and their shared third-party libraries."
                    )
                }
            }
            recordbufStagingRepository()
        }
    }
}

// Spotless: format every Java file with Google Java Format, configured once and
// inherited by each subproject that carries a `java` source set (runtime,
// generator, fixtures). `options/` has no `java` source set and is skipped. The
// version catalog pins both the plugin (com.diffplug.spotless) and the
// formatter (google-java-format); the pin lives in gradle/libs.versions.toml.
subprojects {
    pluginManager.withPlugin("java") {
        pluginManager.apply("com.diffplug.spotless")
        configure<com.diffplug.gradle.spotless.SpotlessExtension> {
            java {
                // Only first-party `src/` sources. Generated protobuf/recordbuf
                // output lives under build/generated (outside this target).
                target("src/**/*.java")
                // The one generated file checked into src/ -- the protoc plugin
                // protocol shim -- is treated as generated glue and left untouched.
                targetExclude(
                    "**/com/google/protobuf/compiler/**",
                    "**/build/generated/**",
                )
                // Spotless 8.11 resolves GJF 2.0.0's cleanup machinery
                // (CleanupPass) through the provisioned-jar classloader; in a
                // daemon whose classloader state for that jar is stale/detached
                // this surfaces as NoClassDefFoundError on every file. Disabling
                // cleanup keeps the gate on the core GJF formatter only (format
                // output for well-formed code is unchanged); unused imports stay
                // enforced by the checkstyle UnusedImports rule.
                googleJavaFormat(libs.versions.google.java.format.get())
                    .cleanup(false)
            }
        }
    }
}

// Checkstyle: a NON-FORMATTING quality gate, complementary to Spotless (which owns formatting).
// Applied to every subproject that carries a `java` source set, mirroring the Spotless block
// above; `options/` (proto only) is skipped exactly as it is for Spotless. The config lives
// once at config/checkstyle/checkstyle.xml -- the plugin's default `configDirectory`/`config`
// location, resolved relative to the root project -- and is inherited by every subproject, so
// rules are defined a single time. The `checkstyle` plugin is a Gradle built-in (no catalog
// plugin entry), but its tool otherwise defaults to a stale 10.24.0, so its version is pinned
// to the catalog's `checkstyle` pin (14.4.0, JDK 21+; our Java 25 toolchain satisfies it).
//
// Task source is first-party `src/` plus the recordbuf-generated `.rec` output under
// build/generated/sources/recordbuf/<set>/java/ (only fixtures and benchmarks carry it): the `.rec`
// records, and the Avro wrapper and carrier classes of the wrapper mode, which carry the generated
// header. Avro SpecificCompiler classes (native mode, "Autogenerated by Avro") stay out. The
// recordbuf output now emits a minimal Javadoc on every generated type, so it is checkstyle-clean
// and is brought into scope -- closing the last gap that left MissingJavadocType un-enforced on
// generated code. The protobuf-java/Avro reference output (the natural, un-suffixed package) and
// the com.google.protobuf.compiler protocol shim stay out: they are not the project's own generated
// code. The includes are applied uniformly and are a no-op for modules without a generated `.rec` dir.
subprojects {
    pluginManager.withPlugin("java") {
        // Built-in plugin, no catalog entry; `withPlugin("java")` fires for the same
        // subprojects Spotless does and is skipped for `options/` (no `java` source set).
        pluginManager.apply("checkstyle")
        configure<org.gradle.api.plugins.quality.CheckstyleExtension> {
            // The plugin otherwise defaults its tool to a stale 10.24.0; pin to the catalog.
            toolVersion = libs.versions.checkstyle.get()
        }
        // Scope each task to its OWN source set plus the recordbuf-generated `.rec` output that
        // that set produces (see the header block above): a source-root-relative glob cannot see
        // the build/generated prefix of a generated source root, so the `.rec` dir is listed
        // explicitly. Main and test are scoped separately so checkstyleMain/checkstyleTest each
        // read only their own generated output -- no cross-task dependency on the other set's
        // generateProto. The protobuf-java/Avro reference output (the natural, un-suffixed package)
        // and the com.google.protobuf.compiler protocol shim stay out; the `.rec` includes are a
        // no-op for modules without a generated dir.
        tasks
            .withType(org.gradle.api.plugins.quality.Checkstyle::class.java)
            .configureEach {
                val seg =
                    when (name) {
                        "checkstyleTest" -> "test"
                        "checkstyleJmh" -> "jmh"
                        else -> "main"
                    }
                source =
                    project.fileTree(
                        mapOf(
                            "dir" to project.projectDir,
                            "include" to
                                arrayOf(
                                    "src/${seg}/**/*.java",
                                    // The recordbuf Gradle plugin's output (fixtures, benchmarks): the `.rec`
                                    // records, and the Avro wrappers and carriers beside the protobuf-java
                                    // reference. Avro's SpecificCompiler classes (native mode) are third-party
                                    // and are left out below.
                                    "build/generated/sources/recordbuf/${seg}/java/**/*.java",
                                ),
                            "exclude" to arrayOf("**/com/google/protobuf/compiler/**"),
                        )
                    ).matching {
                        exclude { element ->
                            !element.isDirectory &&
                                element.path.startsWith("build/generated/sources/recordbuf/") &&
                                !element.path.contains("/rec/") &&
                                // Gradle also asks about paths that do not exist yet (task ordering).
                                element.file.isFile &&
                                element.file.useLines { lines ->
                                    lines.take(3).none { it.contains("Generated by recordbuf") }
                                }
                        }
                    }
            }
    }
}
// Compiler warnings as errors: promote every first-party javac compiler warning to a build failure
// -- most importantly -Xlint:deprecation, the project's "no deprecated APIs unless explicitly
// suppressed" gate. Deprecation USE is only a note under bare -Werror, so -Xlint:deprecation is
// added explicitly (and -Xlint:unchecked, default-on, lists the intent); -Werror then fails the
// build on every warning, and every Error-Prone finding rides along. Wired once here and inherited
// by every subproject with a `java` source set; `options/` (proto only) is skipped. The escape
// hatch for a deliberate @Deprecated-API use is a scoped @SuppressWarnings("deprecation"); no
// first-party code needs it today -- the deprecated TypeCollector string-bridge was retired in the
// codegen refactor series, so no @Deprecated API remains to delegate to.
subprojects {
    pluginManager.withPlugin("java") {
        tasks.withType<JavaCompile>().configureEach {
            options.compilerArgs.addAll(listOf("-Xlint:deprecation,unchecked", "-Werror"))
        }
    }
}

// Compatibility with other versions of the libraries recordbuf runs on, chosen on the command line, so checking one
// needs no change here:
//
//   ./gradlew compatTest -Pcompat=org.apache.avro:1.11.4,io.grpc:1.63.0
//   ./gradlew compatTest -Pcompat=oldest
//
// An entry is `group:version`, `group:name:version`, or `group:name=group:name:version` to put another artifact, such as
// a repackaged one, in its place. `-PcompatRepository=<url>` adds a repository to find them in. compatTest runs the
// library tests on those versions with the libraries compiled as they are published, and the direct and native fixture
// suites with their generated code compiled against them, as an adopter's build does. In the native suite an Avro
// version is also the version of Avro's compiler, which the generator runs. A protobuf-java version also selects the protoc
// of that version; `-PcompatProtoc=<version>` names another.
class CompatEntry(val group: String, val name: String?, val target: String?, val version: String)

val compatNamed: List<CompatEntry> =
    providers.gradleProperty("compat").getOrElse("").let { spec ->
        val oldest = libs.versions.oldest
        if (spec == "oldest") {
            "com.google.protobuf:protobuf-java:${oldest.protobuf.get()},org.apache.avro:${oldest.avro.get()},io.grpc:${oldest.grpc.get()}"
        } else {
            spec
        }
    }.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { entry ->
        val module = entry.substringBefore("=").split(":")
        val target = entry.substringAfter("=", "").split(":").filter { it.isNotEmpty() }
        when {
            "=" in entry && module.size == 2 && target.size == 3 ->
                CompatEntry(module[0], module[1], target[0] + ":" + target[1], target[2])
            "=" !in entry && module.size == 3 -> CompatEntry(module[0], module[1], null, module[2])
            "=" !in entry && module.size == 2 -> CompatEntry(module[0], null, null, module[1])
            else -> throw GradleException("-Pcompat: \"$entry\" is not group:version, group:name:version or group:name=group:name:version")
        }
    }

val compatProtoc: String? =
    providers.gradleProperty("compatProtoc").orNull
        ?: compatNamed.firstOrNull { it.group == "com.google.protobuf" && (it.name == null || it.name == "protobuf-java") }?.version

// The tests read proto3 JSON with protobuf-java-util, which works only with the protobuf-java of its own version.
val compatEntries: List<CompatEntry> =
    compatNamed + listOfNotNull(compatProtoc?.let { CompatEntry("com.google.protobuf", "protobuf-java-util", null, it) })

val compatLibraries = listOf("runtime", "json", "avro", "graphql", "grpc").map { ":recordbuf-$it" }
val compatSuite = ":recordbuf-fixtures-direct"
val protobufVersion: String = libs.versions.protobuf.get()
val compatSuites = listOf(compatSuite, ":recordbuf-fixtures-native")

if (compatEntries.isNotEmpty()) {
    fun Project.useCompatVersions(vararg names: String, only: String? = null, except: String? = null) {
        providers.gradleProperty("compatRepository").orNull?.let { url -> repositories { maven { setUrl(url) } } }
        configurations.matching { it.name in names }.configureEach {
            resolutionStrategy.eachDependency {
                if ((only != null && requested.group != only) || requested.group == except) return@eachDependency
                val entry =
                    compatNamed.firstOrNull { it.group == requested.group && it.name == requested.name }
                        ?: compatNamed.firstOrNull { it.group == requested.group && it.name == null }
                        ?: compatEntries.firstOrNull { it.group == requested.group && it.name == requested.name }
                if (entry != null) {
                    if (entry.target != null) useTarget("${entry.target}:${entry.version}") else useVersion(entry.version)
                    because("-Pcompat")
                }
            }
        }
    }
    compatLibraries.forEach { project(it) { useCompatVersions("testRuntimeClasspath") } }
    compatSuites.forEach { path ->
        project(path) {
            // The native suite holds protoc-gen-grpc-java's stubs for reference, which need the grpc-java they are for.
            val except = "io.grpc".takeIf { path != compatSuite }
            useCompatVersions("compileClasspath", "runtimeClasspath", "testRuntimeClasspath", except = except)
            // Only Avro: the generator itself needs the protobuf-java it is built with.
            useCompatVersions("recordbufGenerator", only = "org.apache.avro")
            if (compatProtoc != null) {
                extra["compatProtoc"] = compatProtoc
            // An older protoc cannot read the newer editions; :recordbuf-fixtures-editions-oldest covers their records.
            fun parts(version: String) = version.split(".", "-").map { it.toIntOrNull() ?: 0 }
            val (given, ours) = parts(compatProtoc) to parts(protobufVersion)
            val order = given.zip(ours).map { (a, b) -> a.compareTo(b) }.firstOrNull { it != 0 } ?: 0
            if (order < 0) extra["withoutEditions"] = true
            }
            // Compares this output with the packaged generator's, which has its own Avro.
            tasks.withType<Test>().configureEach { exclude("**/GradlePluginParityTest.class") }
            // Another version deprecates other things, which is no reason to fail.
            tasks.withType<JavaCompile>().configureEach { doFirst { options.compilerArgs.remove("-Werror") } }
        }
    }
}

// In the suite's project, whose lock resolving its classpath needs.
val compatVersions =
    project(compatSuite).tasks.register("compatVersions") {
        description = "Prints the versions -Pcompat put on the suite's classpath, and fails when an entry matched nothing."
        doLast {
            if (compatEntries.isEmpty()) {
                throw GradleException("compatTest needs versions: -Pcompat=oldest, or for example -Pcompat=org.apache.avro:1.11.4")
            }
            val modules = project.configurations["testRuntimeClasspath"].incoming.resolutionResult.allComponents.mapNotNull { it.moduleVersion }
            compatNamed.forEach { entry ->
                val (group, name) = entry.target?.split(":") ?: listOf(entry.group, entry.name)
                val found = modules.filter { it.group == group && (name == null || it.name == name) && it.version == entry.version }
                if (found.isEmpty()) {
                    throw GradleException("-Pcompat: nothing on the classpath is $group${name?.let { ":$it" } ?: ""} at ${entry.version}")
                }
                found.forEach { logger.lifecycle("compat: $it") }
            }
        }
    }

tasks.register("compatTest") {
    group = "verification"
    description = "Runs the library tests and the direct and native fixture suites on the versions -Pcompat names."
    dependsOn(compatVersions)
    dependsOn((compatLibraries + compatSuites).map { "$it:test" })
}
(compatLibraries + compatSuites).forEach { path ->
    project(path) { tasks.withType<Test>().configureEach { mustRunAfter(compatVersions) } }
}

// The public API of the libraries against the last release (`api-baseline` in the catalog). A library with generated
// records was compiled against the runtime of its day, so a member that goes away breaks it when an app upgrades.
// Part of `check`; `./gradlew apiCheck` runs it alone. An intended break goes in config/api/accepted-breaks.txt.
val apiBaseline = libs.versions.api.baseline.get()
val japicmp =
    configurations.create("japicmp") {
        isCanBeConsumed = false
        isTransitive = false
    }
val apiReports = layout.buildDirectory.dir("reports/api")

repositories { mavenCentral() }

// The jar with its libraries inside: this project applies no Java plugin that could choose between their variants.
dependencies { japicmp(libs.japicmp) { artifact { classifier = "jar-with-dependencies" } } }

val apiCheck =
    tasks.register("apiCheck") {
        group = "verification"
        description = "Fails when a library is not binary compatible with the last release ($apiBaseline)."
        val accepted = file("config/api/accepted-breaks.txt")
        val reports = apiReports
        inputs.file(accepted)
        doLast {
            // japicmp's last line lists them: "...: <member>:<KIND>,<member>:<KIND>"; a member may have commas itself.
            val found =
                reports.get().asFile.listFiles { f -> f.name.endsWith(".txt") }.orEmpty().sorted().flatMap { report ->
                    val text = report.readText()
                    if ("Comparing" !in text) throw GradleException("japicmp did not run; see $report")
                    val list = text.lineSequence().firstOrNull { it.startsWith("E: ") }?.substringAfter("incompatibility: ") ?: ""
                    Regex("""(.+?:[A-Z_]+)(?:,|$)""").findAll(list).map { it.groupValues[1] }.toList()
                }.toSet()
            val allowed = accepted.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
            val problems = mutableListOf<String>()
            if ((found - allowed).isNotEmpty()) {
                problems +=
                    "These changes break code compiled against $apiBaseline. Keep the old member, or add the line to $accepted " +
                        "with the reason:\n" + (found - allowed).joinToString("\n") { "  $it" }
            }
            if ((allowed - found).isNotEmpty()) {
                problems += "Remove these lines from $accepted; they no longer apply:\n" + (allowed - found).joinToString("\n") { "  $it" }
            }
            if (problems.isNotEmpty()) throw GradleException(problems.joinToString("\n") + "\nDetails: ${reports.get().asFile}")
        }
    }
tasks.named("check") { dependsOn(apiCheck) }

listOf("runtime", "json", "avro", "graphql", "grpc").forEach { module ->
    // Resolved here in the root: in the module itself, Gradle would take the project for its own released coordinates.
    val released =
        configurations.create("${module}ApiBaseline") {
            isCanBeConsumed = false
            isTransitive = false
        }
    dependencies.add(released.name, "io.github.bijnagte.recordbuf:recordbuf-$module:$apiBaseline")
    val current =
        configurations.create("${module}ApiCurrent") {
            isCanBeConsumed = false
            isTransitive = false
            attributes {
                attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
                attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            }
        }
    dependencies.add(current.name, dependencies.project(mapOf("path" to ":recordbuf-$module")))
    val report = apiReports.map { it.file("$module.txt") }
    val compare =
        tasks.register<JavaExec>("compare${module.replaceFirstChar { it.uppercase() }}Api") {
            description = "Compares the public API of recordbuf-$module with $apiBaseline."
            classpath = japicmp
            mainClass = "japicmp.JApiCmp"
            inputs.files(released, current)
            outputs.file(report)
            // The exit code says only that there is an incompatibility; apiCheck decides which ones count.
            isIgnoreExitValue = true
            argumentProviders.add(
                CommandLineArgumentProvider {
                    listOf(
                        "-o", released.singleFile.path,
                        "-n", current.singleFile.path,
                        "--ignore-missing-classes", "--only-incompatible", "--error-on-binary-incompatibility",
                    )
                },
            )
            doFirst {
                val out = report.get().asFile.outputStream()
                standardOutput = out
                errorOutput = out
            }
            doLast { standardOutput.close() }
        }
    apiCheck { dependsOn(compare) }
}

// The Maven plugin (maven-plugin/) is a standalone Maven build: its plugin descriptor is generated by Maven, so it is
// built through its own wrapper, like the samples. It runs the generator from the local Maven repository (its plugin
// dependency), so the published modules are installed there first, at this build's version.
// `install` includes `verify`: the plugin's unit and functional tests and its quality gates. The sample that
// resolves the plugin from the local repository depends on this task.
val mavenPluginBuild =
    tasks.register<Exec>("mavenPluginBuild") {
        group = "verification"
        description = "Builds and tests maven-plugin/ through its Maven wrapper and installs it in the local Maven repository."
        // The generator's POM names the other published modules at this version, so all of them are installed.
        dependsOn(publishedModules.map { "$it:publishToMavenLocal" })
        // Like the samples: after the modules finished, so it never reads a jar a module is rewriting.
        mustRunAfter(
            listOf("generator", "runtime", "json", "avro", "graphql", "grpc", "codegen", "options", "fixtures-direct", "fixtures-native", "benchmarks", "benchmarks-avro-native")
                .flatMap { listOf(":recordbuf-$it:build", ":recordbuf-$it:check", ":recordbuf-$it:test") }
        )
        workingDir = layout.projectDirectory.dir("maven-plugin").asFile
        val windows = System.getProperty("os.name").startsWith("Windows")
        commandLine(
            if (windows) "mvnw.cmd" else "./mvnw",
            "install",
            "--batch-mode",
            "--no-transfer-progress",
            "-Drevision=$releaseVersion",
        )
    }

// Stages the Maven plugin (jar, sources and javadoc jars, POM) into this build's staging-deploy directory, through the
// distributionManagement repository of its pom.xml, so the one jreleaserDeploy uploads it with the other modules. The
// tests already ran in mavenPluginBuild (part of `build`); the plugin needs the published modules in the local repository,
// as in that task. The plugin is not in the BOM (a build plugin, like the Gradle plugin), and no marker artifact exists.
val mavenPluginStage =
    tasks.register<Exec>("mavenPluginStage") {
        group = "publishing"
        description = "Stages the Maven plugin's publications into build/staging-deploy."
        dependsOn(publishedModules.map { "$it:publishToMavenLocal" })
        workingDir = layout.projectDirectory.dir("maven-plugin").asFile
        val windows = System.getProperty("os.name").startsWith("Windows")
        commandLine(
            if (windows) "mvnw.cmd" else "./mvnw",
            "deploy",
            "--batch-mode",
            "--no-transfer-progress",
            "-DskipTests",
            "-Drevision=$releaseVersion",
        )
    }

// Each sample (samples/<dir>) is a standalone build that includes THIS build to pick up the in-repo
// generator and runtime (its settings.gradle.kts has `includeBuild("../..")`). Gradle does not allow
// the reverse include as well, so the samples are not part of this build; `check` runs each one as a
// separate Gradle invocation instead. A change here that breaks a sample fails the build. The nested
// builds run one after another, not in parallel: each substitutes the same recordbuf projects, so
// concurrent runs would race on the same jars.
val sampleDirs = listOf("petstore", "petstore-dgs", "petstore-micronaut", "petstore-quarkus")

// The samples that are Maven builds: they apply the recordbuf Maven plugin, which they resolve, with the recordbuf
// libraries, from the local Maven repository (installed here first) at this build's version.
val mavenSampleDirs = setOf("petstore-quarkus")

// Task name for a sample directory: petstore -> petstoreSample, petstore-dgs -> petstoreDgsSample.
fun sampleTaskName(dir: String): String =
    dir.split('-').mapIndexed { index, part -> if (index == 0) part else part.replaceFirstChar { it.uppercase() } }
        .joinToString("") + "Sample"

sampleDirs.forEachIndexed { index, dir ->
    tasks.register<Exec>(sampleTaskName(dir)) {
        group = "verification"
        description = "Builds and tests samples/$dir against the generator and runtime in this repo."
        // The sample's own build compiles these projects too. Build them here first, so the nested
        // Gradle finds them up to date instead of racing this build for the same output directories.
        // The samples generate through the recordbuf Gradle plugin (the gradle-plugin build), which runs
        // the generator jar with its codegen and options jars, so those are built here as well.
        dependsOn(
            gradle.includedBuild("gradle-plugin").task(":jar"),
            ":recordbuf-generator:jar",
            ":recordbuf-codegen:jar",
            ":recordbuf-options:jar",
            ":recordbuf-runtime:jar",
            ":recordbuf-json:jar",
            ":recordbuf-avro:jar",
            ":recordbuf-graphql:jar",
            ":recordbuf-grpc:jar",
        )
        // The nested build keeps its own task history, so it re-runs those jars and rewrites them. Run it
        // after every other module finished, so it cannot do that while a module's generation is
        // reading them.
        // `build` only exists in the task graph when `build` is the entry point; under `check` the
        // modules' `check` and `test` tasks are what run the generator, so order after those too.
        mustRunAfter(
            listOf("generator", "runtime", "json", "avro", "graphql", "grpc", "codegen", "options", "fixtures-direct", "fixtures-native", "benchmarks", "benchmarks-avro-native")
                .flatMap { listOf(":recordbuf-$it:build", ":recordbuf-$it:check", ":recordbuf-$it:test") }
        )
        if (index > 0) mustRunAfter(sampleTaskName(sampleDirs[index - 1]))
        workingDir = layout.projectDirectory.dir("samples/$dir").asFile
        if (dir in mavenSampleDirs) {
            // Installs the plugin and every published module (the sample's libraries) in the local repository.
            dependsOn(mavenPluginBuild)
            val windows = System.getProperty("os.name").startsWith("Windows")
            commandLine(
                if (windows) "mvnw.cmd" else "./mvnw",
                "verify",
                "--batch-mode",
                "--no-transfer-progress",
                "-Drecordbuf.version=$releaseVersion",
            )
        } else {
            commandLine("./gradlew", "build", "--console=plain")
        }
    }
}

// The Gradle plugin is an included build (settings.gradle.kts, KTD5), so none of the `subprojects {}` gates
// above reach it; it wires its own. Root `check` runs its `check`, and the root publish task name below
// stages its jar and marker into this build's staging-deploy directory (KTD11).
val gradlePluginBuild = gradle.includedBuild("gradle-plugin")

tasks.named("check") {
    dependsOn(sampleDirs.map { sampleTaskName(it) })
    dependsOn(gradlePluginBuild.task(":check"))
    dependsOn(mavenPluginBuild)
}

// The root has no `maven-publish` of its own, so `./gradlew publishAllPublicationsToStagingRepository` (the
// publish workflow) reaches only the published subprojects. This root task of the same name adds the plugin build.
tasks.register("publishAllPublicationsToStagingRepository") {
    group = "publishing"
    description = "Stages the Gradle plugin build's and the Maven plugin's publications; the published modules stage through their own task of this name."
    dependsOn(gradlePluginBuild.task(":publishAllPublicationsToStagingRepository"))
    dependsOn(mavenPluginStage)
}
