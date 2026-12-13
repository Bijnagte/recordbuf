---
title: recordbuf Gradle Plugin - Plan
type: feat
date: 2026-12-13
topic: recordbuf-gradle-plugin
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# recordbuf Gradle Plugin - Plan

## Goal Capsule

- **Objective:** Ship a first-party recordbuf Gradle plugin (Kotlin DSL first) that generates records from each source set's protos without the protobuf Gradle plugin, places Java and non-Java outputs where the build picks them up, and is built so a Maven plugin can follow on the same core.
- **Product authority:** the repository owner. The Product Contract outranks the Planning Contract; the Planning Contract outranks implementation convenience.
- **Open blockers:** none.
- **Stop conditions:** changing the content of an existing golden; lowering any JaCoCo minimum; a fixtures `.rec` output that is not byte-identical to the pre-migration output; a change to the content of any generated file. Each one stops the run and is surfaced, not worked around.
- **Execution profile:** Deep, nine units in four phases (CLI and publishing, the plugin, repository adoption, release and docs). Units within a phase may land as separate commits; every unit leaves `./gradlew build` green.
- **Product Contract preservation:** changed R22 (adds the protoc-launched recordbuf reference that the parity tests need), R24 (adds `recordbuf-codegen`, which the generator depends on) and R25 (Maven Central instead of the Gradle Plugin Portal, decided by the owner during planning). Everything else unchanged.

---

## Product Contract

### Summary

A `io.github.bijnagte.recordbuf` Gradle plugin owns proto generation: it resolves `protoc` and a thin generator jar from Maven Central, runs recordbuf per source set, registers generated Java as sources and every other output as resources, and offers a typed Kotlin DSL.
The repository's own builds (fixtures, benchmarks, samples) move to it, consuming the in-repo generator with no release.
The Maven plugin follows in its own plan on the same core.

### Problem Frame

Adopters reach recordbuf through the protobuf Gradle plugin (`site/docs/setup/gradle.md`) or ascopes' Maven plugin (`site/docs/setup/maven.md`).
The Gradle recipe has the adopter declare an ivy repository for the GitHub release zip, a configuration, an unpack task, a plugin path, a `builtins` removal and raw `option(...)` strings.
The Maven recipe adds `download-maven-plugin`, `os-maven-plugin` and a committed shell wrapper that was never tried on Windows.
Non-Java outputs (`.graphqls`, `META-INF/native-image/**`, `.schema.json`) land in the generated Java source dir, so every sample carries a hand-written `processResources` copy block.
The protobuf plugin's quirks leak into recordbuf: the Quarkus sample pre-creates configurations to work around source-set name mangling, and the fixtures and benchmarks drive its per-task DSL from Groovy because the Kotlin DSL is awkward there.
Each change to that recipe is recordbuf's support burden, and the generator's distribution as a per-platform launcher exists only because protoc runs plugins as native executables.

### Key Decisions

- **Replace, not wrap, the protobuf Gradle plugin.** The plugin runs generation itself, using protoc only to produce descriptors, as the CLI already does. This removes the coupling to the protobuf plugin's DSL and quirks; in return the plugin must provide protoc resolution, source-set wiring and the protobuf-java builtin itself.
- **Publish a thin generator jar to Maven Central.** This reverses the "generator is never published" rule for a jar without bundled protoc; the fat jar and the jlink release zips stay for the CLI. The build tool resolves the generator and `protoc` like any dependency, so Windows works and no launcher download is needed.
- **The generator is a resolved dependency of the build, not part of the plugin jar.** This keeps the plugin small and lets this repository point it at the `:recordbuf-generator` project, which removes the bootstrap problem.
- **Runtime dependencies stay manual.** The adopter declares `recordbuf-runtime`, `-json`, `-avro`, `-graphql`, `-grpc` as today; the docs remain the guide.
- **Every non-Java output is a resource.** One rule, no per-format routing: `.graphqls`, native-image metadata and `.schema.json` all land on the classpath.
- **Gradle first, Maven next.** This plan ships Gradle; the Maven plugin gets its own plan, and this one keeps the generation core build-tool-neutral.
- **Maven Central for the plugin, for now.** The plugin and its marker artifact ship in the existing JReleaser deployment, the channel the Maven plugin will also use. Until the Gradle Plugin Portal is set up, adopters add `mavenCentral()` to `pluginManagement` repositories; the `plugins {}` block and the type-safe DSL work unchanged.

### Requirements

**Generation**

- R1. Applying the plugin to a Java project generates recordbuf output for every source set that has protos, with no other plugin applied.
- R2. Each source set has proto source directories, defaulting to `src/<sourceSet>/proto`, which the adopter can add to or replace.
- R3. `recordbuf_options.proto` and the well-known types are importable with no include-path setup.
- R4. The adopter can add include-only proto directories or dependencies (imported, not generated).
- R5. Generation runs on a Java 25 runtime even when Gradle itself runs on an older JDK.
- R6. The protoc version is configurable, with a default aligned to the plugin's release.

**Output placement**

- R7. Generated `.java` files are registered as sources of their source set and compile without extra configuration.
- R8. Every generated non-Java file is registered as a resource of its source set and is packaged without a copy block.
- R9. Rerunning generation removes outputs of deleted protos.

**DSL**

- R10. The Kotlin DSL exposes typed properties for the known plugin parameters (for example `graphql`, `grpc`, `jsonSchema`, `nativeImage`, `avro`, `packageSuffix`, view naming).
- R11. A raw `option("key=value")` escape hatch passes any parameter the typed DSL does not yet cover.
- R12. Settings can be set project-wide and overridden per source set.
- R13. A `protobufJava` switch also emits protoc's built-in Java classes in the same run, for the `protobuf_java` interop.
- R14. The Groovy DSL works for the same settings; Kotlin DSL is the documented primary.

**Generator resolution**

- R15. By default the plugin resolves the generator jar matching its own version and the `protoc` executable for the build machine's platform from Maven Central.
- R16. The adopter can override the generator version or replace the generator with any dependency notation, including a project dependency.

**Build behavior**

- R17. Generation is incremental: an unchanged proto set and settings make the task up to date.
- R18. The task is cacheable and compatible with the configuration cache.
- R19. The plugin coexists with `com.google.protobuf` applied to the same project, on the same protos, without task or extension clashes.

**Repository adoption**

- R20. The fixtures, benchmarks and the four samples generate recordbuf output through the plugin.
- R21. Inside this repository the plugin and the generator are consumed from source, so no build needs a published release.
- R22. Fixtures keep the protobuf Gradle plugin only for their reference outputs: protobuf-java, grpc-java, and a protoc-launched recordbuf generation that the parity tests compare against.
- R23. The samples drop their `processResources` copy blocks and switch to the Kotlin DSL.

**Publishing and docs**

- R24. The thin generator jar and its `recordbuf-codegen` dependency are published to Maven Central with the other modules and added to the BOM.
- R25. The Gradle plugin and its plugin marker are published to Maven Central in the same deployment and on the same release tag as the other modules.
- R26. The Gradle setup page leads with the plugin (Kotlin, then Groovy) and keeps the protobuf-plugin recipe as an alternative for projects already on `com.google.protobuf`.
- R27. The generation core shared with the future Maven plugin does not depend on Gradle APIs.

### Acceptance Examples

- AE1. **Covers R8.** Given a source set with `graphql = true`, when the project builds a jar, then the jar contains `graphql/<pkg>/<stem>.graphqls` and no build script copies it.
- AE2. **Covers R12.** Given `graphql = true` project-wide and `graphql = false` on the `test` source set, when both generate, then only `main` output has a schema.
- AE3. **Covers R13, R19.** Given a project with both `com.google.protobuf` and the recordbuf plugin, when `protobufJava` is off in recordbuf, then protobuf-java classes come only from the protobuf plugin and no class is generated twice.
- AE4. **Covers R16, R21.** Given the fixtures build, when it runs from a clean checkout with no published generator, then the plugin uses the `:recordbuf-generator` project and generation succeeds.
- AE5. **Covers R9.** Given a proto that was generated before, when it is deleted and generation reruns, then its records and resources are gone from the outputs.

### Success Criteria

- Fixtures' recordbuf output is byte-identical before and after moving to the plugin: the frozen goldens and `CliParityTest` stay green with no golden edits.
- A new adopter's Gradle setup is a `plugins` entry, the runtime dependencies and optional typed settings, with no repository, unpack or copy configuration.
- The Gradle recipe works on Windows, Linux and macOS.

### Scope Boundaries

**Deferred for later**

- The Maven plugin (its own plan, on the core from R27).
- Publishing to the Gradle Plugin Portal (needs an account; adding it later changes nothing for adopters except dropping the `pluginManagement` repository line).
- Descriptor-set output from the plugin.
- Arbitrary third-party native protoc plugins (grpc-java and the like). Fixtures keep the protobuf plugin for this.
- Automatic runtime dependency management.

**Outside this work**

- Changing the generator's output or plugin parameters.
- Removing the GitHub release zips or the CLI's bundled protoc.

### Dependencies / Assumptions

- protoc stays published on Maven Central per platform (`com.google.protobuf:protoc:<ver>:exe:<classifier>`).
- The generator jar without bundled protoc fits Central's size limits. The bundled protoc binaries are assumed to be the bulk of the ~20 MB fat jar.
- The generator's google-java-format step needs `--add-exports` flags, which a forked Java 25 process can take.

### Sources / Research

- `site/docs/setup/gradle.md`, `site/docs/setup/maven.md`: the current adopter recipes.
- `samples/petstore/build.gradle`, `samples/petstore-quarkus/build.gradle`: copy blocks and the configuration-name workaround.
- `fixtures/build.gradle`, `benchmarks/build.gradle`: protobuf-plugin usage, including the protobuf-java and grpc-java reference outputs.
- `docs/plans/2026-11-30-001-feat-standalone-cli-plan.md`: the CLI that builds the `CodeGeneratorRequest` in-process, the pattern the plugin reuses.
- `STRATEGY.md` "Not working on": the plugin stays within model generation.
- `generator/src/main/java/bijnagte/recordbuf/plugin/cli/`: `ProtoCommand`, `RequestBuilder` (protoc for descriptors only), `GeneratorOptions` (typed flags to the parameter string), `OutputWriter`, `ProtocCache.includeDir()` (well-known types and the options proto from the classpath).
- `generator/build.gradle.kts`: the plain jar has no bundled protoc (only `shadowJar` takes `stageProtoc`); `gjfJvmArgs` is the `--add-exports` list the worker JVM needs; the generator depends on the unpublished `:recordbuf-codegen`.
- `build.gradle.kts`: `publishedModules`, the checkstyle `.rec` source pattern, and the sample `Exec` tasks.
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/cli/CliParityTest.java` and the `recordbuf.cli.expectedDir` system property in `fixtures/build.gradle`.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **The generator CLI is the execution contract.** The Gradle task calls the CLI's `generate` command inside a process-isolated Gradle worker JVM; the Maven plugin will fork the same command. The CLI already discovers inputs, runs protoc for descriptors, builds the request and writes files, so the build-tool-neutral core of R27 is the CLI, not a new library. Adding a library would duplicate `ProtoCommand` and split the tested path.
- KTD2. **A worker with process isolation, on a Java 25 toolchain.** The worker JVM gets `gjfJvmArgs` and the generator classpath; Gradle keeps worker daemons warm across builds. This satisfies R5 on any Gradle JVM and isolates the generator's dependencies (avro-compiler's Jackson 2, graphql-java, google-java-format) from the build classpath. A plain `javaexec` was rejected for paying JVM startup on every run. The JVM arguments come from the generator itself: its jar carries a `META-INF/recordbuf/jvm.args` resource written from `gjfJvmArgs`, as the jlink zips already get `conf/jvm.args`. The task reads it from the resolved classpath, so the list never drifts between plugin and generator. The worker sets `recordbuf.cache.dir` under the Gradle user home, so the CLI's include-directory extraction stays out of the user's own cache and works in sandboxed CI.
- KTD3. **An embedded entry point, called reflectively.** The generator gains one public, logger-free method that runs a CLI command with given writers and returns the exit code, without `System.exit`. The worker action calls it by name through a `MethodHandle`, so the plugin jar never compiles against the generator, and any generator version that provides the entry point works (R16). A generator without it fails the task with a message naming the minimum compatible generator version and the `recordbufGenerator` configuration. `Main` stays a dispatcher and is unchanged.
- KTD4. **The CLI routes outputs.** `generate` gains `--resources-out <dir>` (every non-`.java` file goes there) and `--protobuf-java-out <dir>` (protoc's built-in `--java_out`, added to the same protoc run that writes the descriptor set). When any input imports `recordbuf_options.proto`, that file is added to the `--java_out` run too, so `recordbuf.RecordbufOptions`, which the protobuf-java output references, is generated; it stays out of the recordbuf `file_to_generate` list. Today fixtures and benchmarks get that class by adding the options dir as a proto source dir. Without the new flags the CLI behaves exactly as today, so `CliParityTest` and the release smoke test are unaffected.
- KTD5. **The plugin lives in an included build, `gradle-plugin/`, targeting Java 17.** Root `settings.gradle.kts` adds `pluginManagement { includeBuild("gradle-plugin") }`, so fixtures and benchmarks apply it by id with no release (R21). Plugin code runs in Gradle's JVM, so it compiles with `--release 17`: the project's Java 25 rule does not apply to it. The root `subprojects {}` gates do not reach an included build, so it wires Spotless, Checkstyle (reusing `config/checkstyle/checkstyle.xml`), Error Prone with NullAway, and `-Werror` itself. Minimum Gradle: 9.0.
- KTD6. **The generator and protoc are configurations with default dependencies.** `recordbufGenerator` defaults to `io.github.bijnagte.recordbuf:recordbuf-generator:<plugin version>`; `recordbufProtoc` defaults to `com.google.protobuf:protoc:<protocVersion>:<classifier>@exe`, with the classifier detected from `os.name`/`os.arch` (the five classifiers `stageProtoc` already lists). Declaring any dependency on a configuration replaces its default. `recordbufGenerator` requests `Usage=java-runtime`, `Category=library`, `LibraryElements=jar` and `Bundling=external`, so a project dependency or an included-build substitution picks the plain jar with its runtime dependencies, never the Shadow fat jar. The plugin version is written into a resource at plugin build time. Inside this repository fixtures and benchmarks declare `recordbufGenerator(project(":recordbuf-generator"))`; the samples get the same through `includeBuild("../..")` substitution.
- KTD7. **The resolved protoc and generator classpath are copied by content hash.** Files in the Gradle cache are not executable, so the task copies protoc into its own build directory, sets the executable bit, and passes it to the CLI with `--protoc`. The generator classpath is copied the same way into a content-hashed directory before it goes to the worker. Gradle reuses a worker daemon by classpath *paths*, and in this repository the generator jar is rebuilt at the same path, so without the copy a warm daemon could keep running the old classes. The copy also stops the daemon from holding the project jar open on Windows.
- KTD8. **Output layout separate from the protobuf plugin.** Per source set: `build/generated/sources/recordbuf/<sourceSet>/java` (records), `build/generated/sources/recordbuf/<sourceSet>/protobuf-java` (only with `protobufJava`), and `build/generated/resources/recordbuf/<sourceSet>`. The task deletes its output directories before generating (R9); Gradle's up-to-date check makes that a non-issue for incremental builds.
- KTD9. **Task inputs make staleness impossible.** Inputs are the proto source files, the include files, the parameter string, the `protobufJava` flag, the protoc file, and the generator classpath with classpath normalization. A generator change re-runs generation, which replaces the fixtures' `inputs.dir(installDist)` workaround. The task is `@CacheableTask` and uses no `Project` at execution time (R18).
- KTD10. **DSL: one `recordbuf` project extension holding a `sourceSets` container.** The container has one element per Java source set, created automatically. Each element's properties take the project-wide values as conventions (R12). The Kotlin DSL generates no type-safe accessor for an extension added to a `SourceSet`, which is why the protobuf plugin ships Kotlin extension functions for `proto {}`. A container on the project extension is type-safe in Kotlin with no such functions. The protobuf plugin's names are `protobuf` and `proto`, so nothing clashes (R19). Properties are Gradle `Property`/`ListProperty` types, which gives Groovy the same DSL (R14). Include-only dependencies use one configuration per source set: `recordbufImport` for main and `<sourceSet>RecordbufImport` for others (R4).
- KTD11. **Publishing: the thin generator and `recordbuf-codegen` join `publishedModules`; the included plugin build publishes through its own `maven-publish` setup into the root staging repository.** Codegen is published rather than shaded into the generator jar, because shading would need its own POM rewriting for a module whose code is only generation-time. The generator's POM must list its library dependencies and not the shadow jar, so the Shadow variant is kept out of the `java` component. The plugin's jar and its marker (`io.github.bijnagte.recordbuf.gradle.plugin`) both carry the full Central POM fields (name, description, url, license, scm, developers), and the existing `jreleaserDeploy` uploads them. The BOM gains the generator and codegen constraints.
- KTD12. **Parity keeps an independent reference.** Fixtures keep a protobuf-plugin generation of the test protos through the `installDist` launcher, in a dedicated `parityReference` source set whose proto dir is `src/test/proto`. protobuf-gradle-plugin adds every generate task's output to its source set's Java sources, so the reference cannot live in `test`: it would compile twice there. Nothing depends on `parityReference`'s compile task. The protobuf plugin's `test` proto dirs are emptied so it generates nothing for the test set. `CliParityTest` and a new plugin parity test both compare against the `parityReference` output. The reference stays the real protoc-plugin protocol, so neither the CLI nor the Gradle plugin is checked against itself.

### High-Level Technical Design

Generation path for one source set:

```mermaid
flowchart TB
  DSL[recordbuf extension: project-wide and per source set] --> Task[RecordbufGenerate task]
  Gen[recordbufGenerator configuration] --> Task
  Protoc[recordbufProtoc configuration] --> Task
  Task -->|process-isolated worker, Java 25, gjfJvmArgs| Entry[generator embedded entry point]
  Entry --> CLI[CLI generate command]
  CLI -->|descriptor set, optional --java_out| PB[protoc]
  CLI --> Java[generated/sources/recordbuf/ss/java]
  CLI --> Res[generated/resources/recordbuf/ss]
  CLI --> PJ[generated/sources/recordbuf/ss/protobuf-java]
  Java --> SrcSet[source set java srcDirs]
  PJ --> SrcSet
  Res --> ResSet[source set resources srcDirs]
```

The DSL as an adopter sees it (directional, not an exact API):

```kotlin
plugins { java; id("io.github.bijnagte.recordbuf") version "<v>" }

recordbuf {                       // project-wide conventions
  protocVersion = "4.36.2"
  graphql = true
  jsonSchema = true
  option("view_suffix=Shape")     // raw escape hatch, wins over a typed property
}

recordbuf {
  sourceSets {
    named("main") { srcDir("../proto"); protobufJava = true }
    named("test") { graphql = false }
  }
}

dependencies { recordbufImport("com.example:shared-protos:1.0") }  // main include-only
```

The worker passes each set typed property as its CLI flag (`avro`, `avroLogicalTypes`, `graphql`, `graphqlPlainTypes`, `grpc`, `jsonSchema`, `jsonSchemaVersion`, `micronautSerde`, `nativeImage`, `packageSuffix`) and each raw option as its own `--opt key=value`, so the CLI's `GeneratorOptions` does the merging and the key-clash rule; the plugin has no second copy of it. `viewPrefix` and `viewSuffix` have no CLI flag and go through `--opt view_prefix=…`/`--opt view_suffix=…`. An unset property is omitted, so the generator's own default applies.

### Assumptions

- The thin generator's transitive dependencies all resolve from Central. `:recordbuf-codegen` is the only unpublished one, and KTD11 publishes it.
- Gradle's worker API process isolation accepts a toolchain executable and JVM arguments (`forkOptions`), as it has since Gradle 6.
- The CLI's include directory is keyed by content hash, so concurrent workers sharing the `recordbuf.cache.dir` from KTD2 are safe.
- The plugin does not forward `--verbose`: `ProtoCommand` sets a system property for it, which would persist in a warm worker daemon.

### Sequencing

Phase A (U1, U2) and the U3 scaffolding can land before the plugin exists. U4 needs U1 and U3. Phase C (U5, U6, U7) needs U4. Phase D: U8 needs U2 and U4; U9 needs U5, U7 and U8.

```mermaid
flowchart TB
  U1 --> U4
  U3 --> U4
  U4 --> U5
  U4 --> U6
  U4 --> U7
  U2 --> U8
  U4 --> U8
  U5 --> U9
  U7 --> U9
  U8 --> U9
```

### Risks

| Risk | Mitigation |
|---|---|
| Fixtures output drifts during migration (different include order, comments, parameter string) | U5 diffs the whole `.rec` tree before and after, file by file; any difference is a stop condition, not a golden edit. |
| The Shadow plugin adds its variant to the published generator, pulling the fat jar | U2 checks the staged POM and module metadata list library dependencies only. |
| Worker daemons keep a stale generator | KTD9 re-runs the task; KTD7's content-hashed classpath copy gives a changed jar a new path, so a new daemon. A U4 functional test proves it. |
| Coexistence breaks when both plugins read `src/main/proto` | AE3 is a functional test; fixtures prove it for real. |
| Windows protoc path and executable handling | U4's functional tests run on a Windows CI job (U8). |

---

## Implementation Units

### U1. CLI output routing and embedded entry point

**Goal:** Give the CLI the two output flags and a stable in-process entry the Gradle worker can call.

**Requirements:** R7, R8, R13, R27; KTD1, KTD3, KTD4.

**Dependencies:** none.

**Files:**
- `generator/build.gradle.kts` (the `jvm.args` resource)
- `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GenerateCommand.java`
- `generator/src/main/java/bijnagte/recordbuf/plugin/cli/OutputWriter.java`
- `generator/src/main/java/bijnagte/recordbuf/plugin/cli/RequestBuilder.java`
- `generator/src/main/java/bijnagte/recordbuf/plugin/cli/ProtoCommand.java`
- `generator/src/main/java/bijnagte/recordbuf/plugin/cli/Embedded.java` (new; name is the implementer's call)
- `generator/src/test/java/bijnagte/recordbuf/plugin/cli/GenerateCommandTest.java`, `OutputWriterTest.java`, `RequestBuilderTest.java`, `EmbeddedTest.java` (new)

**Approach:**
- `OutputWriter` splits the response by name: `.java` files to `--out`, everything else to `--resources-out` when it is given. Both directories get the same path-safety check.
- `RequestBuilder` adds `--java_out=<dir>` to its existing protoc run when `--protobuf-java-out` is set, plus `recordbuf_options.proto` as a protoc input when any input imports it (KTD4).
- The generator jar gains `META-INF/recordbuf/jvm.args`, generated from `gjfJvmArgs` in `generator/build.gradle.kts` (KTD2).
- The entry point builds `RecordbufCommand.commandLine()` with the caller's writers and returns `execute(args)`. It must not set system properties other than through `--verbose`, and it never exits the JVM.
- The success line that `generate` prints names both directories when both are used.

**Patterns to follow:** `GeneratorOptions` flag style; `CliHarness` in the tests.

**Test scenarios:**
- With `--resources-out`, a request with `graphql=on`, `jsonschema=on` and `native_image=on` puts every `.java` under `--out` and the `.graphqls`, `.schema.json` and `META-INF/native-image/**` files under `--resources-out`, and nothing else anywhere.
- Without `--resources-out`, the output tree is identical to today's (one directory).
- `--protobuf-java-out` writes protoc's Java classes for the inputs there, and the records are unchanged.
- With `--protobuf-java-out` and an input importing `recordbuf_options.proto`, the output includes `recordbuf/RecordbufOptions.java`, and the protobuf-java output compiles against protobuf-java alone; the recordbuf response has no file for the options proto.
- The generator jar contains `META-INF/recordbuf/jvm.args`, and its lines equal `gjfJvmArgs`.
- An unsafe file name is refused before anything is written to either directory.
- The entry point returns 0 on success and 1 on a protoc error, writes the error to the given err writer, and leaves the JVM running.
- The entry point twice in one JVM with different arguments gives independent results (no leaked state).

**Verification:** generator tests and its coverage gate pass; `CliParityTest` passes unchanged.

### U2. Publish the thin generator and codegen

**Goal:** Make `recordbuf-generator` and `recordbuf-codegen` resolvable from Central with correct POMs.

**Requirements:** R15, R24; KTD11.

**Dependencies:** none (the first release that ships it must also contain U1).

**Files:**
- `build.gradle.kts` (`publishedModules`)
- `generator/build.gradle.kts` (keep the Shadow variant out of the published component; jar manifest unchanged)
- `bom/build.gradle.kts`
- `generator/src/main/java/.../package-info.java` and codegen Javadoc only if doclint fails the javadoc jar

**Approach:** Add both modules to `publishedModules`, so they get the POM, sources and javadoc jars and the staging repository. Javadoc runs with `-Xdoclint:all,-missing`; fix whatever it reports. The generator stays an `application`; publishing uses the plain jar.

**Test scenarios:**
- Test expectation: no behavioral change; this is publishing configuration. Proof is the staged output (below).

**Verification:** `./gradlew -PreleaseVersion=0.1.1-test publishAllPublicationsToStagingRepository` stages `recordbuf-generator` and `recordbuf-codegen` with jars, sources and javadoc; the generator POM lists its libraries (protobuf-java, codegen, json, options, avro-compiler, graphql-java, google-java-format, picocli, slf4j) and no `-all` jar; the generator jar contains no `protoc/` entries; the BOM lists both modules.

### U3. Included plugin build scaffolding

**Goal:** Create `gradle-plugin/` as an included build with the project's quality gates and versioning.

**Requirements:** R21, R25; KTD5.

**Dependencies:** none.

**Files:**
- `gradle-plugin/settings.gradle.kts`, `gradle-plugin/build.gradle.kts` (new)
- `settings.gradle.kts` (root: `pluginManagement { includeBuild("gradle-plugin") }`)
- `gradle/libs.versions.toml` (shared through `versionCatalogs` in the included build's settings)
- `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/package-info.java` (new, `@NullMarked`)

**Approach:** `java-gradle-plugin` with id `io.github.bijnagte.recordbuf`, implementation class in `bijnagte.recordbuf.gradle`. `--release 17`. Spotless with Google Java Format, Checkstyle with the root config, Error Prone and NullAway (`OnlyNullMarked`) with the same promoted checks as the other modules, and `-Werror`. Version from the `releaseVersion` property (command-line `-P` reaches included builds), group `io.github.bijnagte.recordbuf`. A generated resource carries the plugin version for KTD6. The `maven-publish` setup reuses the root POM fields and stages into the root `build/staging-deploy`.

**Test scenarios:**
- Test expectation: none -- scaffolding. U4 adds the plugin's behavior and tests.

**Verification:** `./gradlew build` from the root builds and checks the included build (wire its `check` into root `check`); a deliberate format or NullAway violation in the plugin fails the build.

### U4. The plugin: DSL, configurations, task and source-set wiring

**Goal:** Implement R1–R19 in the plugin.

**Requirements:** R1–R19, AE1, AE2, AE3, AE5; KTD2, KTD3, KTD6–KTD10.

**Dependencies:** U1, U3.

**Files (new, under `gradle-plugin/src/`):**
- `main/java/bijnagte/recordbuf/gradle/RecordbufPlugin.java`
- `main/java/bijnagte/recordbuf/gradle/RecordbufExtension.java` (project-wide, holds the `sourceSets` container)
- `main/java/bijnagte/recordbuf/gradle/RecordbufSourceSet.java` (container element)
- `main/java/bijnagte/recordbuf/gradle/RecordbufGenerate.java` (task)
- `main/java/bijnagte/recordbuf/gradle/GenerateAction.java`, `GenerateParameters.java` (worker)
- `main/java/bijnagte/recordbuf/gradle/Platforms.java` (protoc classifier)
- `test/java/...` unit tests; `functionalTest/java/...` TestKit tests; `functionalTest/stub-generator/` (a tiny generator stand-in)

**Approach:**
- On `java` plugin: for each source set register `generate<SourceSet>Recordbuf` (main: `generateRecordbuf`), add the output dirs to `java` and `resources` with task dependency through `srcDir(taskProvider.map …)`.
- Proto sources default to `src/<ss>/proto`; `srcDir`/`setSrcDirs` adjust them. The worker passes each existing proto source dir as an input directory (each is its own include root in the CLI), so descriptor names match what protoc sees today; missing or empty dirs are dropped before the call, because the CLI rejects them. Include-only inputs are `-I` directories plus the source set's import configuration (KTD10); its jars are unpacked to `.proto` files by a sync task. The well-known types and `recordbuf_options.proto` need nothing: the CLI provides them.
- A source set with no `.proto` files skips generation (`@SkipWhenEmpty` on the sources).
- The worker action builds the `generate` argument list (inputs, `-I` roots, `--protoc`, `--out`, `--resources-out`, optional `--protobuf-java-out`, `--opt` for the parameter) and calls the entry point; a non-zero exit fails the task with the err writer's text.
- Typed properties become CLI flags and raw options become `--opt` arguments, as described under the DSL sketch; the CLI does the merging.
- The worker reads `META-INF/recordbuf/jvm.args` from the resolved generator classpath for its JVM arguments, and copies protoc and the classpath per KTD7.

**Execution note:** Write the TestKit tests first against the stub generator; they define the wiring contract. The stub implements the same embedded entry point (KTD3), records its arguments, and writes a fixed `.java` and a fixed resource, so wiring tests run fast without the real generator. Functional tests resolve the real protoc from Central.

**Test scenarios:**
- Covers AE1. A project with `graphql = true` and the stub generator writing a `.graphqls`: `jar` contains it at its relative path; the build script has no copy block.
- Covers AE2. Project-wide `graphql = true`, `sourceSets.named("test") { graphql = false }`: the main task passes `--graphql=true`, the test task `--graphql=false`.
- Covers AE3. Apply `com.google.protobuf` and this plugin to one project with `src/main/proto`: both generate tasks run, task and extension names do not clash, and `compileJava` sees both output dirs once each.
- Covers AE5. Generate, delete one proto, generate again: its outputs are gone from both directories.
- Unset typed properties produce no CLI flag; `graphql = true` with a raw `option("graphql=off")` produces `--graphql=true --opt graphql=off` (the CLI resolves the clash); `viewSuffix = "Shape"` produces `--opt view_suffix=Shape`.
- The default `src/main/proto` missing plus `srcDir("../proto")` present: generation uses only the existing dir and succeeds.
- Rebuild the stub generator jar at the same path with different output: the next build in the same Gradle daemon produces the new output.
- A generator jar without the entry point fails the task with the minimum-version message.
- A `test` import configuration's proto is importable from test protos and not generated.
- A source set with no protos has its task skipped (NO-SOURCE) and contributes no directories that break compilation.
- Second build with no changes: task UP-TO-DATE; change a proto, an option, or the generator jar: task re-runs.
- `--configuration-cache` twice: the second build reuses the cache with no problems reported; `--build-cache` with a clean output dir: FROM-CACHE.
- `recordbufGenerator` with an explicit dependency replaces the default; the default resolves to the plugin's own version.
- Protoc classifier detection for each of the five supported platforms (unit test over `os.name`/`os.arch` inputs); an unsupported platform fails with a message naming `recordbufProtoc` as the override.
- A generator exit code 1 fails the task with the generator's message in the failure.
- The Groovy DSL configures the same properties (one functional test with a `build.gradle`).
- The stub runs the `--protoc` it receives with `--version` and fails otherwise, so every functional test proves the resolved protoc is executable on the host OS (the Windows CI job relies on this). The real generator end to end is proven by U5's parity test and the samples, not here.

**Verification:** the plugin's unit and functional tests pass; its own `check` (Spotless, Checkstyle, Error Prone) is green.

### U5. Fixtures on the plugin, with the parity reference

**Goal:** Generate the fixtures' recordbuf output through the plugin, byte-identical, keeping the protobuf plugin for references only.

**Requirements:** R20, R21, R22, AE4; KTD8, KTD12; success criterion 1.

**Dependencies:** U4.

**Files:**
- `fixtures/build.gradle`
- `build.gradle.kts` (root checkstyle `.rec` source pattern, Spotless target for the fixtures' `.rec` output)
- `fixtures/build.gradle` JaCoCo `.rec` class and source paths
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/cli/CliParityTest.java`
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/cli/GradlePluginParityTest.java` (new; or a parameterized extension of `CliParityTest`)

**Approach:**
- Apply the plugin alongside `com.google.protobuf`. `recordbufGenerator(project(":recordbuf-generator"))`. Main: `packageSuffix = ".rec"`, `graphql`, `jsonSchema`, `nativeImage` on. Test: the same three on, no suffix.
- The protobuf plugin's main task keeps the java builtin and the grpc plugin and drops the recordbuf plugin; the options proto stays its source dir for `RecordbufOptions`. Its `test` proto dirs are emptied, and a `parityReference` source set runs only the recordbuf plugin through the launcher (KTD12).
- Point `recordbuf.cli.expectedDir` and the new parity test at the `parityReference` output.
- Delete the `processResources` copy blocks and the `inputs.dir(installDist)` workaround for the moved tasks.
- Point the checkstyle, Spotless, JaCoCo and Error Prone `excludedPaths` patterns at the new layout. The `.*/proto/main/java/.*` and grpc excludes stay for the protobuf plugin's references.
- Before the switch, copy the current `build/generated/sources/proto/{main,test}/recordbuf` trees aside; after it, diff them file by file against the new java and resources trees. Any difference is a stop condition.

**Execution note:** Capture the pre-migration output before touching `fixtures/build.gradle`.

**Test scenarios:**
- Covers AE4. From a clean checkout with nothing in `~/.m2` or the Central cache for recordbuf, fixtures generation uses the `:recordbuf-generator` project and succeeds.
- The resolved generator classpath contains the plain generator jar and slf4j-simple and no `-all` jar.
- The pre/post diff of every generated file (main and test) is empty.
- `CliParityTest` passes against the protoc-launched reference directory.
- The new parity test: the plugin's test-set java and resources trees, merged, equal the reference tree byte for byte.
- All existing fixtures tests, the golden matrix and the coverage gate pass with no golden edits.

**Verification:** `./gradlew :recordbuf-fixtures:check` green; `git status` shows no golden changes.

### U6. Benchmarks on the plugin

**Goal:** Move `:recordbuf-benchmarks` to the plugin.

**Requirements:** R20, R21.

**Dependencies:** U4.

**Files:** `benchmarks/build.gradle`.

**Approach:** The benchmarks need the protobuf-java reference beside the records, so use `protobufJava = true` and drop the protobuf plugin entirely. Then the WKT extraction task and the launcher dependency go too. Update the Error Prone `excludedPaths` from `/proto/main/java/` to the `protobuf-java` output dir.

**Test scenarios:**
- Test expectation: none -- build configuration. The benchmarks compiling, and `jmhJar` building, are the proof.

**Verification:** `./gradlew :recordbuf-benchmarks:check :recordbuf-benchmarks:jmhJar` green with no options-proto source dir (KTD4 supplies `RecordbufOptions`); a short `-PprofileQuick` run starts.

### U7. Samples on the plugin, in the Kotlin DSL

**Goal:** The four samples use the plugin and the Kotlin DSL, with no copy blocks and no protobuf plugin.

**Requirements:** R20, R21, R23.

**Dependencies:** U4.

**Files:**
- `samples/petstore/build.gradle` → `build.gradle.kts`, same for `petstore-dgs`, `petstore-micronaut`, `petstore-quarkus`
- `samples/*/settings.gradle.kts` (add `pluginManagement { includeBuild("../../gradle-plugin") }`)
- `build.gradle.kts` (root sample `Exec` tasks: depend on the generator `jar` and the plugin build instead of `installDist`)
- `samples/petstore-quarkus/src/test/...` only if `PetStoreProtoShapeTest`'s descriptor inputs move

**Approach:**
- Sources: `recordbuf { sourceSets { named("main") { srcDir("../proto") } } }`; Quarkus keeps `src/main/recordbuf-proto` and sets `nativeImage = true`. GraphQL samples set `graphql = true` on main only.
- The `recordbuf-root` includeBuild already substitutes `recordbuf-generator`, so no generator declaration is needed.
- Quarkus: removing the protobuf plugin removes the configuration-name workaround. Its two descriptor sets for the shape test come from a small task over protoc resolved through the `recordbufProtoc` configuration (descriptor output stays out of the plugin, per Scope Boundaries). The task copies protoc and sets the executable bit, as KTD7 does, and passes the options proto dir and the protobuf-java well-known types as `-I` roots.
- The shared scenario sources, Spotless and test wiring are converted as they are, with no behavior change.

**Test scenarios:**
- Each sample's full test suite (including the shared scenarios) passes unchanged.
- The petstore jar contains `graphql/**/petstore.graphqls`; the Quarkus jar contains `META-INF/native-image/recordbuf-generated/**`.
- `PetStoreProtoShapeTest` still compares the two descriptor sets.

**Verification:** root `./gradlew check` runs all four sample builds green; `samples-native.yml` still builds the native images (run by hand through `workflow_dispatch`).

### U8. Release and CI wiring

**Goal:** Ship the plugin, generator and codegen in the existing deployment, and prove the plugin on every OS.

**Requirements:** R24, R25; success criterion 3.

**Dependencies:** U2, U4.

**Files:**
- `.github/workflows/publish.yml` (stage the included build's publications too)
- `.github/workflows/build.yml` (a matrix job: ubuntu, macos, windows, running the plugin's functional tests and the smoke build)
- `gradle-plugin/smoke/` (new: a minimal Kotlin DSL project with `pluginManagement { includeBuild("..") }` and `includeBuild("../..")`, one proto importing `recordbuf_options.proto`, `graphql = true`, `protobufJava = true`)
- `generator/build.gradle.kts` (JReleaser `maven` deployer: no change expected if staging is shared; check that it picks up the plugin's marker POM, whose packaging is `pom`)

**Approach:** The release runs one staging task that covers the root and the included build (`gradle.includedBuild("gradle-plugin").task(":publishAllPublicationsToStagingRepository")` from a root aggregate). JReleaser's POM checks must accept the marker artifact; if they reject it for missing sources/javadoc, configure that artifact's exemption in the deployer.

**Test scenarios:**
- Test expectation: none -- CI and release configuration. Proof is the dry run below.

**Verification:** the smoke build's `jar` contains the generated records, `RecordbufOptions`, and the `.graphqls` on every OS in the matrix, which runs the real generator in a Java 25 worker on Windows; `./gradlew -PreleaseVersion=0.1.1-test publishAllPublicationsToStagingRepository` stages the plugin jar and marker alongside the modules; the JReleaser dry run from AGENTS.md passes its POM checks; the Windows CI job is green.

### U9. Documentation

**Goal:** Adopters find the plugin first; the repository docs match the new modules.

**Requirements:** R26.

**Dependencies:** U5, U7, U8.

**Files:**
- `site/docs/setup/gradle.md` (plugin first, Kotlin then Groovy tabs, `pluginManagement` repository line, the typed-property table pointing at `reference/plugin-parameters.md`; the protobuf-plugin recipe moves to an "Already using com.google.protobuf" section)
- `site/docs/setup/index.md`, `site/docs/modules/index.md` (generator and codegen on Central; when to use the plugin vs the CLI)
- `site/docs/reference/plugin-parameters.md` (typed property name per parameter)
- `site/docs/guides/petstore.md` (the GraphQL row's build reference)
- `README.md`, `AGENTS.md` (module list, `gradle-plugin/` included build and its Java 17 exception, generator now published, fixtures' reference outputs, output paths)
- `CONCEPTS.md` only if a domain term is missing

**Approach:** Use the site's Jinja version macros, never a literal version. `site/docs/setup/maven.md` does not change until the Maven plugin plan. Re-run the Gradle recipe against a released version after the first release that contains the plugin, as the site rules require.

**Test scenarios:**
- Test expectation: none -- documentation. The docs workflow builds the site.

**Verification:** `mkdocs build --strict` (the docs workflow) passes; every recipe on the Gradle page matches what U7's samples do.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Full build (compile, tests, Spotless, Checkstyle, Error Prone, coverage, samples) | `./gradlew build` | every unit |
| Generator tests and coverage | `./gradlew :recordbuf-generator:check` | U1, U2 |
| Plugin unit and functional tests | `./gradlew -p gradle-plugin check` (also run by root `check`) | U3, U4 |
| Fixtures byte-identical | pre/post file diff of the generated trees (U5) | U5 |
| Goldens untouched | `git status fixtures/src/test/resources/golden` shows no modified files | U5 |
| Staged publications | `./gradlew -PreleaseVersion=0.1.1-test publishAllPublicationsToStagingRepository` | U2, U8 |
| JReleaser POM checks | the dry run in AGENTS.md *Publishing* | U8 |
| Docs | the docs workflow's `mkdocs build` | U9 |
| Cross-platform | the `build.yml` matrix job | U8 |

---

## Definition of Done

- R1–R27 are each met by a unit above, and AE1–AE5 each have a passing test.
- `./gradlew build` is green from a clean checkout with nothing published (AE4).
- Fixtures' generated output is byte-identical to the pre-migration output; no golden changed; no coverage minimum lowered.
- Fixtures, benchmarks and all four samples build without `installDist` on their generation path (fixtures keep it only for the parity reference).
- The staged release contains the thin generator, `recordbuf-codegen` and the plugin with its marker, and the BOM lists `recordbuf-generator` and `recordbuf-codegen`.
- The Gradle setup page leads with the plugin, and `AGENTS.md` describes the included build and the new published modules.
- No dead-end or experimental code from abandoned approaches is left in the diff.
