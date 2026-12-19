---
title: recordbuf Maven Plugin - Plan
type: feat
date: 2026-12-19
topic: recordbuf-maven-plugin
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-plan-bootstrap
execution: code
---

# recordbuf Maven Plugin - Plan

## Goal Capsule

- **Objective:** Ship a first-party recordbuf Maven plugin (`io.github.bijnagte.recordbuf:recordbuf-maven-plugin`) that does for Maven builds what the Gradle plugin does for Gradle: resolve the generator and protoc, run generation, and wire the outputs into the build. Convert `samples/petstore-quarkus` to a Maven build that uses it, and rewrite the Maven docs around the first-party plugin.
- **Product authority:** the repository owner. Scope confirmed in conversation: convert the Quarkus sample (the owner noted it is not yet a source for docs snippets, so it is the low-risk sample to convert); the other samples stay on Gradle.
- **Stop conditions:** changing the generator or its CLI (the plugin is an adapter over the existing execution contract); changing the content of an existing golden; breaking any Gradle sample; a docs page that hard-codes a version instead of using the `site/main.py` macros. Each one stops the run and is surfaced, not worked around.
- **Execution profile:** Deep, seven units in three phases (the plugin, adoption and release, docs). Units within a phase may land as separate commits; every unit leaves `./gradlew build` green.
- **Product Contract preservation:** n/a (bootstrap plan; no upstream contract).

---

## Product Contract

### Summary

A first-party `recordbuf-maven-plugin` owns proto generation for Maven builds: it resolves the thin generator jar and the platform protoc from Maven Central (or the local repository in this repo's CI), runs the generator's embedded entry point on a forked JVM, registers the generated Java on the compile source roots and every other output as resources, and mirrors the Gradle plugin's configuration surface. The Quarkus sample becomes the first Maven-build sample, and the docs site's Maven page documents the first-party plugin instead of the download-zip recipe.

### Problem Frame

Maven adopters reach recordbuf through ascopes' `protobuf-maven-plugin` plus `download-maven-plugin`, `os-maven-plugin`, and a committed shell wrapper that was never tried on Windows (`site/docs/setup/maven.md`). The Gradle plugin removed that recipe for Gradle; Maven adopters still carry it, the repo has no Maven-build sample to exercise the path, and the Windows story is a note ("use WSL or write a `.bat` wrapper (not tried here)"). The generator's execution contract is already build-tool-neutral (the Gradle plugin plan's R27: the CLI and its embedded entry point, no Gradle APIs), so the Maven plugin is a thin adapter over the same core — and the Maven Wrapper (`mvnw`, per the owner) means neither the repo nor CI needs a preinstalled Maven.

### Requirements

**The plugin**

- R1. A new `maven-plugin/` directory: a standalone Maven build (pom + Maven Wrapper) producing `io.github.bijnagte.recordbuf:recordbuf-maven-plugin` with a generated plugin descriptor. Its version comes from the same single-source release mechanism as the Gradle side (the release tag), never a hard-coded version in the docs or the pom default drifting from it.
- R2. Generation runs the generator's embedded entry point (`bijnagte.recordbuf.plugin.cli.Embedded.run`) on a **forked JVM**, passing the same `generate` command line the Gradle plugin assembles (proto roots, `-I` include roots, `--protoc`, `--out`, `--resources-out`, `--protobuf-java-out`, typed flags, raw `--opt` options). The plugin does not compile against the generator; any generator version that has the entry point works.
- R3. Defaults resolve from Maven Central with no adopter-side configuration: the generator jar at the plugin's own version (overridable via the adopter's plugin `<dependencies>`), and `com.google.protobuf:protoc` at the pinned version with the platform classifier computed in Java (mirroring the Gradle plugin's platform mapping, including its "no binary for this platform" error and override hint). No `os-maven-plugin`, no per-OS profiles in the adopter's pom.
- R4. The configuration surface mirrors the Gradle plugin's: proto source directories (default `src/main/proto`, configurable per execution), include directories, the typed flags (`avro`, `avro-logical-types`, `avro-native`, `graphql`, `graphql-plain-types`, `grpc`, `jsonschema`, `jsonschema-version`, `micronaut-serde`, `native-image`, `package-suffix`, view prefix/suffix, `protobuf-java`), raw options, and a test-source generation execution alongside the main one.
- R5. Outputs are wired into the build without extra plugins in the adopter's pom: the main execution registers its generated Java on the compile source roots and its non-Java outputs on the resources roots; the test execution does the equivalent for the test roots. Output directories are deleted before every run, so outputs of deleted protos disappear.
- R6. The plugin jar (with sources and javadoc jars) is published to Maven Central in the same JReleaser deployment and release tag as the other modules, staged through the root staging repository. It is not added to the BOM (a build plugin, not a library — consistent with the Gradle plugin, which is published but unmanaged).
- R7. The module carries the repo's quality gates as far as Maven supports them, mirroring `gradle-plugin/build.gradle.kts`: Spotless with Google Java Format, Checkstyle with the shared root config, Error Prone + NullAway, `-Werror`, javadoc doclint (`-Xdoclint:all,-missing`), and a test suite (unit + functional) that runs as part of its build.

**The sample**

- R8. `samples/petstore-quarkus` becomes a Maven build (pom + `mvnw`): it generates from its own annotated proto copy, keeps the shared scenario suite (all four source directories), the shape guard (`PetStoreProtoShapeTest`), the framework tests, and the native scenario test path. Its Gradle build files are removed (single build per sample, no dual toolchain).
- R9. The sample consumes the in-repo (unreleased) artifacts the way the Gradle samples consume the in-repo generator: the root build installs the in-repo generator, plugin and libraries into the local repository before building the sample, and the sample's pom defaults its recordbuf version to the in-repo version (overridable with `-D`), so the sample always tests the current generator.
- R10. CI covers both new surfaces: the root `check` runs the Maven module's build and the converted sample through its wrapper; `samples-native.yml` drives the Quarkus native scenario test through the sample's Maven build.

**The docs**

- R11. `site/docs/setup/maven.md` is rewritten around the first-party plugin (setup, variations, non-Java outputs), with a short "already using protobuf-maven-plugin" migration note; `site/main.py` gains a `has_maven_plugin` flag mirroring `has_gradle_plugin`; `site/docs/install.md` and the sample READMEs are updated where they describe the build.
- R12. Repo-facing docs that enumerate the modules and samples (root `AGENTS.md`, root `README.md` where it lists them) are updated to include the Maven plugin and the converted sample.

### Success Criteria

- `./gradlew build` is green, including the new root tasks for the Maven module and the converted sample.
- The module's own build and tests pass (`./mvnw verify` inside `maven-plugin/`, also run by the root task).
- The converted sample builds and passes its full test suite under Maven, and its native scenario test passes in CI.
- The docs site builds, and the new Maven page renders with live version macros (no hard-coded versions).

### Scope Boundaries

- **Non-goals:** converting the other samples (Spring, DGS, Micronaut stay on Gradle); changing the generator, its CLI, or its embedded entry point; a registry/portal equivalent for Maven (Maven resolves plugins by coordinates; no marker artifact is needed, unlike Gradle's plugin marker).
- **Deferred to Follow-Up Work:**
  - Content-hashed classpath copies in the Gradle plugin's style (needed only for warm-daemon reuse; plain Maven runs a fresh JVM per build, so v1 skips it — revisit if mv-daemon support matters).
  - A dedicated plugin documentation page generated from the Mojo annotations (the `help` goal exists; a site page is follow-up).
  - Gradle-to-Maven migration notes for the other samples' adopters.

### Dependencies / Assumptions

- The generator's embedded entry point and `generate` CLI flags are stable (the Gradle plugin uses them today; no generator changes are required for this plan).
- `com.google.protobuf:protoc` stays published per platform on Maven Central (the Gradle plugin depends on it).
- GitHub CI runners can run the Maven Wrapper on all three OS families (the wrapper is a shell/batch script pair; no preinstalled Maven needed — the repo has no global `mvn` today either).
- The GraalVM setup in `samples-native.yml` is unchanged; only the build tool invocation changes.

### Sources / Research

- The Gradle plugin's sources are the surface to mirror: `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/` (`RecordbufPlugin`, `RecordbufGenerate`, `GenerateAction`, `GenerateParameters`, `GeneratorClasspath`, `GeneratorSettings`, `Platforms`, `RecordbufExtension`, `RecordbufSourceSet`) and its build (`gradle-plugin/build.gradle.kts`, `gradle-plugin/smoke/`).
- The Gradle plugin plan (`docs/plans/2026-12-13-001-feat-recordbuf-gradle-plugin-plan.md`): R27 (build-tool-neutral core) and its note that the Maven plugin follows in its own plan.
- The current Maven recipe being replaced: `site/docs/setup/maven.md`; the docs machinery: `site/main.py` (`_has_gradle_plugin` is the pattern for the new flag; the `maven(module)` macro for dependency snippets).
- The sample being converted: `samples/petstore-quarkus/` (build, its proto copy, the shape guard, the native task wiring) and `samples/scenarios/README.md` (the shared suite).
- Maven plugin tooling: `maven-plugin-plugin` (descriptor generation; 3.16.0 as of 2026-09), the Maven Plugin Testing Harness, and the Maven default lifecycle phases (the exact phase binding for the test execution is verified in the unit, not assumed).

---

## Planning Contract

### Key Technical Decisions

- KTD1. **The plugin is a standalone Maven build under `maven-plugin/`, not a Gradle subproject.** A Maven plugin's descriptor is generated by `maven-plugin-plugin` during `mvn package`, so the module is built by Maven. The root build wires it with an Exec task that runs its wrapper (the same pattern the root already uses for the Gradle samples), and the publish workflow stages its jar through the same staging repository the Gradle plugin stages into.
- KTD2. **The generation contract is the generator CLI, invoked in a forked JVM.** The Mojo assembles the same `generate` command line the Gradle plugin assembles and runs it on a forked JVM with the JVM arguments the generator jar declares in its `META-INF/recordbuf/jvm.args` resource (the `--add-exports` flags the generator needs). The fork is required because those flags cannot be applied to the JVM running Maven. Default JVM: the one running Maven (the docs already require JDK 25 to build); overridable via a plugin property. The entry point is looked up reflectively (as in the Gradle plugin), so the plugin never compiles against the generator.
- KTD3. **Protoc and the generator resolve at runtime, not through adopter-side profiles or extensions.** The Mojo resolves `com.google.protobuf:protoc:<version>` with the classifier computed in Java (mirroring `Platforms`) into the local repository, and takes the generator jar from the plugin's own declared dependencies (version = plugin version; an adopter overrides it by adding a plugin `<dependencies>` entry). This keeps the adopter's pom to a single plugin declaration — the Gradle UX — and avoids `os-maven-plugin` (a third-party extension) and per-OS activation profiles.
- KTD4. **Source registration is done by the Mojo on the `MavenProject`, not with build-helper in the adopter's pom.** The main execution (bound to `generate-sources`) adds its output directories to the project's compile source roots and resources; the test execution does the equivalent for the test roots before `test-compile`. The exact `MavenProject` registration APIs (and the test execution's phase binding) are verified in the unit; if any root kind cannot be registered at runtime, that root falls back to `build-helper-maven-plugin` in the module's own docs example, and the fallback is recorded here.
- KTD5. **Publishing joins the existing JReleaser deployment.** The module stages its jar, sources and javadoc jars into the root `build/staging-deploy` (the same directory the Gradle plugin's `maven-publish` stages into), and the existing `jreleaserDeploy` uploads it with the other modules under the same tag. Coordinates: `io.github.bijnagte.recordbuf:recordbuf-maven-plugin` (packaging `maven-plugin`). No marker artifact: Maven resolves plugins by coordinates.
- KTD6. **The sample consumes the in-repo artifacts through the local repository, mirroring the Gradle samples' `includeBuild` substitution.** The root build's sample task installs the in-repo artifacts first (the Gradle modules via `publishToMavenLocal`, the Maven module via its wrapper's `install`), and the sample's pom defaults its recordbuf version property to the in-repo version, overridable with `-Drecordbuf.version=...` to test a released version. This preserves the property that the samples always run the current generator.
- KTD7. **Tests mirror the Gradle plugin's two-layer structure.** Unit tests (JUnit 5) over the pure logic (command-line assembly, platform mapping, root overlap checks, `jvm.args` reading), and functional tests that install the plugin and a stub generator (mirroring the Gradle plugin's stub) into a temporary local repository and run a real Maven build in a temp project — the closest Maven equivalent of Gradle's TestKit functional tests. The converted Quarkus sample is the end-to-end integration, as the Gradle samples are for the Gradle plugin.

### High-Level Technical Design

The plugin is an adapter over the generator's existing contract. What it adds is resolution, a forked JVM, and output registration:

```mermaid
flowchart TB
  subgraph adopter["Adopter build (adopter pom)"]
    POM["build/plugins declaration<br/>(one plugin, no profiles)"]
  end
  subgraph plugin["recordbuf-maven-plugin (maven-plugin/)"]
    MOJO["GenerateMojo<br/>@Mojo(generate-sources)"]
    RES["Runtime resolution<br/>generator jar (plugin dependency)<br/>protoc (computed classifier)"]
    FORK["Forked JVM<br/>jvm.args from generator jar"]
  end
  subgraph generator["Generator (unchanged)"]
    EMBED["Embedded.run(args, out, err)"]
  end
  POM --> MOJO
  MOJO --> RES
  MOJO --> FORK
  FORK --> EMBED
  EMBED -->|".java -> compile roots<br/>others -> resource roots"| BUILD["Maven compile / package"]
```

The Gradle-to-Maven surface parity the plugin mirrors (the Maven side is the reference for adopters switching between the two):

| Gradle plugin | Maven plugin equivalent |
|---|---|
| `recordbuf { }` extension, typed properties | `<configuration>` on the plugin, typed parameters |
| `recordbuf.sourceSets { named("main") { … } }` | main execution (default) + optional test execution |
| `srcDirs` per source set | proto source directories parameter (default `src/main/proto`) |
| `recordbufProtoc` configuration | runtime resolution, computed classifier (KTD3) |
| `recordbufGenerator` configuration (default = plugin version) | plugin dependency (version = plugin version, overridable) |
| `option("k=v")` raw options | raw options parameter (same "later key wins" ordering) |
| `protobufJava`, `protocVersion` | matching parameters |
| Java 25 toolchain launcher | the JVM running Maven, overridable (KTD2) |
| `generate<SourceSet>Recordbuf` task | execution bound to `generate-sources` (+ test execution) |

### Assumptions

- The Quarkus sample is the conversion target and the other samples stay on Gradle (owner's call, confirmed in conversation).
- No generator changes are needed: the embedded entry point and the `generate` flags cover everything the Gradle plugin passes today.
- The docs keep their current machinery (version macros from Maven Central, `has_*` flags); the new page follows the same rules, and no page hard-codes a version.

### Sequencing

Phase A (the plugin): U1 → U2 → U3. Phase B (adoption and release): U4 → U5. Phase C (docs): U6 → U7. U6/U7 only need the plugin's user-facing surface (U2), so docs can start as soon as U2 lands; U5 needs U1 (the module exists to stage).

### Risks

- **The `MavenProject` root-registration APIs may not cover every root kind** (test resources especially). Mitigation: KTD4's fallback (build-helper in the module's own example) and the unit verifies registration before the functional tests build on it.
- **The version single-source mechanism differs between the two ecosystems** (a Gradle property vs a Maven property). Mitigation: U1 wires the Maven side to the same release tag through the publish workflow's `-D` flag, and the docs keep using the Central macro, so no page can drift.
- **The native scenario test path is Gradle-specific wiring** (a task that builds, launches on a free port, runs the ITs, and stops). Mitigation: U4 keeps the same observable behavior through a Maven profile or script that `samples-native.yml` invokes, and the workflow's GraalVM setup is untouched.
- **Windows untested by the current recipe.** Mitigation: the wrapper's batch script and the module's functional tests run on the CI matrix (the root `check` already runs on all three OS families), so the Windows path gets exercised for the first time.

---

## Implementation Units

### U1. Module scaffold and build wiring

**Goal:** A `maven-plugin/` Maven build that produces a descriptor-bearing plugin jar with the repo's quality gates, wired into the root build and the publish staging.

**Requirements:** R1, R7.

**Dependencies:** none.

**Files:**
- `maven-plugin/pom.xml` (new)
- `maven-plugin/mvnw`, `maven-plugin/mvn.cmd`, `maven-plugin/.mvn/wrapper/maven-wrapper.properties` (new; the official Maven Wrapper)
- `build.gradle.kts` (modify: a root verification task that runs the module's build through its wrapper, mirroring the `<name>Sample` task pattern)
- `config/checkstyle/checkstyle.xml` (reuse as-is; the module points at it)

**Approach:** Standalone Maven build (not a Gradle subproject — KTD1). `maven-plugin-plugin` generates the descriptor at `package`. Version property defaults to the in-repo version and is overridable from the release workflow (KTD5). The module wires Spotless (Google Java Format, `cleanup` off as in the root), Checkstyle (shared config), Error Prone + NullAway and `-Werror` through compiler args, as far as the Maven compiler plugin supports (the unit verifies the exact wiring; the Gradle plugin's `gradle-plugin/build.gradle.kts` is the reference for which checks and the promoted advisory list). The root task runs the module's `install` (which includes `verify`; the converted sample resolves the plugin from the local repository, KTD6) after the Gradle modules, and the sample task depends on it, mirroring the existing ordering comments.

**Test expectation:** none — the unit is build scaffolding; its verification is that its own build produces a descriptor-bearing jar and the root task runs it.

**Verification:** `./maven-plugin/mvnw verify` produces `target/recordbuf-maven-plugin-*.jar` containing `META-INF/maven/plugin.xml`; the root task runs it as part of `./gradlew build`.

### U2. The generate Mojo

**Goal:** The plugin's generation: both executions (main and test), resolution, the forked JVM, and output registration.

**Requirements:** R2, R3, R4, R5.

**Dependencies:** U1.

**Files:**
- `maven-plugin/src/main/java/bijnagte/recordbuf/maven/GenerateMojo.java` (new)
- `maven-plugin/src/main/java/bijnagte/recordbuf/maven/GeneratorLauncher.java` (new; the forked-JVM invocation, mirroring `GenerateAction`)
- `maven-plugin/src/main/java/bijnagte/recordbuf/maven/ProtocResolver.java` (new; runtime resolution with the computed classifier, mirroring `Platforms`)
- `maven-plugin/src/main/java/bijnagte/recordbuf/maven/package-info.java` (new; `@NullMarked`)
- `maven-plugin/src/test/java/bijnagte/recordbuf/maven/GenerateMojoTest.java` (new)
- `maven-plugin/src/test/java/bijnagte/recordbuf/maven/ProtocResolverTest.java` (new)

**Approach:** The Mojo mirrors the Gradle plugin's surface (the parity table above is the contract): parameters for the proto directories, include directories, typed flags, raw options, and the outputs; the launcher assembles the same `generate` command line `GenerateAction.arguments` builds and runs it on the forked JVM with the `jvm.args` read from the generator jar (mirroring `GeneratorClasspath.jvmArgs`, minus the content-hash copies — KTD risks). The resolver computes the protoc classifier in Java from `os.name`/`os.arch` (mirroring `Platforms`, including the five supported platforms and the error message with the override hint) and resolves the artifact into the local repository. The Mojo registers its output directories on the `MavenProject` (KTD4) and deletes the output directories before each run (the Gradle plugin's behavior: outputs of deleted protos disappear).

**Execution note:** Mirror the Gradle plugin's flag ordering (typed flags first, raw options after, so a later key wins) and keep the failure messages' shape (name the configuration and the fix), so an adopter moving between the two tools sees the same diagnostics.

**Patterns to follow:** `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/GenerateAction.java` (command assembly, reflective entry-point lookup, exit-code handling), `Platforms.java` (classifier mapping), `GeneratorClasspath.java` (`jvm.args` reading).

**Test scenarios:**
- Happy path: a project with one proto in the configured source directory → the execution generates the record and codec into the output directory, the resources into the resources directory, and the compile sees the generated classes (assert the generated types exist on the compile classpath after `generate-sources`).
- Happy path (test execution): a proto under the configured test directory → the test outputs are registered and the test compile sees the classes.
- Edge case: no proto directory or an empty one → the execution skips without failing (mirrors the Gradle task's skip-when-empty).
- Edge case: a proto deleted between runs → its outputs are gone after the next run (output directories are wiped first).
- Error path: a generator on the classpath without the embedded entry point → the build fails with a message naming the required generator version (mirrors `GenerateAction.entryPoint`).
- Error path: an unsupported platform → the "protoc publishes no binary for this platform" error with the override hint (mirrors `Platforms`).
- Edge case: typed flag and raw option set the same key → the raw option wins (flag ordering), and a typed flag that is unset adds nothing.
- Integration: the generated records' descriptors import the options message without any adopter-side `-I` flag (the generator extracts `recordbuf_options.proto` from its dependency) — assert the build succeeds with no options module on the include path.

**Verification:** the unit tests above pass under `./maven-plugin/mvnw test`, and a real `mvn generate-sources` on a scratch project produces the expected tree.

### U3. Functional test harness

**Goal:** A functional suite that runs the real plugin against a stub generator in a temp project with a temporary local repository — the Maven equivalent of the Gradle plugin's TestKit functional tests.

**Requirements:** R7 (test suite as part of the build).

**Dependencies:** U2.

**Files:**
- `maven-plugin/src/functionalTest/java/bijnagte/recordbuf/maven/GenerateMojoFunctionalTest.java` (new)
- `maven-plugin/src/functionalTest/stub-generator/…` (new; a stub generator with the embedded entry point, mirroring `gradle-plugin/src/functionalTest/stub-generator/`)
- `maven-plugin/src/functionalTest/java/bijnagte/recordbuf/maven/StubGeneratorRule.java` (new; builds the stub into the temp local repository)
- `maven-plugin/pom.xml` (modify: a functional-test execution, mirroring how the Gradle plugin's `check` runs its `functionalTest` suite)

**Approach:** The harness installs the plugin and the stub generator into a temporary local repository (so the real generator is never required), generates a temp project, runs the plugin's execution through a real Maven invocation, and asserts the outputs. The harness also points `recordbuf.cache.dir` at the temp directory (the repo's test convention: tests never touch the user's cache). The stub records the arguments it was invoked with, so the tests can assert the command line the Mojo assembles.

**Test scenarios:**
- Happy path: stub generator on the classpath → the plugin invokes it with the expected arguments (assert the recorded argv: source roots, `-I` roots, `--protoc`, `--out`, `--resources-out`, flags) and the stub's outputs land in the registered roots.
- Error path: the stub exits non-zero → the build fails and the failure message carries the generator's stderr (mirrors the Gradle plugin's exit-code handling).
- Edge case: the stub writes no resources → the resources root stays empty and the build is green.
- Integration: a full `generate-sources` → `compile` → `package` run → the jar contains the generated classes and the non-Java outputs (mirrors the Gradle smoke build's `verifySmoke` assertions).

**Verification:** `./maven-plugin/mvnw verify` runs the functional suite as part of `check`, and the suite is green on the CI matrix (including Windows, the first time this path is exercised).

### U4. Quarkus sample conversion

**Goal:** `samples/petstore-quarkus` becomes a Maven build using the new plugin, keeping every behavior its Gradle build had.

**Requirements:** R8, R9.

**Dependencies:** U2 (the plugin's user-facing surface; U3's harness is not required).

**Files:**
- `samples/petstore-quarkus/pom.xml` (new)
- `samples/petstore-quarkus/mvnw`, `mvn.cmd`, `.mvn/wrapper/maven-wrapper.properties` (new)
- `samples/petstore-quarkus/README.md` (modify: run/test instructions switch to the wrapper)
- `samples/petstore-quarkus/build.gradle.kts`, `settings.gradle.kts`, `gradle/`, `gradlew`, `gradlew.bat` (delete)
- `build.gradle.kts` (modify: the `petstoreQuarkusSample` root task runs the sample's wrapper instead of its Gradle wrapper)
- `.github/workflows/samples-native.yml` (modify: the Quarkus native scenario test runs through the sample's Maven build)

**Approach:** The pom declares the recordbuf plugin (main execution for `src/main/recordbuf-proto`, native-image on, no GraphQL — matching the Gradle build's `recordbuf { }` block) plus the runtime, json, avro, graphql and grpc libraries and the Quarkus dependencies. The shared scenario suite (all four directories under `../scenarios`) is added as test sources (build-helper `add-test-source` in the sample's own pom — the plugin itself does not require it). The shape guard keeps working: the descriptor sets it compares are produced on the Maven side (the unit picks the mechanism — an exec binding or a test-scoped helper that resolves the same protoc the plugin uses — keeping `PetStoreProtoShapeTest`'s assertions unchanged). The native path mirrors the Gradle wiring: a profile (or property) that turns on `quarkus.native.enabled`, builds the native executable, and runs the `External*ScenariosIT` classes against it; `samples-native.yml` invokes it through the wrapper with the same GraalVM setup. The version property defaults to the in-repo version (KTD6) so the sample always runs the current generator. The README also notes that a standalone `./mvnw` build in the sample directory resolves the plugin from the local repository, so the first build goes through the repo root (or runs the module's install first).

**Execution note:** Keep the sample's Gradle-only conveniences' Maven equivalents observable: the README's "Run it" instructions, the test-skip behavior for the External ITs in an ordinary build, and the `quarkusDev`-style workflow (the Maven equivalent is a run goal or profile — the unit records which).

**Patterns to follow:** the Gradle sample's structure (its proto copy, its README sections, its test layout) and `samples/petstore-micronaut` (the closest sibling) for what "a sample" means in this repo.

**Test scenarios:**
- Happy path: `./mvnw verify` in the sample → the shared scenario suite compiles and passes against the app (the same tests the Gradle build ran).
- Happy path: the shape guard passes (the descriptor comparison still runs; assertions unchanged).
- Happy path: the framework tests (gRPC reflection, GraphQL, REST) pass under Maven.
- Integration: the native profile builds the native executable and the External ITs pass against it (the `samples-native.yml` path).
- Edge case: an ordinary `./mvnw verify` does not require GraalVM (the native build stays out of the default lifecycle, as in the Gradle build).

**Verification:** the root task for the sample is green in `./gradlew build`, and the sample's own `./mvnw verify` passes on the contributor's machine (macOS) and in CI.

### U5. Release and publish wiring

**Goal:** The plugin jar publishes to Maven Central with the other modules, under the same tag, with no new secrets or channels.

**Requirements:** R6.

**Dependencies:** U1.

**Files:**
- `.github/workflows/publish.yml` (modify: stage the Maven module's jar, sources and javadoc jars into `build/staging-deploy` before `jreleaserDeploy`, passing the release version the same way the Gradle side gets `releaseVersion`)
- `maven-plugin/pom.xml` (modify: the staging repository in `distributionManagement`, mirroring the Gradle plugin's staging repository wiring)

**Approach:** The module stages through a `distributionManagement` repository pointing at the root staging directory (the same directory the Gradle plugin's `maven-publish` stages into), so the existing `jreleaserDeploy` step uploads it as part of the one deployment. The version comes from the workflow's release tag (the same single-source rule as the Gradle side). No marker artifact and no BOM entry (KTD5).

**Test expectation:** none — the unit is release wiring; its verification is the workflow's dry-run behavior and a local staging run.

**Verification:** `./gradlew -PreleaseVersion=0.0.1-test publishAllPublicationsToStagingRepository` (plus the module's staging step) produces the plugin jar, sources and javadoc jars in `build/staging-deploy`, and the JReleaser dry run accepts them.

### U6. Docs site

**Goal:** The adopter docs describe the first-party plugin, with live versions and the same machinery as the Gradle page.

**Requirements:** R11.

**Dependencies:** U2 (the user-facing surface is stable).

**Files:**
- `site/docs/setup/maven.md` (rewrite: setup, variations, non-Java outputs, the migration note)
- `site/main.py` (modify: `has_maven_plugin` mirroring `_has_gradle_plugin`, checking `recordbuf-maven-plugin` on Central)
- `site/docs/install.md` (modify: the Maven tab's plugin coordinate)
- `site/docs/setup/index.md` (modify if it describes the recipe)
- `samples/petstore-quarkus/README.md` and `samples/scenarios/README.md` (modify where they describe the build — the conversion unit already touches the sample README; this unit covers the shared suite's build-system mentions)

**Approach:** The new `maven.md` mirrors `gradle.md`'s structure (set up, variations, generated files that are not Java) on the first-party plugin, keeps a short "already using protobuf-maven-plugin" migration note, and drops the wrapper-script recipe entirely. The `has_maven_plugin` flag gates a "ships with the next release" note the same way `has_gradle_plugin` does, so the page is honest before the first release. No page hard-codes a version.

**Test expectation:** none — the unit is docs; its verification is the docs build rendering the page.

**Verification:** the docs site builds (the `docs.yml` workflow path) and the new page renders with the version macros; the migration note's coordinates resolve.

### U7. Repo-facing docs

**Goal:** The repo's own instruction and README files describe the new module and the converted sample.

**Requirements:** R12.

**Dependencies:** U4 (the conversion lands).

**Files:**
- `AGENTS.md` (modify: the module list gains `maven-plugin/`; the samples section says the Quarkus sample is a Maven build; the "How to run" section gains the module's commands)
- `README.md` (modify where it lists modules or samples)

**Approach:** Match the existing entries' format and altitude (the module list's one-paragraph-per-module shape). The AGENTS.md update is load-bearing: it is the file future sessions read first, and a stale module list misroutes them.

**Test expectation:** none — the unit is docs.

**Verification:** the updated files match the repo's doc conventions (the `project-docs` skill's rules), and no other file still describes the Quarkus sample as a Gradle build (grep for `petstore-quarkus` + `gradlew`).

---

## Verification Contract

| Gate | Command | What it proves |
|---|---|---|
| Module build + tests | `./maven-plugin/mvnw verify` (also run by the root task) | The plugin compiles, its unit and functional tests pass, the descriptor is generated |
| Whole-repo check | `./gradlew build` | Every module, the new root tasks (module + converted sample) and the Gradle samples are green |
| Sample under Maven | `cd samples/petstore-quarkus && ./mvnw verify` | The converted sample generates, compiles and passes its suite (including the shape guard) |
| Native path | `samples-native.yml` (the Quarkus matrix entry, via the sample's wrapper) | The native executable builds and the External ITs pass against it |
| Docs | the `docs.yml` build path | The new Maven page and updated pages render with live versions |
| Publishing (dry) | local staging run + JReleaser dry run (U5) | The plugin jar stages and the deployer accepts it |

Behavioral rule: the plugin must not require generator changes; if a unit finds that the generator's contract is insufficient, that is a stop condition (surface it, do not change the generator inside this plan).

---

## Definition of Done

- All seven units' verification gates are green, and `./gradlew build` (which now includes the module and the converted sample) passes.
- The plugin publishes through the existing deployment channel with no new secrets, and the docs' coordinates resolve on a dry-run staging build.
- The Quarkus sample keeps every behavior its Gradle build had: scenario suite, shape guard, framework tests, native scenario test, and the README's instructions.
- The docs site builds; no page hard-codes a version; the migration note's coordinates resolve.
- `AGENTS.md` and the READMEs describe the new module and the converted sample.
- No generator changes, no golden changes, no lowered coverage gates, and no dead-end or experimental code left in the diff.