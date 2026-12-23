<p align="center">
  <img src="site/docs/assets/logo-wordmark.svg" alt="recordbuf" height="72">
</p>

# recordbuf

[![Maven Central](https://img.shields.io/maven-central/v/io.github.bijnagte.recordbuf/recordbuf-runtime?label=Maven%20Central&color=009688)](https://central.sonatype.com/artifact/io.github.bijnagte.recordbuf/recordbuf-runtime)
[![build](https://github.com/Bijnagte/recordbuf/actions/workflows/build.yml/badge.svg)](https://github.com/Bijnagte/recordbuf/actions/workflows/build.yml)
[![GitHub release](https://img.shields.io/github/v/release/Bijnagte/recordbuf?color=009688)](https://github.com/Bijnagte/recordbuf/releases)
[![License: MIT](https://img.shields.io/github/license/Bijnagte/recordbuf?color=009688)](LICENSE)

> A `protoc` plugin that turns `.proto` files into idiomatic Java records that act as
> your domain model, with deterministic, generated bindings to the protobuf wire format,
> protobuf-java, Avro, JSON, GraphQL, and JSON Schema, so there is no hand-written adapter left to drift.

`recordbuf` builds **`protoc-gen-recordbuf`**, a [protoc plugin](https://protobuf.dev/develop/plugins/)
written in Java. Point `protoc` at it with `--recordbuf_out=…`. For every message and enum
it emits a Java `record` / `enum` that carries:

- its own protobuf **codec**, byte-compatible with protobuf-java,
- an **unknown-field carrier**, so fields from a newer schema survive a decode → encode round-trip,
- a **builder**, **sealed-interface oneofs**, and **native well-known types** (`Instant`, `Duration`, …),
- opt-in **[views](https://bijnagte.github.io/recordbuf/reference/options/#views)**: a message can
  flatten other messages, so its record exposes their fields and implements a generated interface
  for each view it requires, while the protobuf wire keeps them nested,
- optional bindings: **Jackson JSON** annotations, an **Avro** record wrapper (a specific record
  that reads and writes the record directly), a **protobuf-java interop** converter, an opt-in
  **GraphQL** schema and wiring, and an opt-in **JSON Schema** file.

The `.proto` is the single source of truth.

**Documentation: <https://bijnagte.github.io/recordbuf/>**

## Install

Latest release and coordinates are always current on the [install page](https://bijnagte.github.io/recordbuf/install/). In short:

```kotlin
dependencies {
    implementation(platform("io.github.bijnagte.recordbuf:recordbuf-bom:<version>"))  // one version for every recordbuf jar and its shared libraries
    implementation("io.github.bijnagte.recordbuf:recordbuf-runtime")
    implementation("io.github.bijnagte.recordbuf:recordbuf-json")   // JSON surface, on by default
    implementation("io.github.bijnagte.recordbuf:recordbuf-avro")   // Avro bridge, on by default
}
```

The `recordbuf-bom` platform aligns the versions of the recordbuf modules and of the third-party libraries they share (protobuf-java, Jackson, Avro, graphql-java, and others), so you declare each jar without a version. Without it, pin every recordbuf module to the same version yourself.

With Gradle, the recordbuf plugin generates the records and gets `protoc` and the generator from Maven Central. It is on Maven Central, not yet on the Gradle Plugin Portal, so add `mavenCentral()` to the `pluginManagement` repositories in `settings.gradle.kts`:

```kotlin
plugins {
    java
    id("io.github.bijnagte.recordbuf") version "<version>"
}
```

With Maven, the recordbuf Maven plugin does the same: add `io.github.bijnagte.recordbuf:recordbuf-maven-plugin` with its `generate` goal to `<build><plugins>`, and it resolves `protoc` and the generator from Maven Central, with no other plugin, extension or per-OS profile.

For `protoc` and the command line, the generator is a per-platform zip with a bundled Java runtime from the [GitHub releases](https://github.com/Bijnagte/recordbuf/releases) (Linux, macOS and Windows). Copy-paste setups for [Gradle](https://bijnagte.github.io/recordbuf/setup/gradle/), [Maven](https://bijnagte.github.io/recordbuf/setup/maven/) and [`protoc` directly](https://bijnagte.github.io/recordbuf/setup/protoc/) are in the docs.

### Try it from the command line

The platform zip is also a command line tool with its own `protoc`, so you can try recordbuf with no toolchain:

```bash
bin/protoc-gen-recordbuf generate path/to/protos --out src/main/java   # same files as protoc --recordbuf_out
bin/protoc-gen-recordbuf verify path/to/protos                         # validate through generation, write nothing
```

See [Command line](https://bijnagte.github.io/recordbuf/setup/cli/) for options, which `protoc` is used and exit codes.

## Example

```proto
message Sub {
  string text = 1;
}
```

```java
Sub s = Sub.builder().text("hi").build();

byte[] wire = s.toByteArray();            // protobuf wire format
Sub back = Sub.fromBytes(wire);           // unknown fields kept in back.unknownFields()

String json = new ObjectMapper().writeValueAsString(s);   // Jackson surface (default on)
SubAvro avro = SubAvro.of(s);                             // Avro bridge (default on): a wrapper
Sub fromAvro = avro.record();
```

## Learn more

| | |
|---|---|
| [Tutorial](https://bijnagte.github.io/recordbuf/tutorial/) | A `.proto` to a verified round trip in ten minutes |
| [Build setup](https://bijnagte.github.io/recordbuf/setup/) | Gradle, Maven and `protoc` recipes using the released artifacts |
| [Modules](https://bijnagte.github.io/recordbuf/modules/) | Which artifact you need, with coordinates and Javadoc |
| [Reference](https://bijnagte.github.io/recordbuf/reference/generated-output/) | Generated output, plugin parameters, options (views included), bindings, GraphQL, decode limits |
| [Pet store samples](https://bijnagte.github.io/recordbuf/guides/petstore/) | One set of records over REST, gRPC, GraphQL and Avro, in Spring Boot, Netflix DGS, Micronaut and Quarkus |
| [Coming from protobuf-java](https://bijnagte.github.io/recordbuf/guides/protobuf-java/) | What changes, what stays, and the interop converter |

Why recordbuf exists and for whom is in [STRATEGY.md](./STRATEGY.md). The project vocabulary (codec, unknown-field carrier, Avro record wrapper, ...) is in [CONCEPTS.md](./CONCEPTS.md). The docs site source is in [`site/`](./site/README.md).

---

# Contributing and internals

Everything below is for working on recordbuf itself. Everything is built with the Gradle wrapper, not a global `gradle`, on a JDK 25 toolchain.

## Building from source

```bash
# 1. Build the generator and its self-contained launcher.
./gradlew :recordbuf-generator:installDist

# 2. Run it through protoc. Add options/src/main/proto to -I if your .proto imports
#    recordbuf_options.proto.
protoc --plugin=protoc-gen-recordbuf="$PWD/generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf" \
       -I options/src/main/proto -I path/to/protos \
       --recordbuf_out=src/main/java \
       path/to/protos/your.proto

# 3. Build and test the project itself (compile, tests, Spotless, Checkstyle, Error Prone/NullAway).
./gradlew build
```

Use the launcher under `generator/build/install/protoc-gen-recordbuf/bin/`. `installDist` also writes a staging script to `generator/build/scripts/`, but that one cannot find its `lib/` when run in place. `./gradlew :recordbuf-generator:shadowJar` builds the executable jar, `generator/build/libs/recordbuf-generator-<version>-all.jar`.

The fixtures and benchmarks generate through the recordbuf Gradle plugin built from this repository ([`gradle-plugin/`](./gradle-plugin), an included build), so no build here needs a release. [`fixtures/build.gradle`](./fixtures/build.gradle) also applies `com.google.protobuf` (protobuf-gradle-plugin) for the protobuf-java, grpc-java and parity reference outputs. For a project outside this repository use the released artifacts, as the [build setup](https://bijnagte.github.io/recordbuf/setup/) pages show.

There are four pet store samples under [`samples/`](./samples): [Spring Boot](./samples/petstore/README.md), [Netflix DGS](./samples/petstore-dgs/README.md), [Micronaut](./samples/petstore-micronaut/README.md) and [Quarkus](./samples/petstore-quarkus/README.md). Spring, DGS and Micronaut are standalone Kotlin DSL builds that apply the recordbuf Gradle plugin and include this repository. Quarkus is a standalone Maven build (with its own `mvnw`) that applies the recordbuf Maven plugin, which it resolves, with the recordbuf libraries, from your local Maven repository, where the root build installs them first. `./gradlew build` runs them all (one `<name>Sample` task each, such as `petstoreSample`). They share one proto and one black-box [scenario suite](./samples/scenarios/README.md); the [site guide](https://bijnagte.github.io/recordbuf/guides/petstore/) compares them.

## Docs site

The adopter docs are a Zensical site in [`site/`](./site/README.md), published to GitHub Pages. Release versions and download links are filled in at build time from Maven Central and the latest GitHub release.

## How it works

The diagram shows one `protoc` invocation, from request to generated files.

```mermaid
flowchart TB
  P["protoc"]
  M["Main<br/>reads CodeGeneratorRequest from stdin"]
  L["FileTable + ModelLoader<br/>load all files into model records"]
  T["types package<br/>Java types and WKT mapping"]
  W["writer package<br/>record, enum, codec, interop mappings"]
  B["bridge package<br/>Avro schema, wrapper (or SpecificCompiler + converter)"]
  C["recordbuf-codegen<br/>Java source AST and renderer"]
  F["GoogleJavaFormatter"]
  R["CodeGeneratorResponse<br/>written to stdout"]
  J["Generated sources<br/>records, enums, Avro wrappers"]

  P --> M
  M --> L
  L --> T
  T --> W
  T --> B
  W --> C
  C --> F
  F --> R
  B --> R
  R --> J

  classDef external fill:#ffffff,stroke:#333333,color:#000000
  classDef internal fill:#eeeeff,stroke:#6666aa,color:#000000
  class P,J external
  class M,L,T,W,B,C,F,R internal
```

## Compatibility suite

`:recordbuf-fixtures` checks that generated records stay compatible with frozen copies of their data
in five formats, and it measures protobuf compatibility against the official conformance suite. Each
case is one built record. Each format the case applies to has a golden: a committed file, seeded once
from the library that produced it, and never rewritten by the suite.

### Formats

| Golden | Format | Seeded from | Applies when |
|---|---|---|---|
| `.pb.hex` | protobuf binary | protobuf-java: the record's bytes, parsed and re-serialized | the record has a protobuf-java reference class |
| `.proto3.json` | proto3 JSON, through the generated `Interop` converter | protobuf-java `JsonFormat` | the run's `proto_mode` is `native` or `both` |
| `.jackson.json` | Jackson JSON | recordbuf's own mapper; **review by hand**, there is no independent source | the Jackson surface is on |
| `.avro.hex` | Avro binary, single-object encoding | Avro's encoder | the record has a generated Avro wrapper |
| `.avro.json` | canonical Avro JSON | Avro's JSON encoder | the record has a generated Avro wrapper |

An `.avro.hex` golden starts with the single-object marker `C3 01`, then the 8-byte CRC-64-AVRO
fingerprint of the writer schema, then the datum. A schema change rewrites that header in every Avro
binary golden. `.avro.json` has no fingerprint, so it changes only when the record's data or shape
changes.

Goldens live at `fixtures/src/test/resources/golden/<family>/<case>.<ext>`. Binary goldens are
lowercase hex, 32 bytes per line.

### How a case is checked

A case declares one outcome per format: lossless, expected-after-trip, or not applicable. Each
applicable pair gets two tests.

- **forward**: serialize the built record and compare with the golden. JSON is compared after both
  sides are parsed to a tree and pretty-printed, so member order and value types count and whitespace
  does not. Binary is compared byte for byte.
- **reverse**: deserialize the golden and compare with the built record. A format that drops
  information by design compares with the case's *expected-after-trip* record instead, for example the
  unknown-field carrier under proto3 JSON.

The protobuf binary reverse check also parses the golden with protobuf-java and requires it to
re-serialize to the same bytes. A pair the format does not apply to shows as **not applicable**, with
its reason. It is skipped, never passed.

```mermaid
flowchart TB
  R["Built record<br/>(GoldenCase)"]
  PB[".pb.hex golden"]
  PJ[".proto3.json golden"]
  JJ[".jackson.json golden"]
  AH[".avro.hex golden"]
  AJ[".avro.json golden"]
  RR["Record read back"]
  PO["protobuf-java parse + re-serialize"]
  OK["Pass: forward equal, reverse equal"]

  R -->|"codec encode"| PB
  PB -->|"codec decode"| RR
  PB -->|"protobuf-java oracle"| PO
  R -->|"Interop.to + JsonFormat print"| PJ
  PJ -->|"JsonFormat parse + Interop.from"| RR
  R -->|"Jackson mapper"| JJ
  JJ -->|"Jackson mapper"| RR
  R -->|"Avro wrapper + binary encoder"| AH
  AH -->|"Avro decoder + wrapper.record()"| RR
  R -->|"Avro wrapper + JSON encoder"| AJ
  AJ -->|"Avro JSON decoder + wrapper.record()"| RR
  RR --> OK
  PO --> OK

  classDef golden fill:#ffffff,stroke:#333333,color:#000000
  classDef step fill:#eeeeff,stroke:#6666aa,color:#000000
  class PB,PJ,JJ,AH,AJ golden
  class R,RR,PO,OK step
```

The forward check compares each golden with the output of the arrow leaving the built record.

### Adding a case

1. Add the case to its family's `*Cases` source, a `GoldenCaseSource` (usually extending
   `JacksonGoldenCases`, which fixes the five formats). Declare an outcome for each format, then build
   the case against `formats()`.
2. Register a new source in `GoldenCaseRegistry.sources()`. The seeder walks only registered sources.
3. Make sure a `@TestFactory` runs it: `GoldenMatrix.of(GoldenStore.classpath(), source.formats()).tests(source.cases())`.
4. Seed the missing goldens (below), review them, and commit them with the case.

### Seeding goldens

```bash
./gradlew :recordbuf-fixtures:seedGoldens
```

The task writes each missing golden and lists the existing ones as skipped. It never overwrites, and
`check` does not run it. Review the report before committing: each Jackson golden it creates is
flagged `REVIEW`.

A `.pb.hex` golden is protobuf-java's encoding of the record's own bytes. An encoder that drops a field
therefore seeds the same dropped bytes. Only the reverse check catches that, when the golden no longer
decodes to the built record.

### Gaps

Constructs and conformance scenarios that recordbuf does not satisfy yet are tracked in the
[gap ledger](fixtures/src/test/resources/golden/gap-ledger.md). A construct gap has a `GAP(<id>)`
marker in a vendored proto under `fixtures/src/main/proto`. The construct is commented out there when
it does not generate, or left active with the marker above it when it generates but is wrong in one
format. `GapLedgerTest` fails when a marker has no row, a construct row has no marker, or an id
repeats.

Each gap closes in its own change: uncomment or fix the construct, fix the generator, seed its goldens
in every applicable format, and remove the row and its marker. A conformance entry that is listed as a
known gap fails once its case starts passing, so its entry goes in the same change.

Generator findings that are not proto constructs are in [docs/known-findings.md](docs/known-findings.md).

### Conformance mirror

[`conformance-manifest.md`](fixtures/src/test/resources/golden/conformance-manifest.md) inventories the
proto3 scenario groups of the official protobuf conformance suite at tag `v36.2`. Each group is
covered, a gap, or not applicable, and `GapLedgerTest` cross-checks the manifest against the ledger.
The scenarios are mirrored as Java tests in `fixtures/src/test/java/bijnagte/recordbuf/fixture/conformance/`.
Google's C++ runner is not used.

- **Binary** scenarios decode with recordbuf and compare with protobuf-java. Inputs the suite rejects
  must throw in recordbuf. Where protobuf-java accepts an input the suite rejects (the `BadTag` cases),
  the mirror asserts the reference's acceptance and records recordbuf's acceptance as a gap.
- **JSON** scenarios run `JsonFormat` → protobuf-java message → `Interop.from` → record → `Interop.to` →
  `JsonFormat`, for both halves. A scenario that names a commented-out construct aborts its recordbuf
  half with that construct's gap id. A scenario the record path still gets wrong runs and aborts with
  its gap id, listed in `KNOWN_GAPS` in `JsonConformance`.
- Groups that only exercise `JsonFormat`'s own parse rejection are not applicable: they belong to Google.

### Coverage gate

`fixtures/build.gradle` measures the fixtures test run with JaCoCo over the runtime, json and avro
classes and the module's `.rec` output. The vendored corpus package is excluded as new scope. `check`
runs `jacocoTestCoverageVerification`, whose minimums are line 0.8 and
branch 0.7 (raised from the pre-restructure baseline). Those minimums do not go down. Report: `./gradlew :recordbuf-fixtures:jacocoTestReport`.

### Other library versions

`./gradlew compatTest -Pcompat=<versions>` runs the library tests and the direct and native fixture suites on other versions of
protobuf-java, Avro, grpc-java or any other library, with no change to the repository. `-Pcompat=oldest` uses the oldest
supported ones (`oldest-*` in `gradle/libs.versions.toml`); CI runs that on every change. The `compat` workflow does the
same from the Actions tab with versions you type in, and every week with the newest releases. The syntax, including
replacing an artifact with a repackaged one, is in the
[docs](https://bijnagte.github.io/recordbuf/modules/#library-versions).

## Project layout

Thirteen co-versioned subprojects (`io.github.bijnagte.recordbuf:<version>`) live in role-named directories under the
repo root, next to the `gradle-plugin/` included build and the `maven-plugin/` Maven build. The root `build.gradle.kts` is an aggregator that also applies the shared quality gates.

| Dir | Project | Role |
|---|---|---|
| `generator/` | `:recordbuf-generator` | The plugin (`bijnagte.recordbuf.plugin.Main`). `model/` (proto model records), `types/` (type and WKT mapping), `bridge/` (the format-bridge seam), `core/` (protobuf record, codec and enum sources), and `avro/`, `graphql/`, `jsonschema/`, `grpc/` (one package per format bridge), and `nativeimage/` (the GraalVM native-image metadata, switched by `native_image=on`; not a bridge, it reads what the bridges report through `bridge/NativeImageHints`). `com/google/protobuf/compiler/` holds the protoc plugin-protocol shim, which is protocol glue and should not be refactored. |
| `codegen/` | `:recordbuf-codegen` | Generator-only, dependency-free Java source AST + `SourceRenderer` (import collection, Javadoc, formatting SPI). |
| `runtime/` | `:recordbuf-runtime` | What generated code calls: `Decoder`/`Wire` framing, `UnknownFields`, `ProtobufMessage`, `ProtobufMarshaller`, `Bytes`, `FieldMask`, `Empty`, `wkt.Wkt`, `validation.ViolationCollector`. |
| `json/` | `:recordbuf-json` | Jackson support: temporal / bytes / `FieldMask` / `Empty` (de)serializers, oneof reading, dynamic WKT bridging, the JSON envelope, `JsonViolations`. |
| `grpc/` | `:recordbuf-grpc` | gRPC runtime for the generated `<Service>Grpc` stubs: grpc-java marshallers for records and well-known types, method and service descriptors, and the embedded file descriptors server reflection reads. |
| `graphql/` | `:recordbuf-graphql` | GraphQL runtime for the generated wiring: the shared scalars and the federation `@link` schema, edge and entity lookups over DataLoaders, and `RecordbufGraphQl`. |
| `avro/` | `:recordbuf-avro` | Avro runtime support: the wrapper base and helpers the generated `<Name>Avro` wrappers call (`RecordWrapper`, `WrapperWire`, `WrapperValues`) and the WKT ↔ Avro conversions (`WktAvroBridge`). |
| `bom/` | `:recordbuf-bom` | The bill of materials: a platform that fixes the versions of the published modules and the shared third-party libraries. No code. |
| `options/` | `:recordbuf-options` | `recordbuf_options.proto`, consumed as a protoc `-I` include, not as a Gradle dependency. The Gradle plugin provides the file itself. |
| `benchmarks/` | `:recordbuf-benchmarks` | JMH throughput and allocation benchmarks comparing recordbuf codecs and interop against protobuf-java (`./gradlew :recordbuf-benchmarks:jmh`), plus a one-command profiler (`./gradlew :recordbuf-benchmarks:profile -Pbench=<regex>`, see [Profiling](#profiling)). Not published; `python3 benchmarks/run_benchmarks.py` runs them all and writes `benchmarks/results/` and the [performance page](https://bijnagte.github.io/recordbuf/reference/performance/). |
| `benchmarks-avro-native/` | `:recordbuf-benchmarks-avro-native` | The converter and native Avro baselines the wrapper benchmarks are measured against: the same benchmark protos with `avroMode = "native"`. Not published. |
| `fixtures/` | `:recordbuf-fixtures` | Per-feature `.proto` fixtures generated through the recordbuf Gradle plugin (with the real launcher as the parity reference), and the [compatibility suite](#compatibility-suite): a golden matrix over five formats, checked against protobuf-java 4.36.2 and Avro, plus a protobuf conformance mirror. Its Gradle script is Groovy because of the protobuf-gradle-plugin's DSL, which stays for the reference outputs. |
| `fixtures-both/` | `:recordbuf-fixtures-both` | Runs the shared golden matrix under `proto_mode=both` (records, codec, protobuf-java reference and `Interop`), reading the fixtures' protos, golden framework and goldens in place. Not published. |
| `gradle-plugin/` | included build, not a subproject | The `io.github.bijnagte.recordbuf` Gradle plugin (`bijnagte.recordbuf.gradle`): the `recordbuf` extension, the per-source-set generate task and the worker that runs the generator in a Java 25 process. It runs in Gradle's JVM, so it targets Java 17, the one exception to the Java 25 rule, and carries its own Spotless, Checkstyle, Error Prone and `-Werror` gates. Check it with `./gradlew -p gradle-plugin check`; `gradle-plugin/smoke` is an adopter-style build that applies it (`./gradlew -p gradle-plugin/smoke check`). |
| `maven-plugin/` | standalone Maven build, not a subproject | The `recordbuf-maven-plugin` (`bijnagte.recordbuf.maven`): the `generate` and `generate-test` goals, which resolve `protoc` and the generator and run the generator on a forked JVM through its embedded entry point. It runs in Maven's JVM, so it targets Java 17, and carries its own Spotless, Checkstyle, Error Prone and `-Werror` gates. Check it with `cd maven-plugin && ./mvnw verify` (unit tests, and functional tests that run the real plugin against a stub generator); the root `check` runs it as `mavenPluginBuild`. |

`samples/` holds the four pet store samples (Quarkus built with Maven, the others with Gradle), standalone builds outside this table's subprojects. `site/` is the Zensical source of the [docs site](#docs-site), also outside the Gradle build.

Other files: `gradle/libs.versions.toml` (the version catalog, where versions are bumped),
`config/checkstyle/checkstyle.xml` (shared Checkstyle config), `docs/plans/` (implementation plans),
and `docs/solutions/` (documented learnings; see [docs/README.md](./docs/README.md)).


## Profiling

`:recordbuf-benchmarks:profile` runs one JMH benchmark under JFR and prints the top CPU and allocation frames as text, so it needs no GUI.

```bash
./gradlew :recordbuf-benchmarks:profile -Pbench=ConformanceBenchmark.decode          # full run
./gradlew :recordbuf-benchmarks:profile -Pbench=ConformanceBenchmark.decode -PprofileQuick   # shorter
```

- `-Pbench` is a JMH include regex (a class, or `Class.method`). `-PprofileQuick` shortens warmup and measurement.
- The task prints `jfr view hot-methods` and `jfr view allocation-by-site`, and lists the artifacts under `benchmarks/build/profiles/<bench>/` (`profile.jfr`, never committed). Open the `.jfr` in JDK Mission Control if you want a GUI.
- To add an async-profiler CPU flame graph, download a release from <https://github.com/async-profiler/async-profiler/releases> and set `ASYNC_PROFILER_LIB` to its `libasyncProfiler.dylib` (macOS) or `libasyncProfiler.so` (Linux). The task uses it when the file exists and says which profilers ran. On macOS it samples with itimer, since there is no perf_events.
- `./gradlew :recordbuf-benchmarks:jmh` is unchanged and keeps its `-prof gc` allocation numbers.

## Development

`./gradlew build` runs every gate. Each applies to every Java subproject, and they also cover
the generated fixture output:

- **Spotless + Google Java Format.** Run `./gradlew spotlessApply` before committing.
- **Checkstyle.** A curated, non-formatting rule set.
- **Error Prone + NullAway.** NullAway runs at error severity on `@NullMarked` packages.
- **`-Werror`.** Every javac warning, including deprecation, fails the build.
- **JaCoCo (fixtures only).** The coverage minimums in `fixtures/build.gradle` are part of `check`. See [Compatibility suite](#compatibility-suite).

Generation is cached. Changing the generator re-runs fixture generation automatically, because the generator
jar is an input of the plugin's generate task. Use `--rerun-tasks` only to bypass the cache. To see the
plugin's debug logs, set `-Dorg.slf4j.simpleLogger.defaultLogLevel=debug` (they go to stderr only).

## Publishing

The modules a consumer puts on a classpath publish to Maven Central through the Central Portal under `io.github.bijnagte.recordbuf`:
`recordbuf-runtime`, `recordbuf-json`, `recordbuf-avro`, `recordbuf-graphql`, `recordbuf-grpc`, `recordbuf-options`,
the thin `recordbuf-generator` and its `recordbuf-codegen` dependency, the Gradle plugin (`recordbuf-gradle-plugin` and its plugin marker) and the Maven plugin (`recordbuf-maven-plugin`, which needs no marker),
plus the `recordbuf-bom` platform (a POM that lists the modules and the aligned third-party versions, with no jars of its own).
`fixtures/` is never published. The executable fat jar and the per-platform zips of the CLI and protoc plugin stay on the GitHub release, which keeps their large jars (the fat jar alone is about 20 MB) off Central.
`recordbuf-options` is a jar whose only content is `recordbuf_options.proto` at its root. Consumers who import
`recordbuf_options.proto` get it by adding the jar's contents to their `protoc -I` path (for example, unzip it into
a directory and pass that directory with `-I`). It imports `google/protobuf/descriptor.proto`, which protoc provides itself.
Publishing uses Gradle's built-in `maven-publish` to stage every module into one directory (wiring in the root
`build.gradle.kts`), and [JReleaser](https://jreleaser.org/guide/latest/reference/deploy/maven/maven-central.html) to sign
the staged files and upload them to the Central Portal (wiring at the end of `generator/build.gradle.kts`). The Maven plugin stages
through its own `distributionManagement` repository (the root's `mavenPluginStage` task runs `maven-plugin/mvnw deploy` into the same
directory). There is no other publishing plugin.

Before a release, on the `main` commit to release:

1. **Benchmarks.** Run `python3 benchmarks/run_benchmarks.py` with nothing else running on the machine. It measures everything
   in three forks, and rewrites `benchmarks/results/2026-workloads.md` and the
   [performance page](https://bijnagte.github.io/recordbuf/reference/performance/). Compare with the previous numbers in the
   diff, look into anything that got clearly slower or allocates more, and merge the result.
2. **Release workflow.** Run `release` by hand from the Actions tab. It builds and tests the zip of every platform and
   releases nothing.
3. **Library versions.** Run the `compat` workflow by hand, which tests the newest protobuf-java, Avro and grpc-java.

After it, add the breaking changes to the top of the GitHub release's notes; the generated ones list only the commits.

To release, push a version tag. The tag is the version, so `v0.0.2` publishes `0.0.2`:

```bash
git tag v0.0.2
git push origin v0.0.2
```

After the release, set `api-baseline` in `gradle/libs.versions.toml` to it. `./gradlew apiCheck`, part of every build,
compares the public API of the libraries with that release, so an app can upgrade recordbuf without regenerating the
libraries it uses. Intended breaks are listed with their reason in `config/api/accepted-breaks.txt`.

The `publish` workflow (`.github/workflows/publish.yml`) runs on every `v*` tag. It rejects tags that are not
`v<major>.<minor>.<patch>[-qualifier]`, builds the project, and uploads every artifact to the Central Portal as one
deployment. Then, in the [Central Portal](https://central.sonatype.com/publishing/deployments), open the new deployment,
check it, and click **Publish**. Nothing reaches Central until you do (the deployer runs with `stage = UPLOAD`).
Central never overwrites a version, so a tag that published something wrong needs a new version, not a re-push of the
same tag.

The same tag also triggers `.github/workflows/release.yml`, which creates the GitHub release and attaches the
platform zips described under [the install page](https://bijnagte.github.io/recordbuf/install/). The two workflows are independent: a failure
in one does not stop the other. The release workflow needs no secrets beyond the built-in `GITHUB_TOKEN`.

The zips are built by [JReleaser](https://jreleaser.org/guide/latest/reference/assemble/jlink.html) (its jlink
assembler), configured at the end of `generator/build.gradle.kts`. Each platform's zip is built on a runner of that
platform (a matrix in `release.yml`), so the runtime inside it is that platform's own Temurin build, and each zip is
smoke-tested there. A final job attaches the five zips to the release (Linux and macOS on Intel and ARM, Windows on Intel). Running the `release` workflow by hand (`workflow_dispatch`) builds and smoke-tests every zip without creating a release. To build the zip for your own platform locally,
run `./gradlew :recordbuf-generator:jreleaserAssemble`.

After a release, the [docs site](#docs-site) refreshes itself: the `docs` workflow runs when `release` or `publish` finishes, and daily (which catches the manual Publish click in the Central Portal), and reads the new version from Central and the GitHub release. There is no version to bump by hand.

Local builds use `0.0.1-SNAPSHOT` unless you pass `-PreleaseVersion=x.y.z`.

One-time setup (repository secrets, used by `.github/workflows/publish.yml`):

| Secret | Value |
|---|---|
| `MAVEN_CENTRAL_USERNAME` / `MAVEN_CENTRAL_PASSWORD` | A user token from the Central Portal (Account → Generate User Token). Not your login password. |
| `GPG_PRIVATE_KEY` | `gpg --armor --export-secret-keys <KEY_ID>` (ASCII-armored secret key). |
| `GPG_PASSPHRASE` | The key's passphrase. Leave empty if the key has none. |

The namespace `io.github.bijnagte` must be verified in the Central Portal before the first upload. Create a key with
`gpg --full-generate-key`, and publish its public part to a keyserver such as `keys.openpgp.org`, or Central cannot
verify the signatures. (JReleaser reads the key ID from the key itself, so there is no key-ID secret.)

The workflow maps those secrets onto the variables JReleaser reads: `JRELEASER_MAVENCENTRAL_SONATYPE_USERNAME` and
`_PASSWORD`, and `JRELEASER_GPG_SECRET_KEY` and `JRELEASER_GPG_PASSPHRASE`. Signing is on only when
`JRELEASER_GPG_SECRET_KEY` is set, so the GitHub release workflow and local runs need no key.

Local checks, which need no key and no credentials:
- `./gradlew publishToMavenLocal` installs every module into `~/.m2`.
- `./gradlew publishAllPublicationsToStagingRepository` stages them into `build/staging-deploy`, which is what the
  deployment uploads.


## License

MIT. See [LICENSE](./LICENSE).
