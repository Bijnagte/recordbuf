# Contributing

How to work on recordbuf itself. To use it, see the [documentation](https://bijnagte.github.io/recordbuf/).

You need JDK 25 and nothing else: use the Gradle wrapper, not a global `gradle`.

## Make a change

1. Branch from `main`.
2. Make the change, with a test. A change to what generated records do usually belongs in the
   [compatibility suite](./docs/compatibility-suite.md).
3. Run `./gradlew spotlessApply`, then `./gradlew build`.
4. Open a pull request. Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/)
   (`fix(runtime): …`), with a `!` for a change that breaks users.

Ask in an issue first if the change is large. [STRATEGY.md](./STRATEGY.md) says what recordbuf is for and what it
leaves out, and [CONCEPTS.md](./CONCEPTS.md) explains the project's words.

## Build and test

`./gradlew build` compiles and tests everything, the samples and both build plugins included, and runs every gate. The
gates also cover the generated code of the fixtures:

- **Spotless + Google Java Format.** `./gradlew spotlessApply` fixes the formatting.
- **Checkstyle.** A curated, non-formatting rule set.
- **Error Prone + NullAway.** NullAway runs at error severity on `@NullMarked` packages.
- **`-Werror`.** Every javac warning, including deprecation, fails the build.
- **Coverage.** The minimums do not go down; see [the coverage gate](./docs/compatibility-suite.md#coverage-gate).
- **Public API.** `./gradlew apiCheck` compares the libraries with the last release. A removed or changed member breaks
  libraries whose records an earlier release generated, so keep the old one. An intended break goes in
  `config/api/accepted-breaks.txt` with its reason.

Generation is cached. Changing the generator re-runs fixture generation automatically, because the generator
jar is an input of the plugin's generate task. Use `--rerun-tasks` only to bypass the cache. To see the
plugin's debug logs, set `-Dorg.slf4j.simpleLogger.defaultLogLevel=debug` (they go to stderr only).

### Run the generator from source

```bash
./gradlew :recordbuf-generator:installDist

# Add options/src/main/proto to -I if your .proto imports recordbuf_options.proto.
protoc --plugin=protoc-gen-recordbuf="$PWD/generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf" \
       -I options/src/main/proto -I path/to/protos \
       --recordbuf_out=src/main/java \
       path/to/protos/your.proto
```

Use the launcher under `generator/build/install/protoc-gen-recordbuf/bin/`. `installDist` also writes a staging script to `generator/build/scripts/`, but that one cannot find its `lib/` when run in place. `./gradlew :recordbuf-generator:shadowJar` builds the executable jar, `generator/build/libs/recordbuf-generator-<version>-all.jar`.

The fixtures and benchmarks generate through the recordbuf Gradle plugin built from this repository ([`gradle-plugin/`](./gradle-plugin), an included build), so no build here needs a release. For a project outside this repository use the released artifacts, as the [build setup](https://bijnagte.github.io/recordbuf/setup/) pages show.

### Samples

There are four pet store samples under [`samples/`](./samples): [Spring Boot](./samples/petstore/README.md), [Netflix DGS](./samples/petstore-dgs/README.md), [Micronaut](./samples/petstore-micronaut/README.md) and [Quarkus](./samples/petstore-quarkus/README.md). Spring, DGS and Micronaut are standalone Kotlin DSL builds that apply the recordbuf Gradle plugin and include this repository. Quarkus is a standalone Maven build (with its own `mvnw`) that applies the recordbuf Maven plugin, which it resolves, with the recordbuf libraries, from your local Maven repository, where the root build installs them first. `./gradlew build` runs them all (one `<name>Sample` task each, such as `petstoreSample`). They share one proto and one black-box [scenario suite](./samples/scenarios/README.md); the [site guide](https://bijnagte.github.io/recordbuf/guides/petstore/) compares them.

### Other library versions

`./gradlew compatTest -Pcompat=<versions>` runs the library tests and the direct and native fixture suites on other versions of
protobuf-java, Avro, grpc-java or any other library, with no change to the repository. `-Pcompat=oldest` uses the oldest
supported ones (`oldest-*` in `gradle/libs.versions.toml`); CI runs that on every change. The `compat` workflow does the
same from the Actions tab with versions you type in, and every week with the newest releases. The syntax, including
replacing an artifact with a repackaged one, is in the
[docs](https://bijnagte.github.io/recordbuf/modules/#library-versions).

### Docs site

The docs are a Zensical site in [`site/`](./site/README.md), published to GitHub Pages from `main`. The code on its pages is
copied from the pet store sample, and a test of that sample fails when a copy is out of date.

## How it works

The diagram shows one `protoc` invocation, from request to generated files.

```mermaid
flowchart TB
  P["protoc"]
  M["Main<br/>reads CodeGeneratorRequest from stdin"]
  L["FileTable + ModelLoader<br/>load all files into model records"]
  T["types package<br/>Java types and WKT mapping"]
  W["core package<br/>record, enum, codec, interop mappings"]
  B["format packages<br/>avro, graphql, grpc, jsonschema"]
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

## Project layout

Fifteen co-versioned subprojects (`io.github.bijnagte.recordbuf:<version>`) live in role-named directories under the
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
| `fixtures-direct/`, `fixtures-native/`, `fixtures-both/` | `:recordbuf-fixtures-*` | The [compatibility suite](./docs/compatibility-suite.md): the shared protos, cases and goldens in `fixtures/`, run once per way to generate. Not published. |
| `gradle-plugin/` | included build, not a subproject | The `io.github.bijnagte.recordbuf` Gradle plugin (`bijnagte.recordbuf.gradle`): the `recordbuf` extension, the per-source-set generate task and the worker that runs the generator in a Java 25 process. It runs in Gradle's JVM, so it targets Java 17, the one exception to the Java 25 rule, and carries its own Spotless, Checkstyle, Error Prone and `-Werror` gates. Check it with `./gradlew -p gradle-plugin check`; `gradle-plugin/smoke` is an adopter-style build that applies it (`./gradlew -p gradle-plugin/smoke check`). |
| `maven-plugin/` | standalone Maven build, not a subproject | The `recordbuf-maven-plugin` (`bijnagte.recordbuf.maven`): the `generate` and `generate-test` goals, which resolve `protoc` and the generator and run the generator on a forked JVM through its embedded entry point. It runs in Maven's JVM, so it targets Java 17, and carries its own Spotless, Checkstyle, Error Prone and `-Werror` gates. Check it with `cd maven-plugin && ./mvnw verify` (unit tests, and functional tests that run the real plugin against a stub generator); the root `check` runs it as `mavenPluginBuild`. |

`samples/` holds the four pet store samples (Quarkus built with Maven, the others with Gradle), standalone builds outside this table's subprojects. `site/` is the Zensical source of the docs site, also outside the Gradle build.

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

## Releasing

For maintainers: [RELEASING.md](./RELEASING.md).
