# AGENTS.md — recordbuf

Project context for `recordbuf`. Project rules here **override** the user-level
defaults in `~/.pi/agent/AGENTS.md` and the Java skills for this project.

## What this project is

`recordbuf` builds **`protoc-gen-recordbuf`**, a `protoc` code generator plugin
that turns `.proto` files into Java records + protobuf codecs.
- Group / version: `io.github.bijnagte.recordbuf` / `releaseVersion` (a Gradle property; default
  `0.0.1-SNAPSHOT`, set from the release tag). Co-versioned from a single `subprojects {}` block in the root `build.gradle.kts`.
- **Multi-module (flat role-named dirs under the repo root; see
  `settings.gradle.kts` — KTD1):**
  - `:recordbuf-generator` → `generator/` — the plugin itself, published to Maven Central as the thin jar (its libraries are POM dependencies, no bundled protoc, the Shadow variant kept out of the component) for build plugins to resolve; the fat jar and the jlink zips (CLI, protoc plugin) stay GitHub-release-only. It also has an embedded entry point (logger-free, no `System.exit`) the Gradle plugin's worker calls, and the CLI's `generate` takes `--resources-out` and `--protobuf-java-out`. Its graphql-java dependency is `implementation`: the GraphQL bridge builds each `.graphqls` as graphql-java's SDL AST, and the generated `.rec` code never references it.
  - `:recordbuf-runtime` → `runtime/` — the codec helpers generated code calls
    into (`bijnagte.recordbuf.runtime`).
  - `:recordbuf-options` → `options/` — the `recordbuf_options.proto`. Its view options are `(recordbuf.view)` (message, 50025: declares a view, optional interface `name`), `(recordbuf.flatten)` (field, 50026, a `FlattenOptions` message: flattens a singular view-typed field; `{}` makes it required, i.e. implied `not_null` via `ProtoOptions.fieldConstraints`, and `{nullable: true}` keeps it optional) and `(recordbuf.view_naming)` (file, 50027: interface `prefix`/`suffix`), with the `view_prefix`/`view_suffix` plugin parameters below the file rule. `(recordbuf.entity)` keys and `(recordbuf.ref)` fields may be id views (no new members). `(recordbuf.usage)` (message, 50019) says whether clients send a message, receive it, or both, for GraphQL types and JSON Schema definitions alike. `(recordbuf.json_oneof_style)` (oneof, 50028) puts the fields of message members beside the discriminator in Jackson JSON and JSON Schema: `InlineOneofs` in `plugin.model` works out the names and clashes, `InlineJson` and `JacksonLeafSurface` in `plugin.core` emit the surface, and `InlineOneof` in `:recordbuf-json` reads it. `(recordbuf.sealed)` (message, 50029, a `SealedOptions`) makes a message a sealed interface with a record per member of a oneof: `SealedMessages` in `plugin.model` resolves the names and conflicts into `Message.sealing`, `SealedSourceMapping` in `plugin.core` splits the record of the message into the interface and its variants (`SealedSerde` for `micronaut_serde`); see `docs/solutions/design-patterns/sealed-messages.md`. `(recordbuf.json_alias)` (field, repeated, 50030) adds names to read a property or a oneof discriminator by, and `(recordbuf.json_omit_default)` (field, 50031) leaves defaults out of Jackson JSON (`JsonOmitDefault` in `:recordbuf-json`); `JsonFieldOptions` in `plugin.core` validates both. Next free extension tag: 50032.
  - `:recordbuf-codegen` → `codegen/` — the Java source AST + renderer; generation-time only, published to Maven Central because the generator's POM depends on it.
  - `:recordbuf-avro` → `avro/` — Avro runtime support (WKT ↔ Avro conversions).
  - `:recordbuf-json` → `json/` — Jackson support generated records use (temporal /
    bytes / `FieldMask` / `Empty` (de)serializers, `RecordbufJsonModule`, `JsonOneof`,
    `DynamicWkt`, `JsonFieldMaskFilter`). Same Error Prone + NullAway wiring as the runtime.
  - `:recordbuf-graphql` → `graphql/` — the GraphQL runtime the generated `<FileStem>GraphQlWiring` classes call: shared scalars, the federation `@link` schema, the DataLoader edge and entity helpers, and `RecordbufGraphQl`. Same Error Prone + NullAway wiring as the runtime; graphql-java is its `api` dependency and it needs `:recordbuf-json`.
  - `:recordbuf-grpc` → `grpc/` — the gRPC runtime the generated `<Service>Grpc` stubs call: `RecordbufGrpc` (marshallers for records and the mapped well-known types, method and service descriptors) and `FileDescriptors` (the embedded descriptors server reflection reads, built once per file name). Same Error Prone + NullAway wiring as the runtime; grpc-api and grpc-stub are its `api` dependencies. gRPC stubs are the one exception to "no client/server generation" (`STRATEGY.md`): the generator's `GrpcBridge` emits them by default for any file with a `service` (`grpc=off` / `recordbuf.grpc = false` to opt out), decoding in the marshaller so interceptors see typed records. The fixtures also run protoc-gen-grpc-java on the main protos as the interop reference.
  - `:recordbuf-benchmarks` → `benchmarks/` — JMH benchmarks (recordbuf vs protobuf-java; local
    tool, never published, results in `benchmarks/results/`). It generates Avro **wrappers** (the built-in default) and holds the Avro wrapper benchmarks (`AvroSmallMessageBenchmark`, `AvroConformanceBenchmark`; `-PjmhIncludes=<regex>` limits a `jmh` run); the wrapper classes are inside its Error Prone scope, only the protobuf-java reference is excluded. `benchmarks/results/avro-wrappers.md` records the wrapper, converter and native results and the bar (`converter + 0.8 × (native − converter)`) per message and direction.
    The order, event and config workloads (`Workloads.java`, small and large) are compared on both surfaces. `benchmarks/run_benchmarks.py` runs everything and writes `benchmarks/results/2026-workloads.md` and the tables of `site/docs/reference/performance.md`; test it with `cd benchmarks && python3 -m unittest test_run_benchmarks`.
  - `:recordbuf-benchmarks-avro-native` → `benchmarks-avro-native/` — the converter and native Avro baselines for those benchmarks. Never published (not in `publishedModules` or the BOM, no JaCoCo gate; `jmh` is not part of `check`, as in `benchmarks`). It generates the same benchmark protos (read from `benchmarks/src/main/proto`, nothing copied) with the same settings except `avroMode = "native"`, and holds the same two benchmark classes with `converterEncode`/`converterDecode` and `nativeEncode`/`nativeDecode`; it compiles `AvroDatumCodec` from `benchmarks/src/jmh/java`. It is a separate module because the shared `bijnagte.recordbuf.avro.wkt` carrier classes would collide if both modes lived in one. Error Prone and NullAway cover the `.rec` records; SpecificCompiler output and the protobuf-java reference are excluded.
  - `:recordbuf-fixtures-direct` → `fixtures-direct/` and `:recordbuf-fixtures-native` → `fixtures-native/` — the compatibility suite split in two, both reading the shared `fixtures/` tree (protos, hand-written main Java, the golden framework and case sources, and the goldens at `fixtures/src/test/resources/golden`; nothing copied). Both use the recordbuf Gradle plugin (`gradle-plugin/`, below) with the in-repo `:recordbuf-generator` (`recordbufGenerator project(...)`) and set `graphql = true`, `jsonSchema = true` and `nativeImage = true` for every source set, so every fixture file gets its `.graphqls`, wiring and `.schema.json` (`jackson_off.proto` opts out of GraphQL with `recordbuf.graphql = false`; JSON Schema opt-out: `recordbuf.json_schema = false`). `fixtures/src/main/proto/schema_inputs.proto` makes every main fixture message an input, so a new message needs a line there. **Direct** (`protoMode = "both"` on `main`, `direct` on `test`) generates records, codec, protobuf-java reference and `Interop` for the main protos, and Avro **wrappers** (the built-in `avro_mode=direct` default), verifying proto through the recordbuf codecs against the frozen goldens. **Native** (`protoMode = "native"` + `avroMode = "native"` on `main`, `direct` on `test`) generates records, protobuf-java reference and `Interop` with no codec, plus Avro's SpecificCompiler classes and the generated converters, and owns the protobuf-java oracle, interop, conformance and parity tests and `seedGoldens`; the protobuf-java reference comes from the recordbuf plugin's `protoMode` run, and plain `Exec` tasks run protoc for the parity reference (generated with `avro_mode=native`, that `CliParityTest` and `GradlePluginParityTest` compare against) and the protoc-gen-grpc-java reference stubs — no protobuf Gradle plugin. **Both** (`:recordbuf-fixtures-both` → `fixtures-both/`) runs the shared golden matrix under `protoMode = "both"`. Codec-only tests run in direct/both; native excludes them and adapts the golden framework to `Interop`. The Avro golden formats and the Avro tests go through `<Record>Avro.of`/`record()` in direct and through the converters in native; the golden adapters run each Avro golden through the wrapper's custom coders, the indexed `SpecificData.get()` path and a reversed-writer decode. The wrapper and carrier classes are inside Error Prone, NullAway, checkstyle and JaCoCo scope in direct; SpecificCompiler output and the protobuf-java reference keep their exclusions in native. The tests validate the Jackson output and the schemas themselves with networknt (test scope only). Each module has its own JaCoCo gates measured from its own test run (see *Coverage* below).
  - `:recordbuf-fixtures-editions-oldest` → `fixtures-editions-oldest/` — the codec of the editions fixtures on the oldest supported protobuf-java. Those protos are in `fixtures/src/main/proto-editions` and their tests in `fixtures/src/test/java-editions`; the three fixture modules leave them out when `-Pcompat` selects a protoc that cannot read them. Never published. `EditionsEquivalenceTest` (generator) converts every proto3 fixture to edition 2023 and checks that the generated code is the same.
  - `gradle-plugin/` — the recordbuf Gradle plugin (`io.github.bijnagte.recordbuf`, package `bijnagte.recordbuf.gradle`), an **included build** (`pluginManagement { includeBuild("gradle-plugin") }` in the root `settings.gradle.kts`), not a subproject, so fixtures and benchmarks apply it by id with no release. It replaces the protobuf Gradle plugin for recordbuf output: a `recordbuf` extension with a `sourceSets` container (typed properties, `option("k=v")`, `protoMode`/`avroMode`, `protocVersion`), a `generate<SourceSet>Recordbuf` task that runs the generator CLI's `generate` in a process-isolated Java 25 worker (with `META-INF/recordbuf/jvm.args` from the generator jar), and the `recordbufGenerator`, `recordbufProtoc` and `<sourceSet>RecordbufImport` configurations. Outputs: `build/generated/sources/recordbuf/<sourceSet>/java` (and `/protobuf-java` when `protoMode` is `native` or `both`) as Java sources, `build/generated/resources/recordbuf/<sourceSet>` as resources. **Documented Java 17 exception:** the plugin runs in Gradle's JVM, so it compiles with `--release 17`; the root `subprojects {}` gates do not reach an included build, so its `build.gradle.kts` wires Spotless, Checkstyle (the shared config), Error Prone + NullAway and `-Werror` itself. Minimum Gradle 9.0. Published to Maven Central (plugin jar and marker `io.github.bijnagte.recordbuf.gradle.plugin`) in the same deployment; not on the Plugin Portal yet, so adopters add `mavenCentral()` to `pluginManagement`. `gradle-plugin/smoke/` is an adopter-style build that applies it and checks the jar, run on Linux, macOS and Windows in CI.
  - `maven-plugin/` — the recordbuf Maven plugin (`io.github.bijnagte.recordbuf:recordbuf-maven-plugin`, package `bijnagte.recordbuf.maven`), a **standalone Maven build** with its own Maven Wrapper (`mvnw`, `mvnw.cmd`; the official wrapper names it `mvnw.cmd`), not a Gradle subproject: `maven-plugin-plugin` generates the descriptor at `package` (and fails with no Mojo). It is the Maven counterpart of `gradle-plugin/` and an adapter over the same generator contract: the `generate` (phase `generate-sources`) and `generate-test` (`generate-test-sources`) goals assemble the CLI's `generate` command line (`GeneratorLauncher.arguments`, flags in `GeneratorSettings`, root checks in `ProtoRoots`) and run it on a **forked JVM** (`ForkMain` calls `bijnagte.recordbuf.plugin.cli.Embedded.run` by name, so the plugin never compiles against the generator) with the `META-INF/recordbuf/jvm.args` flags from the generator jar, on the JVM that runs Maven or `javaExecutable`; `JavaVersions` checks first that it is Java 25 **or newer** (`JavaVersions.MINIMUM`, any later JDK passes) and fails with the override hint otherwise, instead of the fork's class-version error. Resolution happens at runtime: the generator is the plugin's own `recordbuf-generator` dependency at the plugin's version (an adopter overrides it by declaring that dependency on the plugin), and `com.google.protobuf:protoc` is resolved through the Maven resolver with the classifier `Platforms` computes (no `os-maven-plugin`, no profiles; `<protoc>` overrides). The Mojo registers its output on the `MavenProject` itself (compile or test source roots, resources), so an adopter needs no build-helper, deletes the output directories before every run that generates, skips a run whose inputs did not change (`Fingerprint`: a hash of the command, the proto contents, and the size and time of the plugin jar, the generator classpath and protoc, kept with the list of written files and their sizes in `target/recordbuf/state/`; `-Drecordbuf.force=true` bypasses it, and `ProtocResolver.copyExecutable` keeps the protoc timestamp so the copy does not look changed), fails when a second execution claims an output directory the first already writes (the plugin context), logs the generator's standard output at info and its standard error at warn, and sets the project property `recordbuf.protoc.executable` to the protoc it ran. Typed parameters mirror the Gradle plugin's typed properties (same names, `recordbuf.<name>` user properties) plus `options`, `includeDirectories`, `protoSourceDirectories`, `protoMode`/`avroMode`, `protocVersion`, `javaExecutable`. **Documented Java 17 exception**, like the Gradle plugin: it runs in Maven's JVM, so it compiles with `--release 17`; its `pom.xml` wires the same gates (Spotless + GJF, the shared Checkstyle config through `propertyExpansion`, Error Prone + NullAway with the promoted advisory list in one `-Xplugin:ErrorProne` argument, `-Werror`, javadoc doclint), and `.mvn/jvm.config` carries the `--add-exports` flags Error Prone needs. Minimum Maven 3.9. The version is the `revision` property (default `0.0.1-SNAPSHOT`), overridden with `-Drevision=` and kept out of the deployed POM by `flatten-maven-plugin`. Tests: unit tests under surefire, and `src/functionalTest` under failsafe (`*FunctionalTest`), which installs the built plugin jar and a stub generator (`src/functionalTest/stub-generator`) into a scratch local repository and runs the module's own `mvnw` on scratch projects. The plugin depends on the generator (and so on every published module at that version) in the local Maven repository: the root `mavenPluginBuild` task installs them with `publishToMavenLocal` first, then runs `./mvnw install -Drevision=<releaseVersion>`, and `check` depends on it. Published to Maven Central (jar, sources, javadoc, POM; no marker artifact, not in the BOM) in the same deployment: its `distributionManagement` points at the root's `build/staging-deploy`, and the root `mavenPluginStage` task (run by the root `publishAllPublicationsToStagingRepository`) runs `mvnw deploy`. Run on Linux and Windows in CI (`build.yml`, job `maven-plugin`), and on macOS with the Gradle plugin (`plugins-macos.yml`: every push to main, and pull requests that change a plugin).
  - `samples/` — the pet store samples (Spring in `petstore/`; Netflix DGS, GraphQL only, in `petstore-dgs/`; Micronaut 5, full parity, in `petstore-micronaut/`; Quarkus 4, full parity with SmallRye code-first GraphQL (the oneof-input mutation scenarios are disabled and logged in `docs/known-findings.md`), in `petstore-quarkus/`), one shared `samples/proto/petstore/v1/petstore.proto` (the Quarkus sample generates from its own copy in `src/main/recordbuf-proto`, with SmallRye annotation options; `PetStoreProtoShapeTest` keeps the two shapes identical), and the shared black-box scenario suite in `samples/scenarios/` (shared test source each sample compiles; see its README). The Spring, DGS and Micronaut samples are standalone Kotlin DSL builds that apply the recordbuf Gradle plugin (`pluginManagement { includeBuild("../../gradle-plugin") }` and `includeBuild("../..")`, which substitutes the in-repo generator, runtime and libraries), with no protobuf plugin and no `processResources` copy blocks. **The Quarkus sample is a Maven build** (`pom.xml`, its own `mvnw`; the one sample that applies the Maven plugin, no Gradle files): it resolves the plugin and the recordbuf libraries from the local Maven repository at `recordbuf.version` (default the in-repo version, `-Drecordbuf.version=` for a release), which the root `petstoreQuarkusSample` task installs first (it depends on `mavenPluginBuild`). It adds the shared scenario directories as test sources with build-helper, writes the shape-guard descriptor sets with two `exec-maven-plugin` executions that run `${recordbuf.protoc.executable}`, and its `native` profile (`./mvnw verify -Pnative`, GraalVM for JDK 25 in `GRAALVM_HOME`) runs only the `External*ScenariosIT` classes under failsafe, with `NativeAppSessionListener` (a JUnit Platform launcher session listener, active only when `petstore.native.executable` is set) launching the executable on a free port. Root `check` builds every sample in sequence through one `<name>Sample` Exec task each (`./mvnw verify` for Quarkus).
  There is **no top-level `src/`**; each module has its own `src/`.
- Main class: `bijnagte.recordbuf.plugin.Main` (in `:recordbuf-generator`);
  application name `protoc-gen-recordbuf`. **The one executable is both the protoc plugin and a CLI**
  (`generate`, `verify`, picocli; code in `plugin.cli`). `Main` is a logger-free dispatcher: no arguments
  with piped stdin is the plugin protocol (`PluginMain`, unchanged byte for byte), any argument is the CLI,
  no arguments on a terminal prints help. `Main` must stay logger-free so `--verbose` can set slf4j-simple
  before its first logger exists. The CLI gets descriptors by running a protoc **bundled in the fat jar only**
  (five binaries via the `stageProtoc` task, extracted on first use to a per-user cache; `--protoc` and the
  PATH are fallbacks), builds the `CodeGeneratorRequest` in-process and calls `CodeGenerator`. CLI user output
  goes through picocli's writers, never `System.out`/`System.err`. `verify` is `CodeGenerator(Formatter.IDENTITY)`
  and writes nothing. `CliParityTest` (fixtures) runs the real fat jar and diffs it against protoc plus the
  plugin launcher: keep it green and byte-exact, and never hand-edit a golden to make it pass. Tests set
  `-Drecordbuf.cache.dir` so they never touch the user's cache.
- The plugin's own source lives under
  `generator/src/main/java/bijnagte/recordbuf/plugin` (subpackages
  `plugin.model` (proto model: a `Field` holds a sealed `FieldShape`: scalar, enum, generated message,
  well-known type or map; `Views` is the request-wide view index, built once in `GenerationRun` beside
  `IdentityCases` and `InputTypes` (which messages are inputs, one index per schema format): it infers views, names their interfaces, rejects cycles, diamonds,
  nested required views and name collisions in one error, and records the facts on the model as
  `Message.viewInterface` and `Field.flattened` (a `FlattenedView`), so writers never re-derive them;
  `Relations` validates id-view entity keys and refs; `RecordMember.of` lists what a record exposes, views included), `plugin.types` (type mapping, the `WellKnownType` registry and
  `ProtoScalar`), `plugin.bridge` (the format-bridge seam), `plugin.core` (protobuf record, codec and
  enum sources; the codec picks one `FieldCodec` strategy per shape through `FieldCodecs`, with the
  shared predicates in `CodecTraits`, the map-entry codec in `MapEntryCodecSourceMapping` and the
  well-known-type codec in `WktCodec`; `ViewSourceMapping` emits the view interfaces and a record's view
  surface (implements, flat accessors, `to<View>()`, `toKey()`, the builder's lazy sub-builders and flat
  setters), and `CompositeJsonSourceMapping` the composite's flat Jackson creator and getters, both reusing
  `JacksonLeafSurface` (a leaf's Jackson annotations and the flat oneof surface); the codec, `Interop` and
  Avro see a view field as an ordinary nested message; in `plugin.graphql`, `GraphQlViews` holds the view
  interfaces, flattened slots and id-view keys), and one package per format: `plugin.avro`,
  `plugin.graphql`, `plugin.jsonschema`, `plugin.grpc`. `plugin.nativeimage` is not a format: it emits GraalVM
  native-image metadata (`native_image=on`, no file option) as resource files under `META-INF/native-image/recordbuf-generated/`,
  with what a bridge needs from it passed through `FormatBridge.nativeImageHints` (so it never depends on a format package). A format package may depend on `core`, `bridge`,
  `model` and `types`, never on another format package). A `com.google.protobuf.compiler`
  shim in `generator/src/main/java/com/google/protobuf/compiler` holds the protoc
  plugin-protocol classes — treat it as generated/protocol glue; don't
  hand-rename. Generated codec records/encoders are written wherever you point
  `--recordbuf_out`; they are not part of the repo's own `src/`.

## Documented solutions

`docs/solutions/` — durable, searchable notes from the compound-engineering
workflow (`ce-compound`), organized by category with YAML frontmatter
(`module`, `tags`, `problem_type`). Relevant when implementing or debugging in a
documented area. `docs/README.md` describes the layout.

`CONCEPTS.md` (repo root) holds the project's shared domain vocabulary — entities,
named processes, and status concepts (e.g. `Codec`, the unknown-field carrier) —
consult it when orienting to the codebase or discussing domain concepts.

## Build & toolchain overrides (read these)

- **Build tool:** Gradle, **Kotlin DSL** (`build.gradle.kts`). Always use the
  wrapper `./gradlew` — never a global `gradle`.
- **Java level: this project targets Java 25** via the Gradle toolchain
  (`toolchain { languageVersion = JavaLanguageVersion.of(25) }` in both
  `:recordbuf-generator` and `:recordbuf-runtime`), **NOT**
  `sourceCompatibility`/`targetCompatibility` or `java.release`. The user's active JDK is
  Temurin 25 (LTS); we don't artificially down-level. The exceptions are `gradle-plugin/` and `maven-plugin/`, which
  run in the adopter's Gradle or Maven JVM and so compile with `--release 17` (see their module entries above). Use **Java 25 language
  features** when building on the project's toolchain — but generated code
  that goes into *user's* classpaths should stay close to a wider baseline
  (e.g. 17+) unless asked — discuss before changing the target. Don't bump the
  target further without being asked.
- **Nullability (JSpecify): WIRED for the plugin's own model layer.** Each
  of the `bijnagte.recordbuf.plugin.*` subpackages has a `package-info.java`
  carrying `@NullMarked`, and `Optional<String>` comment / name fields have
  been rewritten to `@Nullable String` (see
  `model.Field#comment`, `model.Message#comment`, `model.Enum.EnumConstant#name`,
  `model.ProtoFile#message`/`enum`/`package`). **NullAway is WIRED and
  enforced at error severity** in both `:recordbuf-generator` and
  `:recordbuf-runtime` via `net.ltgt.errorprone` (catalog alias
  `libs.plugins.gradle.errorprone`, v5.1.1) + `errorprone(libs.nullaway)`
  (catalog coordinate is **`com.uber.nullaway:nullaway:0.14.3`**, NOT
  `com.uber:nullaway` — the latter never resolves). Each affected module
  passes its `JSpecifyMode`/`OnlyNullMarked` scope via the *blessed*
  `options.errorprone { … }` DSL (**not** `compilerArgs.add("-XepOpt:…")`,
  which is rejected as `invalid flag` on this toolchain combo); only
  `OnlyNullMarked=true` is set (0.14.x auto-detects JSpecify on 22+, so
  `JSpecifyMode` is NOT set and the `OnlyNullMarked` flag keeps the un-
  `@NullMarked` protobuf-java code, such as `PluginProtos`, out of scope).
  In `:recordbuf-generator` the record-builder-generated `*Builder`/`*With`
  sources (which don't propagate `@Nullable`) are kept out via `excludedPaths`.
  Both modules are also `@NullMarked`-annotated on their `package-info.java`
  (runtime's was added this session). A real null violation fails the build —
  verified by a mutation test in both modules.
- **Record builders: WIRED for the plugin's own model records.**
  `Field`, `Message`, `Enum`, `Enum.EnumConstant`, and `ProtoFile` all carry
  `@RecordBuilder` (`io.soabase.recordbuilder.core.RecordBuilder`); the
  generated `*With` interfaces and static `*Builder` factories live on the
  build classpath and are used throughout the codebase. Generated *user*
  code produced by the plugin itself does NOT get `@RecordBuilder` — the
  plugin output stays dependency-free (per the original `record`-output
  requirement).
- **Error Prone / NullAway: WIRED — incl. the generated output.** `:recordbuf-generator`,
  `:recordbuf-runtime`, `:recordbuf-graphql`, **and `:recordbuf-fixtures-direct` / `:recordbuf-fixtures-native`** all apply `net.ltgt.errorprone`, add
  `errorprone(libs.nullaway)` + `errorprone(libs.error.prone.core)`, and run NullAway at error
  severity via
  `options.errorprone { error("NullAway"); option(
  "NullAway:OnlyNullMarked","true") }` (the full default Error Prone check set also runs, with no `disableAllChecks`; `-Werror` fails the build on any of its findings; the generator also excludes its
  record-builder-generated sources via `excludedPaths`). On the fixture modules this scopes, via
  `OnlyNullMarked=true`, to the recordbuf-generated `.rec` records: the generator now emits a
  per-package `@NullMarked` `package-info.java` for every non-empty generated package
  (de-duplicated across a request; the options proto `recordbuf_options.proto` is skipped by name, `CodeGenerator.OPTIONS_FILE`, since its option messages configure the plugin and are not models), so the
  generated records fall in NullAway's scope while the un-marked protobuf-java reference output
  (the un-suffixed natural package) and the WKT `recordbuf.RecordbufOptions` stay out of scope for
  free. Because the encode/decode arms re-invoke a guarded getter into the un-marked
  `com.google.protobuf.CodedOutputStream` boundary (which `OnlyNullMarked` leaves un-scoped), that
  re-invocation is NOT a finding; the one real generated-code finding was the builder
  copy-constructor assigning a null-guarded `byte[]` read to a `@NonNull` record field, now
  defaulted to `new byte[0]` for `@NonNull` fields. The catalog declares
  `error-prone=2.51.0` (group `com.google.errorprone`, NOT `com.github.errorprone`
  — the latter group has no resolvable version), **`nullaway=0.14.3` (group
  `com.uber.nullaway` — NOT `com.uber`, which never resolves — a coordinate
  bug fixed this session)** and `gradle-errorprone=5.1.1`
  (`net.ltgt.errorprone`). JDK 16+ auto-forking + `--add-opens`/
  `--add-exports` are handled by the plugin; error-prone 2.51.0's min-JDK is 21
  (per the plugin docs table), so it runs cleanly on this project's JDK 25.
  Beyond the default set, a curated list of advisory checks is explicitly promoted to `error` in
  every Error Prone module's `options.errorprone { … }` block (in addition to NullAway and
  UnnecessarilyFullyQualified): ConstantField, FieldCanBeFinal, FieldCanBeLocal, FieldCanBeStatic,
  MethodCanBeStatic, MissingBraces, MixedArrayDimensions, MultiVariableDeclaration,
  MultipleTopLevelClasses, PublicApiNamedStreamShouldReturnStream, SwitchDefault, SymbolToString,
  ThrowsUncheckedException, TypeParameterNaming, TypeToString, UnnecessaryBoxedAssignment,
  UnnecessaryBoxedVariable, UseEnumSwitch, and VarWithPrimitive. All are enforced at error
  severity under `-Werror`. VarWithPrimitive is satisfied by the generated `.rec` output because
  the generator emits explicit types for the scalar/regular decode and `from()` locals; the only
  remaining `var` locals in the generated code are reference types (the oneof decode slots and the
  decode-violations carrier), which VarWithPrimitive permits.
- **Formatting: WIRED (Spotless + Google Java Format).** The root `build.gradle.kts`
  applies `com.diffplug.spotless` to **every** subproject that carries a `java` source
  set (`subprojects { withPlugin("java") { apply(...) } }`), formatting first-party
  `src/**/*.java` with `googleJavaFormat` — pinned in the catalog
  (`spotless = "8.11.0"`, `google-java-format = "2.0.0"`). So `spotlessCheck` **is** part
  of `./gradlew build`; run `./gradlew spotlessApply` before committing and match the
  Google Java Format style. Excluded from formatting: the `com.google.protobuf.compiler`
  protocol shim and the protobuf-java reference output under `build/`. `options/` applies the java plugin but
  has no Java sources, so nothing in it is formatted. Generated `.rec` output is NOT in the Spotless target (only
  `src/**`); the generator formats its own output with google-java-format, and checkstyle and Error Prone still read
  the `.rec` output.
  `googleJavaFormat` is configured with `.cleanup(false)`: Spotless 8.11 resolves GJF 2.0.0's
  cleanup machinery (`CleanupPass`) through the provisioned-jar classloader, and a daemon whose
  classloader state for that jar is stale surfaces that as `NoClassDefFoundError` on every file
  (2026-11-22; the gate went red for a whole branch for it). Cleanup off keeps the gate on the
  core formatter; unused imports stay enforced by the checkstyle `UnusedImports` rule.
- **Checkstyle: WIRED (non-formatting quality gate, complementary to Spotless).** The root
  `build.gradle.kts` applies Gradle's built-in `checkstyle` plugin to **every** Java
  subproject via the same `subprojects { withPlugin("java") { … } }` block that owns
  Spotless; `:recordbuf-options` has no Java sources, so checkstyle has nothing to read there. A single shared config lives once at
  `config/checkstyle/checkstyle.xml` (the plugin's default location, resolved root-relative, so
  it is inherited everywhere — there is no per-module config). The plugin *defaults* its tool to a
  stale `10.24.0`, so the wiring MUST pin `checkstyle { toolVersion = libs.versions.checkstyle.get() }`
  to the catalog (`checkstyle = "14.4.0"`; checkstyle 14.x needs JDK 21+, satisfied by the
  project's Java 25 toolchain — no separate `javaLauncher`). It runs as part of
  `./gradlew check`/`build` via `checkstyleMain`/`checkstyleTest`.
  - **Scope is first-party `src/` plus the recordbuf-generated `.rec` output.** The wiring sets
    each task's `source` to its own source set (`src/main`/`src/test`) **plus** the `.rec` output
    that set produces — `project.fileTree(dir="…", include=["src/${seg}/**/*.java",
    "build/generated/sources/recordbuf/${seg}/java/**/rec/**/*.java"], exclude=["**/com/google/
    protobuf/compiler/**"])` with `seg` = `main`/`test` per task — so `checkstyleMain`/`checkstyleTest`
    each read only their own generated output (no cross-task dependency on the other set's
    generate task). A source-root-relative `exclude("**/build/generated/**")` cannot see that
    prefix (Gradle adds the generated dir as its own source root), so the `.rec` dir is listed
    explicitly. The protobuf-java/Avro reference output (the natural, un-suffixed package) and the
    `com.google.protobuf.compiler` shim stay out: they are not the project's own generated code.
    The generator now emits a minimal Javadoc on **every** generated type (record, enum, map-entry,
    codec, converter — see `core/GeneratedDocs`), so the `.rec` output is `MissingJavadocType`-clean
    and needs no suppression; the former `@SuppressWarnings("checkstyle:MissingJavadoc")` it emitted
    on converters was a legacy no-op (the live check is `MissingJavadocType`) and has been removed.
  - **Curated non-formatting set (chosen to pass the current codebase with zero churn):**
    `HideUtilityClassConstructor`, `MissingJavadocType(scope=public)`, `UnusedImports`,
    `RedundantImport`, `AvoidStarImport`, `ConstantName`, `MemberName`, `ParameterName`,
    `TypeName`. **Deliberately *not* enforced** for now (existing test-suite style):
    `MethodName` (snake_case test-method names), `LocalVariableName` (`_e` sentinel).
    `AvoidStarImport` was once deferred alongside those (the JUnit `Assertions.*` star imports);
    re-enabled once the two remaining star imports were expanded to explicit imports.
    `IllegalInstantiation` bans `new <codegen node record>(` in the generator, so it builds nodes through
    `J`; `config/checkstyle/suppressions.xml` scopes it to the generator (other modules are suppressed).
  - **Config gotchas:** the XML config must carry its `<!DOCTYPE …>` (checkstyle's `XmlLoader`
    validates the root module against it; a bare root throws "Unable to create Root Module" — the
    PUBLIC DTD id resolves to a copy bundled in the checkstyle jar, so no network fetch even with
    `enableExternalDtdLoad=false`), and a `<!-- comment -->` body **cannot contain `--`** (a SAX
    parse error); use "—" or a colon instead.
- **Compiler warnings as errors (`-Werror`): WIRED project-wide.** The root `build.gradle.kts`
  adds `options.compilerArgs.add("-Werror")` in the `subprojects { withPlugin("java") { … } }`
  block — the equivalent of `options.allWarningsAsErrors = true`, which does **not** resolve in
  this root `subprojects` DSL, so the raw javac flag is used instead. Every javac warning becomes
  a build failure: most importantly `-Xlint:deprecation` (a use of a `@Deprecated` API), plus the
  default-on `-Xlint:unchecked`, and — in the modules that run Error Prone (`:recordbuf-generator`,
  `:recordbuf-runtime`, `:recordbuf-codegen`, `:recordbuf-json`, `:recordbuf-avro`, `:recordbuf-graphql`,
  `:recordbuf-grpc`, `:recordbuf-fixtures-direct`, `:recordbuf-fixtures-native`, `:recordbuf-benchmarks`) —
  every default EP finding on that module, with **two scoped exceptions**, each documented at its
  site: (1) the fixture modules `disable("UndefinedEquals")` — the check fires on the generated
  converters' `Map<String, _>` → `Map<CharSequence, _>` avro boundary (avro strings are
  `CharSequence`), but the keys ARE Strings, so it is a false positive on `.rec` output; (2) the
  pre-existing NullAway `excludedPaths` per module. Wired for **every** Java subproject;
  `:recordbuf-options` has no Java sources, so there is nothing for it to check.
  **Why not Error Prone/Checkstyle:** there is *no* EP or Checkstyle check
  for deprecated API usage — deprecation is a javac lint, so `-Werror` is the gate; EP's blanket
  severity flags (`-XepAllWarningsAsErrors`, etc.) only rescale EP's *own* checks, and a Checkstyle
  regex would be brittle. The escape hatch is a scoped `@SuppressWarnings("deprecation")`; no
  first-party code needs it today — the deprecated `TypeCollector` string-bridge was retired in the
  codegen refactor series, so no `@Deprecated` API remains. Note protobuf-gradle-plugin 0.10.0 used
  to emit a Gradle *configuration-time*
  `Configuration.setVisible(boolean)` deprecation (see the note in `fixtures/build.gradle`);
  that call was removed upstream in 0.10.1 (PR #816) and the fixtures pin it, so the warning
  is gone — and in any case a configuration-time warning would not be affected by this javac
  gate.
  - **Javadoc-before-annotations (Oracle standard, this session):** `SourceRenderer` now emits the
    Javadoc block *before* the annotation list at every site (record, component, class, enum,
    enum-constant, interface, field, method), per the Oracle JavaDoc spec ("a documentation comment
    should appear before any annotation, modifier, keyword, or other Java declaration"). This is
    what made the fixtures' generated `.rec` enums `NotJavadoc`-clean, which `-Werror` (EP's
    `NotJavadoc` in the fixtures' full default check set) now enforces.

- **WKT `Duration` ↔ avro `wkt.Duration` pair (generator `AvroConverterSourceMapping`):** the avro WKT
  schema is `{seconds: long, nanos: int}` with `nanos` **non-negative** (the canonical
  seconds+fraction decomposition), so the generated conversion must use the **floor** pair
  `java.time.Duration.toSeconds()` + the fraction `toNanosPart()` (NOT `toNanos() - toSeconds()*1e9`,
  which overflows beyond ~292 years) —
  NOT `getSeconds()`/`getNano()` (which is `truncate` toward zero: for a negative duration the pair
  `{getSeconds(), getNano()}` is the *wrong* avro value, e.g. -1.5s would encode as {-1, +500M} =
  -0.5s). The reverse direction uses `ofSeconds(avro.getSeconds(), avro.getNanos() % 1_000_000_000L)`.
  A wrong getter here compiles cleanly (both getters exist on their sides) and EP only caught it at
  the *pairing* site in the fixtures' generated output — a value-corruption bug the tests never hit
  because they only used whole-hour durations. Round-trip regression tests:
  `fixtures/src/test/java/bijnagte/recordbuf/fixture/avro/AvroInteropTest`
  (`wellKnownDurationRoundTripsThroughAvro`, `wellKnownSubSecondDurationRoundTripsThroughAvro`).

- **Logging: WIRED (`:recordbuf-generator` main scope; `:recordbuf-fixtures-native` test scope only) —
  SLF4J via `slf4j-simple.** The generator carries `org.slf4j:slf4j-api` (`implementation`) +
  `org.slf4j:slf4j-simple` (`runtimeOnly`; `slf4j = "2.0.20"` in the catalog — latest GA, 2.1.x
  still alpha). The plugin's internal diagnostics log through it: `Main`'s fatal malformed-request
  path at `ERROR`, `Main`'s reported generation failure and `GenerationRun`'s per-file progress at
  `DEBUG`. `:recordbuf-fixtures-native` carries the same pair as `testImplementation` /
  `testRuntimeOnly`: `GoldenSeeder` logs its report at `INFO` through them, so `seedGoldens`
  shows it on stderr. Why slf4j-simple specifically: its ONLY output channel is stderr, so it can
  never touch the protoc plugin's stdout `CodeGeneratorResponse` protocol; its default level INFO
  keeps the launched plugin quiet (development debug:
  `-Dorg.slf4j.simpleLogger.defaultLogLevel=debug`). That replaces the old pattern of
  temporary `System.err` debug dumps left in formatter/writer code and stripped by hand. No
  other module gets a logging framework, and no generated code (`.rec` surface) depends on one (R22).
  `PluginMain.java`'s `System.in`/`System.out` remain the sanctioned protoc-plugin stdio protocol
  I/O, not application logging.
- **Coverage: JaCoCo, gated in `check`** (the three fixture modules, `:recordbuf-generator` and `:recordbuf-codegen`).
  The fixture modules share `fixtures/coverage.gradle.kts` and each measures its own test run, with two gates that are
  apart on purpose (the generated code is many times larger, so together a library could lose its tests unnoticed):
  `coverageLibrariesVerification` for the runtime, json, avro, graphql and grpc classes, and
  `jacocoTestCoverageVerification` for the generated code listed in `fixtures/coverage-representatives.txt`: **one
  example of each kind of code the generator writes, not all of it**. A feature that generates a new kind of code adds
  its example there; do not write test cases only to cover another fixture message. A pattern that matches nothing fails.
  `:recordbuf-generator` and `:recordbuf-codegen` each gate their own unit-test coverage
  (`generator/build.gradle.kts`, `codegen/build.gradle.kts`; minimums LINE 0.91 / BRANCH 0.80 and
  LINE 0.85 / BRANCH 0.78). Codegen measures all its main classes; the generator
  excludes the generated classes: `recordbuf/**` (protobuf output of the options proto) and the
  record-builder `model/*Builder` classes with their nested `With` interfaces. Do not lower any minimum.
- **Protobuf runtime:** generated codecs use
  `com.google.protobuf.{CodedInputStream,CodedOutputStream}` — keep
  `com.google.protobuf:protobuf-java` (`4.36.2`, pinned in the catalog) on
  the consumer classpath.

## Fixtures: golden matrix

The fixture modules form a case × format matrix. A `GoldenCase` (`fixtures/src/test/java/.../fixture/golden/`)
is one built record with one outcome per format: lossless, expected-after-trip, or not applicable. The
five `GoldenFormat` adapters live in `golden/format/`: protobuf binary (`.pb.hex`), proto3 JSON through
the generated `Interop` (`.proto3.json`), Jackson (`.jackson.json`), Avro binary (`.avro.hex`) and
canonical Avro JSON (`.avro.json`). `GoldenMatrix` turns each applicable pair into a forward and a
reverse test, and `GoldenStore` resolves goldens at `golden/<family>/<case>.<ext>`. The case sources
the seeder walks are listed in `GoldenCaseRegistry`. `docs/compatibility-suite.md` has the
details. Rules:

- **Goldens are frozen.** A golden changes only by reviewed hand edit. Adding or renaming a golden
  file is fine. Changing the content of an existing golden is a **stop condition**: stop and surface
  it, do not edit it.
- **The seeder writes missing goldens only** (`./gradlew :recordbuf-fixtures-native:seedGoldens`). It skips
  existing goldens and never overwrites one. Jackson goldens it writes are recordbuf's own output and
  need human review before commit. `seedGoldens` is not part of `check`.
- **JSON goldens are order-sensitive.** Both sides are normalized to a pretty-printed tree; member
  order and value types count, whitespace does not.
- **A family has goldens only in the formats it is about.** Its `*Cases` source overrides `formats()`; the default is all
  five. An option about JSON changes no other format (`JsonOptionsEquivalenceTest` in the generator checks that for every
  fixture), so its cases have Jackson goldens only. For an option that changes generated code but not the bytes, compare
  with a twin message and round-trip, as `SealedTwinTest` does.
- **The matrix runs from the registry.** `GoldenCaseRegistryTest` runs every registered family in every module; a family
  needs no test class of its own.
- **The coverage gates must not be lowered.** Lowering a minimum is a stop condition.
- **Gaps are ledgered and close one per change.** Every `GAP(<id>)` marker in a vendored proto has a
  row in `fixtures/src/test/resources/golden/gap-ledger.md`, and every construct row has a marker
  (`GapLedgerTest`). Closing one is a single change: uncomment or fix the construct, fix the generator,
  seed its goldens in every applicable format, remove the row and marker. Conformance-only rows must
  be named by a gap row in `conformance-manifest.md`.
- **The vendored corpus is minimal-edit.** `fixtures/src/main/proto/test_messages_proto3.proto` changes
  only to switch recordbuf's surfaces on and to comment out gaps (KTD11); its header lists the edits.
- **Structural checks stay structural.** Reflection, annotation and builder assertions are not goldens.
- Generator findings that are not proto constructs go in `docs/known-findings.md`, not the ledger.

## How to run / verify

- Full check (compile + test + assemble + coverage gate): `./gradlew build`
- Tests (JUnit Platform — no AssertJ/Mockito are in this project's classpath
  yet): `./gradlew test`
- Other library versions: `./gradlew compatTest -Pcompat=oldest`, or any versions
  (`-Pcompat=org.apache.avro:1.12.0,io.grpc:1.70.0`). It swaps them on the library tests and on
  `:recordbuf-fixtures-direct` and `:recordbuf-fixtures-native`, whose generated code it compiles against them (in
  the native suite an Avro version is also the version of the `avro-compiler` the generator runs). CI runs `oldest` on every change
  (`build.yml`) and the newest releases weekly (`compat.yml`). Do not raise an `oldest-*` version in the catalog
  without asking: it drops support. Library and generated code must not use an API newer than those versions.
- Public API of runtime, json, avro, graphql and grpc against the last release: `./gradlew apiCheck` (japicmp; part of
  `check`). A removed or changed member breaks libraries whose records an earlier release generated, so keep the old
  member. An intended break needs a line with its reason in `config/api/accepted-breaks.txt`; ask first. After a
  release, set `api-baseline` in the catalog to it and remove the lines the check then rejects.
- Missing golden seeding (writes missing only, never overwrites):
  `./gradlew :recordbuf-fixtures-native:seedGoldens`
- Coverage report: `./gradlew :recordbuf-fixtures-direct:jacocoTestReport` / `:recordbuf-fixtures-native:jacocoTestReport` (also `:recordbuf-generator:` and `:recordbuf-codegen:`)
- Profile a benchmark (JFR; async-profiler too when `ASYNC_PROFILER_LIB` is set):
  `./gradlew :recordbuf-benchmarks:profile -Pbench=ConformanceBenchmark.decode [-PprofileQuick]` — prints
  top CPU and allocation frames; artifacts in `benchmarks/build/profiles/`. See
  `docs/solutions/performance-issues/profiling-jmh-benchmarks-with-jfr-and-async-profiler.md`.
- Regenerate the plugin launcher for use by `protoc`:
  `./gradlew :recordbuf-generator:installDist`
  → the launched launcher is `generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf`
  (self-contained: execs `java -cp … bijnagte.recordbuf.plugin.Main` with its `lib/` populated).
  Note: `installDist` also emits a `generator/build/scripts/protoc-gen-recordbuf`, but that is a
  *staging* artifact, not the launcher -- it is meant to be run from the `install/.../bin/` location
  where its `lib/` sits; invoked in place its `APP_HOME` resolves to `generator/build` and looks
  for a `generator/build/lib` that does not exist, so `protoc` must be pointed at the `install/.../bin/`
  launcher.
- `installDist` is for protoc-launched use only: the Gradle plugin, the fixtures' recordbuf output, the benchmarks and the samples generate through the in-repo generator project and do not need it. The fixtures' `parityReference` and the CLI/plugin parity tests do use it.
- Gradle plugin: `./gradlew -p gradle-plugin check` (unit and TestKit functional tests, gates; also run by root `check`), and `./gradlew -p gradle-plugin/smoke check` (the adopter-style smoke build that runs the real generator).
- Maven plugin: `./gradlew mavenPluginBuild` (installs the published modules in the local Maven repository, then runs `./mvnw install` in `maven-plugin/`: unit and functional tests, gates; also run by root `check`), or directly `cd maven-plugin && ./mvnw verify` once the modules are installed. There is no global `mvn`: use the wrappers (`maven-plugin/mvnw`, `samples/petstore-quarkus/mvnw`). The Quarkus sample: `./gradlew petstoreQuarkusSample`, or `cd samples/petstore-quarkus && ./mvnw verify` after `mavenPluginBuild`; the native scenario tests: `./mvnw verify -Pnative` there, with `GRAALVM_HOME` set.
- Generate code from a `.proto` by hand (after `installDist`):
  ```bash
  protoc --plugin=protoc-gen-recordbuf=$PWD/generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf \
         --recordbuf_out=src/main/java <some>/hello.proto
  ```
- Gradle is configured for **cache + parallel** (`gradle.properties`); expect
  up-to-date cache hits and run `./gradlew --rerun-tasks` only to bypass it.

## Conventions specific to this project

- **Match existing code:** the plugin's model records ARE JSpecify-annotated
  (`@NullMarked` on the package + `@Nullable` for the `comment`/`name` /
  `message`/`enum` fields) and carry `@RecordBuilder`. Don't strip them. Add
  new annotations only when a new model record is added, not per-declaration.
  The un-annotated `types`/`core`/`avro`/`graphql`/`jsonschema`/`grpc`/top-level `Main`/`CodeGenerator` classes
  follow the older, un-annotated style until they are touched.
- Generated code (wherever you point `--recordbuf_out`; the fixtures use
  `fixtures/src/main/java`) — prefer editing the generator / source model over
  hand-patching generated outputs; if you must, say so.
- The `com.google.protobuf.compiler` shim: don't rename or refactor without a
  reason.
- Generator code builds Java only through the `J` facade (`codegen/.../source/J.java`), with
  typed placeholders (`@T`, `@N`, `@S`, `@L`, `@E`) in every template; a refactor that must not
  change output proves it by diffing the generated sources before and after (see
  `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`).

## Verification before "done"

1. `./gradlew build` is green (compile + `./gradlew test`).
2. If codegen was touched: `./gradlew :recordbuf-generator:installDist`, re-generate a sample
   `.proto`, and confirm the generated output compiles + round-trips. If the Gradle plugin was touched:
   `./gradlew -p gradle-plugin check` and `./gradlew -p gradle-plugin/smoke check`.
3. No manual reformatting that the project doesn't otherwise enforce.

## Publishing (Maven Central)

- **Published modules:** `runtime`, `json`, `avro`, `graphql`, `grpc`, `options`, `codegen` and `generator` (the thin generator jar, with the Shadow variant kept out of the `java` component; `codegen` because the generator's POM depends on it), plus the `bom` platform (`recordbuf-bom`, a POM with no jars; it lists the modules, including generator and codegen, and the aligned third-party versions, so a new published module must be added to its constraints too). The Gradle plugin (`recordbuf-gradle-plugin` and its marker) publishes from the included `gradle-plugin` build into the root staging repository, reached by the root's `publishAllPublicationsToStagingRepository`; the Maven plugin (`recordbuf-maven-plugin`: jar, sources, javadoc, POM, no marker, not in the BOM) joins it from the standalone `maven-plugin/` build through the root's `mavenPluginStage` task (`mvnw deploy`) under the same task. `fixtures` and `benchmarks` are never published. The fat jar and the jlink zips (the CLI and protoc plugin) ship only as GitHub release assets, which keeps their large jars (the fat jar is ~20 MB) under Central's size limit.
  Coordinates are `io.github.bijnagte.recordbuf:<module>:<version>`.
- **Version comes from one place:** the `releaseVersion` Gradle property, read in the root `build.gradle.kts` and
  inherited by every subproject. Do not hard-code a version in a module's build file.
- **Before a release**, follow the checklist in `RELEASING.md`: benchmarks, a dry run of the `release`
  workflow and a `compat` run.
- **Release = push a tag** `v<version>` (e.g. `v0.0.2`). `.github/workflows/publish.yml` validates the tag,
  runs `./gradlew build`, stages with `publishAllPublicationsToStagingRepository`, then uploads with
  `:recordbuf-generator:jreleaserDeploy`. All modules go up as ONE deployment, which waits in the Central Portal until
  someone clicks Publish (`stage = UPLOAD`). Central never overwrites a version, so a bad release needs a new version.
  Afterwards raise `api-baseline` in `gradle/libs.versions.toml` to the release, so `apiCheck` compares with it.
- **No third-party publishing plugin besides JReleaser.** The root `build.gradle.kts` applies Gradle's built-in
  `maven-publish` to the `publishedModules` set (POM, sources and javadoc jars, a `staging` repository at
  `build/staging-deploy`). JReleaser (`deploy.maven.mavenCentral.sonatype` + `signing`, in `generator/build.gradle.kts`)
  signs the staged files, checks POMs, and uploads. Credentials are `JRELEASER_MAVENCENTRAL_SONATYPE_USERNAME/_PASSWORD`;
  the key is `JRELEASER_GPG_SECRET_KEY` + `JRELEASER_GPG_PASSPHRASE`. Signing is active only when the key variable is set,
  so the GitHub release job and local runs need none. `signing.verify` is off to avoid a public-key secret. The Portal
  namespace is set explicitly (`io.github.bijnagte`); it is not the groupId. (This replaced the vanniktech
  publishing plugin; do not reintroduce it.)
- **`options` publishes a resource-only jar:** `java-library` with `src/main/proto` as a resource root, so the jar
  holds `recordbuf_options.proto` at its root.
- **The generator builds an executable fat jar** (`shadowJar`, `com.gradleup.shadow`, catalog alias `shadow`). It is not
  published anywhere: it is the input of the jlink zips below. Its manifest `Add-Exports` is derived from `javacPackages`, the same list as the launcher's `--add-exports` flags,
  because `java -jar` cannot take JVM flags. `mergeServiceFiles()` keeps the slf4j binding working.
- **GitHub releases are a second, independent channel** (`.github/workflows/release.yml`, same `v*` tag as the Central
  publish): JReleaser (`org.jreleaser`, catalog alias `jreleaser`, configured at the end of `generator/build.gradle.kts`)
  builds jlink runtime zips for linux/osx x86_64+aarch_64 and windows x86_64 and uploads them with a checksum file.
  Non-obvious points, each learned the hard way:
  - Each platform's zip is built on its own runner (matrix in `release.yml`: `ubuntu-latest`, `ubuntu-24.04-arm` (public
    repos only), `macos-latest`, `macos-15-intel`, `windows-latest`), so jlink links from the runner's Temurin 25 (no `jmods` needed,
    JEP 493) and the zip is named `protoc-gen-recordbuf-<version>-<platform>.zip`. The release job downloads the five
    zips into `generator/build/release-assets` and runs `jreleaserRelease` (NOT `FullRelease`, which would assemble
    again). That directory's existence switches the build: `files` (upload + checksum the zips) goes on and the jlink
    assembler goes off, because the release step otherwise demands the host's own zip. Local assembles are unaffected.
  - Do not use JReleaser's default jlink `--strip-debug` with cross-platform images: on a Linux host it runs the host
    `objcopy` over every target runtime. Native builds do not hit this.
  - Do NOT pass the `--add-exports` flags via JReleaser `jvmOptions`: it forwards them to jlink as one quoted
    `--add-options` string, which jlink bakes in garbled (a JVM "Unknown module" warning on every run). They go through
    `environmentVariables { DEFAULT_JAVA_OPTS }` instead, and `src/jreleaser/.../bin/launcher.tpl` is the stock template
    with one change (`{{{value}}}`, unescaped) because the stock one HTML-escapes `=` to `&#61;`. Regenerate it with
    `jreleaserTemplateGenerate` when bumping JReleaser and re-apply that change.
  - `jdeps` needs `multiRelease = base` because the fat jar is multi-release.
  - The Windows zip's `.bat` launcher has the same two problems as the shell one (HTML-escaped `=`, and the value wrapped
    in quotes), and a custom `launcher.bat.tpl` cannot fix it: on a Windows host JReleaser resolves custom templates as
    `bin\launcher.bat.tpl` beside the stock `bin/launcher.bat.tpl` and renders both, so the stock one still produces the
    launcher (found by the `workflow_dispatch` dry run; the trace log shows both). The Windows launcher therefore stays
    stock and gets `windows.put("DEFAULT_JAVA_OPTS", "@%BASEDIR%\\conf\\jvm.args")`, a JVM argument file with no `=`
    to escape; `conf/jvm.args` is written from `gjfJvmArgs` and added to every zip by a `fileSet`.
  - The release smoke test sends a real minimal CodeGeneratorRequest (not an empty one) and checks for `p/M.java`: only a
    JVM that has the `--add-exports` flags can format the output, so it proves the flags on every platform.
  - `jreleaserTemplateGenerate` overwrites `launcher.tpl`; restore it from git after running it.
  - The release workflow also has a `workflow_dispatch` trigger: run by hand it builds and smoke-tests every platform's zip
    and creates no release. Use it to check a zip change before tagging.
  - CI needs `fetch-depth: 0` (changelog) and `branch = main` (the tag checkout is a detached HEAD).
- **Javadoc must pass doclint** (the javadoc jar is part of publishing). Write `{@code X}` for classes that are not
  imported into the file. A `{@link}` to a missing class fails the publish.
  Javadoc runs with `-Xdoclint:all,-missing` (root `build.gradle.kts`): everything that breaks a javadoc is still
  checked, but a missing `@param`/`@return`/comment is not a warning (hundreds per module, capped at 100).
- Verify locally with `./gradlew publishToMavenLocal` (every module into `~/.m2`) or
  `./gradlew -PreleaseVersion=0.1.1-test publishAllPublicationsToStagingRepository` (what the upload sends). To exercise the
  JReleaser side without uploading, dry-run it with a throwaway key: `JRELEASER_DRY_RUN=true JRELEASER_GPG_SECRET_KEY=... 
  JRELEASER_GPG_PASSPHRASE=... JRELEASER_MAVENCENTRAL_SONATYPE_USERNAME=u JRELEASER_MAVENCENTRAL_SONATYPE_PASSWORD=p
  ./gradlew -PreleaseVersion=0.1.1-test :recordbuf-generator:jreleaserDeploy`. Use a non-snapshot version or the deployer is inactive.


## Skills (apply automatically, user-level)

`java-code-style`, `java-unit-testing`, `java-gradle-build`, and
`java-design-review` from `~/.pi/agent/skills/` are in scope here. They carry
the cross-project defaults; the overrides above win where they conflict. The
former divergences — Spotless and Error Prone/NullAway — are now wired to those
same defaults; this session additionally wired a **first-party Checkstyle quality gate**
(a non-formatting layer complementary to Spotless — see the **Checkstyle** bullet above), a
**project-wide `-Werror` gate** (`options.compilerArgs.add("-Werror")` in the root `build.gradle.kts`,
enforcing no `@Deprecated` API usage unless explicitly suppressed — see the **-Werror** bullet above),
and flipped the `SourceRenderer` to emit Javadoc *before* annotations at every site (Oracle spec).
So all the cross-project defaults are now wired, logging included: the modules with a logging
framework are `:recordbuf-generator` (SLF4J + slf4j-simple to stderr) and, in test scope only,
`:recordbuf-fixtures-native` (the golden seeder's report); see the **Logging** bullet above. `Main.java`'s
`System.in`/`System.out` remain the sanctioned protoc-plugin stdio protocol exception.

<!-- BEGIN COMPOUND PI TOOL MAP -->
## Compound Engineering (Pi compatibility)

This block is added by the pi-compound-engineering package.

Pi extensions used by skills shipped by this package:
- Required for full functionality: `pi-subagents` (by nicobailon) provides the `subagent` tool used by ce-compound, ce-code-review, ce-plan, ce-compound-refresh, and other parallel-agent skills.
- Recommended: `pi-ask-user` (by edlsh) provides the `ask_user` tool; skills fall back to numbered options in chat when it is missing.

Install with:
  pi install npm:pi-subagents
  pi install npm:pi-ask-user
<!-- END COMPOUND PI TOOL MAP -->
