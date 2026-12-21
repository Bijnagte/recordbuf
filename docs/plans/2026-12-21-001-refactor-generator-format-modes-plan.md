---
title: Generator Format Modes - Plan
type: refactor
date: 2026-12-21
topic: generator-format-modes
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Generator Format Modes - Plan

## Goal Capsule

- **Objective:** Give the generator one run-wide mode per format — `proto_mode` (`direct` / `native` / `both`) and `avro_mode` (`direct` / `native`) — with the same names and values on every surface, and remove the per-message `recordbuf.protobuf_java` option and the `avro_native` / `protobufJava` settings outright.
- **Product authority:** the repository owner. This is a pre-1.0 breaking change with no deprecation period.
- **Open blockers:** none.
- **Stop conditions:** each of these stops the work and is surfaced, not worked around.
  - Changing the content of an existing golden.
  - Lowering any JaCoCo minimum.
  - Leaving a gap-ledger or conformance-manifest row without coverage.
  - A direct-mode wire-output change for any existing golden.
- **Product Contract preservation:** unchanged. Planning enriched this file in place; no R-ID, AE, or scope text was altered.

---

## Product Contract

### Summary

Proto and Avro each get a run-wide mode, set the same way on every surface: `proto_mode` with three values (`direct`, `native`, `both`) and `avro_mode` with two (`direct`, `native`), both defaulting to `direct`. `direct` emits only the recordbuf codec (proto) or Avro wrappers (Avro); `native` emits the format library's own classes plus an adapter and no direct code; `both` emits everything. The per-message interop opt-in and the old boolean switches are removed, and seeing one is an error that names its replacement.

### Problem Frame

Proto and Avro switch modes inconsistently today. Avro has a run-wide, exclusive switch: the wrapper writes straight to Avro's encoder by default, and `avro_native` opts into SpecificCompiler classes plus converters. Proto works differently: the recordbuf codec is always generated, and protobuf-java interop is a per-message opt-in (`recordbuf.protobuf_java`) that adds a nested `Interop` adapter alongside the codec. The Gradle plugin mirrors this split with a boolean `avroNative` and a separate `protobufJava` setting, and the CLI with `--avro-native`.

The split makes the mode a property of individual messages rather than of the run. Two adopters generating the same protos with different per-message opt-ins get different wire-path behavior, and the configuration cannot be reasoned about as one decision. The merged fixture split already showed the cleaner shape: direct and native as whole-run modes over a shared tree. This plan applies that shape to the generator's configuration.

### Key Decisions

- **Proto gets three modes; Avro gets two.** `both` (codec plus protobuf-java classes plus adapter) exists only for proto. Avro has no `both`: wrappers and SpecificCompiler classes collide, so the two Avro shapes are mutually exclusive by construction.
- **The mode is run-wide and decides everything.** No per-message or per-file override exists. A run is generated entirely in one proto mode and one Avro mode.
- **The settings are independent.** `proto_mode` and `avro_mode` are set separately and mixed combinations are legal. The tested matrix covers each format's modes and `both`; it does not promise every cross-format combination.
- **`direct` is the default for both formats.** Smallest output, no protobuf-java dependency. Interop is an explicit opt-in.
- **`package_suffix` is honored in every proto mode when set.** Setting it in `direct` moves the records now, so switching a run to `both` or `native` later does not change any record import. When unset, a default suffix applies whenever protobuf-java classes are emitted (`both` and `native`); `direct` needs none.
- **gRPC marshals through the codec in `both`.** `both` is "direct plus an interop surface", not a second wire path. The adapter is for interop, not the wire.
- **Old settings are hard errors.** `avro_native`, `protobufJava`, and a per-message `recordbuf.protobuf_java` are rejected at generation time, with an error naming the replacement. They are never silently honored or mapped.

### Requirements

**Modes**

- R1. `proto_mode` takes `direct`, `native`, or `both`, and `avro_mode` takes `direct` or `native`, on every surface that configures a run today: plugin parameter, CLI flag, Gradle extension property, and Maven plugin property, with the same names and values on each surface.
- R2. Both modes default to `direct` when unset.
- R3. Proto `direct` generates the records and the recordbuf codec, with no protobuf-java classes and no adapter.
- R4. Proto `native` generates the records, the protobuf-java classes, and an adapter between them, with no recordbuf codec. Encode and decode go through protobuf-java.
- R5. Proto `both` generates the records, the recordbuf codec, the protobuf-java classes, and the adapter.
- R6. Avro `direct` is today's wrapper and Avro `native` is today's SpecificCompiler classes plus converters. Behavior and wire output stay the same; only the switch is renamed.
- R7. The proto and Avro adapters share one naming and API convention, so moving from one format's native mode to the other's feels the same.
- R8. Every bridge works in either mode of either format. gRPC marshalling and native-image metadata follow the proto mode; GraphQL, JSON Schema, and the Jackson surface do not depend on the mode.
- R9. In `both`, gRPC marshalling uses the recordbuf codec.

**Package naming**

- R10. `package_suffix` sets the records' package in every proto mode when set.
- R11. When `package_suffix` is unset and protobuf-java classes are emitted (`both` or `native`), a default suffix applies so records and reference classes never clash.
- R12. When `package_suffix` is unset in `direct`, records keep their natural package.

**Breaking removals**

- R13. The per-message `recordbuf.protobuf_java` option is removed. Seeing it in a `.proto` file is a generation error naming `proto_mode`.
- R14. The `avro_native` / `avroNative` switch is removed. Seeing it is a generation error naming `avro_mode`.
- R15. The Gradle `protobufJava` setting (and its Maven counterpart) is removed. Seeing it is a generation error naming `proto_mode`.
- R16. The mode cannot be set from inside a `.proto` file. Only run-level settings exist.

**Documentation**

- R17. The adopter docs site, README, `CONCEPTS.md`, and `AGENTS.md` describe the three proto modes and the two Avro modes, and list each removal with its replacement.

### Acceptance Examples

- AE1. A run with no mode settings generates only records and codecs (proto `direct`) and Avro wrappers (Avro `direct`).
  - **Covers R1, R2, R3, R6.**
- AE2. A run with `proto_mode=both` and no `package_suffix` generates records under a default suffix plus protobuf-java classes under their standard names, and gRPC stubs marshal through the codec.
  - **Covers R5, R9, R11.**
- AE3. A run with `proto_mode=native` generates no recordbuf codec; encode and decode go through protobuf-java.
  - **Covers R4.**
- AE4. A run with `package_suffix=.rec` in `direct` and the same suffix in `both` produces identical record package names in both runs.
  - **Covers R10, R12.**
- AE5. A run that sets `avro_native`, `protobufJava`, or a per-message `recordbuf.protobuf_java` fails generation with an error naming the replacement setting.
  - **Covers R13, R14, R15.**

### Scope Boundaries

- Generation internals: what each mode emits per construct, adapter naming and API details, and the internal switch structure are planning decisions, not requirements.
- Verification: which modes must be golden-tested, whether `both` needs its own fixture module, and how codec-versus-adapter agreement is proven are planning decisions.
- Test-module and all-cases consolidation: the direct/native fixture split already landed; schema consolidation from the earlier direct/native plan is separate work.
- Proto3 JSON and conformance coverage per mode follow from the modes' existing behavior and are not re-decided here.

### Sources / Research

- `docs/plans/2026-12-14-002-refactor-direct-native-format-modes-plan.md` on branch `refactor/direct-native-format-modes` — the earlier plan this reshapes; its exclusive `direct | native` proto mode becomes `direct | native | both` here.
- `docs/plans/2026-12-20-001-refactor-test-module-split-plan.md` — the merged fixture split this builds on.
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoOptions.java` — the per-message `protobuf_java` option being removed.
- `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GeneratorOptions.java` — the current `--avro-native` flag.
- `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/GeneratorSettings.java` — the current `avroNative` and `protobufJava` settings.
- `docs/solutions/design-patterns/all-shapes-avro-structural-twin.md` — Avro wrapper vs native precedent; both modes claim the same `<Name>Avro` names, so the mode stays run-wide.
- `docs/solutions/design-patterns/proto-codegen-wire-compat-interop-harness.md` — the dual-generation oracle (natural package + `package_suffix=.rec`, `pb.hex` goldens) that `both` must keep passing.
- `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md` and `docs/solutions/design-patterns/json-schema-bridge-design.md` — the fail-loud convention for unknown parameter keys that the old-setting errors extend.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **Modes are enum-valued parameters, not `Feature` booleans.** `Feature` is on/off with optional per-file options; modes are multi-valued and run-wide only (R16). Parse `proto_mode` and `avro_mode` in `PluginParameters` into small enums, resolved once per run and carried on `BridgeContext`/`GenerationRun`, following the request-wide index precedent (`GraphQlInputs`, `IdentityCases`). `Feature.AVRO_NATIVE` is deleted; the `avro` bridge enable stays a `Feature`.
- KTD2. **Old keys fail in `requireKnownParameters`, with replacement pointers.** Unknown keys already fail the run (`CodeGenerator.requireKnownParameters`); special-case `avro_native` (and `avroNative`) so the message names `avro_mode`, and `protobufJava`/`protobuf_java` parameter forms so it names `proto_mode`. A plain unknown key keeps the current message. The per-message `recordbuf.protobuf_java` option fails during model building instead, where the file and message are known (R13).
- KTD3. **The interop gate moves from the model to the mode.** `Message.protobufJava()` is deleted; `RecordSourceMapping` emits the `Interop` adapter when the run's proto mode is `native` or `both`, and the codec when it is `direct` or `both`. `InteropSourceMapping` itself is unchanged in shape — it still builds one adapter per message — only its trigger changes. `native` also needs a codec-free record shell: `RecordSourceMapping` gains a shell-only emission path (no nested `Codec`, no `fromBytes`/`toByteArray`, no `ProtobufMessage` delegation) used by `native`, with the codec path retained for `direct`/`both` including nested-message recursion. The adapter's protobuf-java target package is the file's unsuffixed `java_package`, derived via `FileTable` (no per-message package value survives).
- KTD4. **Default suffix is `rec`.** When `package_suffix` is unset and the proto mode is `native` or `both`, the effective suffix is `rec`, matching the convention the fixtures already use; an explicit suffix always wins in every mode (R10–R12).
- KTD5. **`--protobuf-java-out` is a location, not a toggle.** The mode alone decides whether protobuf-java classes are generated (R3–R5). The Gradle and Maven plugins always pass their `protobuf-java` output directory when the mode is not `direct`; the CLI flag remains as an override and defaults to the main output directory, so the protoc-plugin path (one output) also works.
- KTD6. **gRPC follows the mode.** `GrpcBridge` marshals through the recordbuf codec in `direct` and `both`, and through protobuf-java marshallers in `native` (R8, R9).
- KTD7. **Avro mode replaces the flag, nothing else.** `avro_mode` selects wrapper (`direct`) or SpecificCompiler + converter (`native`) exactly as `avro_native=off/on` did today (R6); the `.avsc` output, `AvroRegistry`, and converter shapes are untouched.
- KTD8. **`both` gets its own fixture module.** `fixtures-both` mirrors `fixtures-direct` and `fixtures-native`: same shared golden framework, its own goldens seeded fresh (adding goldens is allowed; changing existing ones is not), and its own JaCoCo gate measured at the levels the module's own tests produce.

### High-Level Technical Design

```mermaid
flowchart TB
  subgraph surfaces["Surfaces (one name, one set of values)"]
    PP["plugin parameter: proto_mode / avro_mode"]
    CLI["CLI: --proto-mode / --avro-mode"]
    GP["Gradle: protoMode / avroMode"]
    MP["Maven: protoMode / avroMode"]
  end
  surfaces --> PARSE["PluginParameters: parse enums, reject old keys"]
  PARSE --> RUN["GenerationRun: run-wide mode state"]
  RUN --> EMIT{"proto_mode"}
  EMIT -->|direct| D1["records + codec"]
  EMIT -->|native| N1["records + protobuf-java classes + adapter"]
  EMIT -->|both| B1["records + codec + protobuf-java classes + adapter"]
  RUN --> AEMIT{"avro_mode"}
  AEMIT -->|direct| A1["Avro wrappers"]
  AEMIT -->|native| A2["SpecificCompiler classes + converters"]
  RUN --> GRPC["GrpcBridge: codec in direct/both, protobuf-java in native"]
```

### Assumptions

- The `recordbuf_options.proto` `protobuf_java` extension (tag 50002) is removed from the published options proto; consumers still shipping it get the model-build error, not a silent ignore. No other extension tag is freed or reused by this change.
- `fixtures-both` goldens are seeded from the new module's own generation and reviewed before commit, per the existing seeder rule (missing goldens only, human review for Jackson goldens).

### Sequencing

1. Core mode plumbing and emission gating (U1–U3) — the generator must accept the new parameters and reject the old ones before any surface changes.
2. CLI, then Gradle and Maven plugins (U4–U6) — each surface maps its property to the same parameter string.
3. Fixtures and benchmarks migration (U7) — the safety net moves onto the new modes.
4. Documentation (U8) — last, once the behavior is verified.

---

## Implementation Units

### U1. Mode model and parameter plumbing in the generator core

- **Goal:** `proto_mode` and `avro_mode` parse into run-wide enums in `PluginParameters`, old keys fail with replacement pointers, and `Feature.AVRO_NATIVE` is gone.
- **Requirements:** R1, R2, R13 (parameter side), R14, R16.
- **Dependencies:** none.
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/PluginParameters.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/Feature.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/CodeGenerator.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/BridgeContext.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/GenerationRun.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/bridge/PluginParametersTest.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/FeatureToggleTest.java`
- **Approach:** Add `ProtoMode` (`DIRECT`, `NATIVE`, `BOTH`) and `AvroMode` (`DIRECT`, `NATIVE`) enums with a `parse` that rejects unknown values naming the allowed set. `PluginParameters` gains `protoMode()` and `avroMode()` defaulting to `DIRECT`; both keys join `KNOWN_KEYS`. `requireKnownParameters` special-cases the retired keys (`avro_native`, `avroNative`, `protobufJava`, `protobuf_java`) with messages naming `avro_mode` or `proto_mode`. Delete `Feature.AVRO_NATIVE` and its `fileOption` arm; the mode accessors live on `BridgeContext` and `GenerationRun` so bridges read one run-wide value.
- **Test scenarios:**
  - `proto_mode=both` and `avro_mode=native` parse; absent keys default to `direct` (Covers AE1).
  - `proto_mode=sideways` fails naming the allowed values; `avro_mode=both` fails (Avro has no `both`).
  - `avro_native=on` fails with a message naming `avro_mode`; `protobufJava=true` fails naming `proto_mode`.
  - A still-unknown key (`zzz=1`) keeps the existing unknown-parameter message.
- **Verification:** `:recordbuf-generator:test` green; `FeatureToggleTest` and `PluginParametersTest` updated with no `AVRO_NATIVE` references remaining.

### U2. Proto emission gating: codec, adapter, default suffix

- **Goal:** `RecordSourceMapping` emits codec and/or `Interop` adapter from the run-wide mode, `Message.protobufJava()` is deleted, and the default `rec` suffix applies in `native`/`both`.
- **Requirements:** R3, R4, R5, R9 (emission side), R10, R11, R12, R13.
- **Dependencies:** U1.
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/core/RecordSourceMapping.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/core/InteropSourceMapping.java` (trigger only)
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/Message.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoOptions.java` (or its replacement)
  - `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/FileTable.java` (suffix resolution, if that is where it lives)
  - `generator/src/test/java/bijnagte/recordbuf/plugin/core/InteropSourceMappingTest.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/core/JavaTypeRecordSurfaceTest.java`
  - `options/src/main/proto/recordbuf_options.proto` (drop the `protobuf_java` extension)
- **Approach:** Replace the `m.protobufJava() != null` gate with the mode: adapter when `native`/`both`, codec when `direct`/`both`, neither duplicated. `native` uses a new codec-free shell path in `RecordSourceMapping` (record + builders + Jackson surface only; nested messages recurse through the same shell path), while `direct`/`both` keep the `toSourceWithCodec` path. The adapter's protobuf-java target package is the file's unsuffixed `java_package` via `FileTable`. A message option that sets `recordbuf.protobuf_java` fails at model build, naming the file, message, and `proto_mode`. Effective suffix resolution: explicit `package_suffix` always wins; unset plus `native`/`both` yields `rec`; unset plus `direct` yields empty. `InteropSourceMapping` keeps its per-message shape; only its call site changes.
- **Test scenarios:**
  - `direct` emits codec, no adapter, natural package when suffix unset (Covers AE1).
  - `native` emits adapter, no codec, records under `.rec` by default (Covers AE3).
  - `both` emits codec and adapter; explicit `package_suffix=.x` in both runs yields identical record packages (Covers AE2, AE4).
  - A proto setting `recordbuf.protobuf_java` fails generation naming `proto_mode` (Covers AE5).
- **Verification:** Generated-source diff for a `direct` run over protos with no `recordbuf.protobuf_java` option and no `package_suffix` is byte-identical to before this unit (characterization proof per the codegen-source-AST learning); suffixed `direct` runs and previously opted-in messages show only the expected record-move and adapter-removal diffs, reviewed by hand. `:recordbuf-generator:test` green.

### U2a. gRPC follows the proto mode

- **Goal:** `GrpcBridge` marshals through the recordbuf codec in `direct` and `both`, and through protobuf-java marshallers in `native` (KTD6).
- **Requirements:** R8, R9.
- **Dependencies:** U2.
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/grpc/GrpcBridge.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/grpc/GrpcServiceSourceMapping.java`
  - `grpc/src/main/java/bijnagte/recordbuf/grpc/RecordbufGrpc.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/grpc/` (bridge/service-mapping tests)
- **Approach:** In `native`, generated marshallers encode via `Interop.to` and decode via protobuf-java parsing plus `Interop.from`, reusing the existing WKT arms; in `direct`/`both` they keep the codec path. The mode is read from the run-wide state set by U1; no per-service option is introduced.
- **Test scenarios:**
  - `native` generates marshallers that round-trip through protobuf-java + adapter and reference no codec.
  - `direct` and `both` generate codec marshallers as today (characterization diff empty for `both` with explicit suffix).
- **Verification:** `:recordbuf-generator:test --tests '*grpc*'` green; `fixtures-both` gRPC scenarios pass in U7.
### U3. Avro emission gating on `avro_mode`

- **Goal:** The Avro bridge selects wrapper vs SpecificCompiler + converter from `avro_mode` instead of the `avro_native` flag.
- **Requirements:** R6, R8.
- **Dependencies:** U1.
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroBridge.java` (and its mode-reading call sites)
  - `generator/src/test/java/bijnagte/recordbuf/plugin/avro/AvroBridgeTest.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/avro/WrapperHarness.java`
- **Approach:** Read `avro_mode` from `BridgeContext` wherever `Feature.AVRO_NATIVE` was consulted; `direct` keeps the wrapper path, `native` keeps the SpecificCompiler path. No change to `.avsc`, `AvroRegistry`, or converter shapes (KTD7).
- **Test scenarios:**
  - `avro_mode=direct` generates wrappers and no converter; `avro_mode=native` generates the SpecificCompiler triple and no wrapper.
  - Absent `avro_mode` behaves as `direct`.
  - Generated wrapper and converter output are byte-identical to the `avro_native=off/on` runs they replace.
- **Verification:** `:recordbuf-generator:test --tests '*avro*'` green; generated-source diff against the pre-change `avro_native` runs is empty.

### U4. CLI flags: `--proto-mode` and `--avro-mode`

- **Goal:** The CLI exposes the two modes with the same names and values as the plugin parameters, and `--protobuf-java-out` becomes a pure location.
- **Requirements:** R1, R5, R13–R15 (CLI side).
- **Dependencies:** U1, U2.
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GeneratorOptions.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GenerateCommand.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/cli/GeneratorOptionsTest.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/cli/GenerateCommandTest.java`
- **Approach:** Replace the `--avro-native` tri-state flag with `--proto-mode` and `--avro-mode` enum flags that serialize to `proto_mode=` / `avro_mode=` in `toParameter()`. When `--protobuf-java-out` is absent, `GenerateCommand` derives the protobuf-java output from the parsed proto mode: `native`/`both` write reference classes into the main output directory, `direct` writes none; an explicit `--protobuf-java-out` overrides the location. `verify` inherits the same parsing.
- **Test scenarios:**
  - `--proto-mode both` serializes to `proto_mode=both`; `--avro-mode native` to `avro_mode=native`; omitted flags serialize nothing (generator default applies).
  - `--avro-native` is rejected as an unknown flag.
  - `generate` with `proto_mode=native` and no `--protobuf-java-out` writes reference classes into the main output directory.
  - `generate` with `proto_mode=direct` and no `--protobuf-java-out` writes no reference classes.
- **Verification:** `:recordbuf-generator:test --tests '*cli*'` green; `CliParityTest` in fixtures still passes after U7.

### U5. Gradle plugin: `protoMode` / `avroMode` properties

- **Goal:** The Gradle extension exposes `protoMode` and `avroMode`, derives the protobuf-java output directory from the mode, and drops `avroNative` and `protobufJava`.
- **Requirements:** R1, R15 (Gradle side).
- **Dependencies:** U4.
- **Files:**
  - `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/GeneratorSettings.java`
  - `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/RecordbufPlugin.java`
  - `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/GenerateAction.java`
  - `gradle-plugin/src/test/java/bijnagte/recordbuf/gradle/RecordbufPluginTest.java`
  - `gradle-plugin/src/functionalTest/java/bijnagte/recordbuf/gradle/RecordbufPluginFunctionalTest.java`
  - `gradle-plugin/smoke/build.gradle.kts`
- **Approach:** Replace `Property<Boolean> getAvroNative()` and `getProtobufJava()` with `Property<String> getProtoMode()` / `getAvroMode()` mapped to `--proto-mode` / `--avro-mode`. The `protobuf-java` output directory is wired when the effective mode (source-set value falling back to project-wide) is not `direct`; `GenerateAction` passes the directory as a location only. The extension validates retired property names (`avroNative`, `protobufJava`) at configuration and fails naming the replacement (`avroMode` / `protoMode`), rather than relying on Gradle's generic unknown-property error.
- **Test scenarios:**
  - `protoMode = "both"` generates records, codec, and protobuf-java classes into the `protobuf-java` directory.
  - `protoMode = "direct"` generates no protobuf-java output directory.
  - `avroMode = "native"` generates converters and no wrappers; unset generates wrappers.
  - An invalid mode value fails the build naming the allowed values.
  - Setting `avroNative` or `protobufJava` in a build script fails at configuration naming `avroMode` / `protoMode`.
- **Verification:** `./gradlew -p gradle-plugin check` and `./gradlew -p gradle-plugin/smoke check` green.

### U6. Maven plugin: `protoMode` / `avroMode` parameters

- **Goal:** The Maven plugin mirrors the Gradle surface: `protoMode` and `avroMode` parameters, no `avroNative` / `protobufJava`, mode-driven protobuf-java output directory.
- **Requirements:** R1, R15 (Maven side).
- **Dependencies:** U4.
- **Files:**
  - `maven-plugin/src/main/java/bijnagte/recordbuf/maven/GeneratorSettings.java`
  - `maven-plugin/src/main/java/bijnagte/recordbuf/maven/AbstractGenerateMojo.java` (parameter declarations and validation)
  - `maven-plugin/src/main/java/bijnagte/recordbuf/maven/GeneratorLauncher.java` (CLI flag mapping)
  - `maven-plugin/src/main/java/bijnagte/recordbuf/maven/GenerateMojo.java` and `GenerateTestMojo.java` (output-directory registration only)
  - `maven-plugin/src/test/java/bijnagte/recordbuf/maven/` (settings/mojo unit tests)
  - `maven-plugin/src/functionalTest/` (functional tests)
- **Approach:** Mirror U5: typed `protoMode` / `avroMode` parameters in `AbstractGenerateMojo` with `recordbuf.protoMode` / `recordbuf.avroMode` user properties, mapped onto the CLI flags in `GeneratorLauncher`; the protobuf-java output directory is registered when the mode is not `direct`. Remove the old parameters from the Mojo descriptor and validate retired names (`avroNative`, `protobufJava`) explicitly so setting them fails naming `protoMode` / `avroMode` instead of a generic unknown-parameter error.
- **Test scenarios:**
  - A scratch project with `<protoMode>both</protoMode>` generates the full `both` set; `<avroMode>native</avroMode>` generates converters.
  - Setting the retired `avroNative` parameter fails the build.
  - Unset modes generate `direct` output only.
- **Verification:** `./gradlew mavenPluginBuild` green (unit + functional tests, gates).

### U7. Fixtures and benchmarks migrate onto the modes

- **Goal:** Every fixture module and benchmark generates through `proto_mode` / `avro_mode`; a new `fixtures-both` module proves `both`.
- **Requirements:** R3–R6, R9, AE1–AE4.
- **Dependencies:** U2, U2a, U3, U4, U5.
- **Files:**
  - `fixtures-direct/build.gradle.kts` (`protobufJava = true` → `protoMode = "both"`)
  - `fixtures-native/build.gradle.kts` (`avroNative = true` → `avroMode = "native"`, `protobufJava = true` → `protoMode = "native"`)
  - `fixtures-both/build.gradle.kts` (new; `protoMode = "both"`, `avroMode = "direct"`)
  - `settings.gradle.kts` (include `:recordbuf-fixtures-both`)
  - `benchmarks/build.gradle.kts`, `benchmarks-avro-native/build.gradle.kts` (`avroNative` → `avroMode`)
  - `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/` (shared framework, only if a mode-specific case needs a home)
- **Approach:** `fixtures-direct` becomes the `both` proof for proto (records + codec + reference + adapter, keeping its current interop tests honest); `fixtures-native` becomes `proto_mode=native` + `avro_mode=native`; the new `fixtures-both` runs the shared golden matrix under `proto_mode=both` with fresh goldens seeded by `:recordbuf-fixtures-both:seedGoldens` and reviewed. Both benchmark modules switch the setting name only. Strip `recordbuf.protobuf_java` from the shared protos (`fixtures/src/main/proto`, `benchmarks/src/main/proto`) — the option no longer exists — and update `ProtoOptions`/descriptor resolution and the structural tests that asserted per-message `Interop` to the run-wide modes. No existing golden content changes; `fixtures-both` goldens are new files.
- **Test scenarios:**
  - `fixtures-both` golden matrix passes in `both` mode, including gRPC marshalling through the codec (Covers AE2).
  - `fixtures-native` passes with `proto_mode=native` (no codec) and `avro_mode=native`.
  - `fixtures-direct` interop cases pass under `proto_mode=both`.
  - `seedGoldens` in `fixtures-both` writes missing goldens only and never overwrites.
- **Verification:** `./gradlew :recordbuf-fixtures-direct:check :recordbuf-fixtures-native:check :recordbuf-fixtures-both:check` green with JaCoCo gates at their current minimums (new module's gate measured from its own tests, per the fixture-split precedent).

### U8. Documentation: modes, defaults, removals

- **Goal:** Adopters can find the two modes, their defaults, and the removal list on every surface they read.
- **Requirements:** R17.
- **Dependencies:** U6, U7.
- **Files:**
  - `site/` pages for CLI, Gradle, and Maven setup and the format bridges
  - `README.md`
  - `CONCEPTS.md`
  - `AGENTS.md` (module descriptions naming `avroNative` / `protobufJava`)
- **Approach:** Document `proto_mode` and `avro_mode` with values and defaults on each surface, the `package_suffix` behavior per mode, and a removals table (`recordbuf.protobuf_java`, `avro_native` / `avroNative`, `protobufJava` → replacements). Re-run the verified setup recipes and tutorial against a locally built plugin if a recipe changes.
- **Test scenarios:** Test expectation: none — documentation only. Verified by the docs build (`docs.yml` path) and by grepping the site for retired names outside the removals table.
- **Verification:** Site builds; no page still presents `avro_native`, `avroNative`, `protobufJava`, or `recordbuf.protobuf_java` as a live setting.

---

## Verification Contract

| Gate | Command | Proves |
|---|---|---|
| Generator unit tests + gates | `./gradlew :recordbuf-generator:check` | U1–U4: parsing, errors, emission gating, CLI |
| Gradle plugin | `./gradlew -p gradle-plugin check` and `./gradlew -p gradle-plugin/smoke check` | U5 |
| Maven plugin | `./gradlew mavenPluginBuild` | U6 |
| Fixture modules | `./gradlew :recordbuf-fixtures-direct:check :recordbuf-fixtures-native:check :recordbuf-fixtures-both:check` | U7, goldens, JaCoCo gates |
| Full build | `./gradlew build` | Everything, including benchmarks compile and samples |
| Formatting | `./gradlew spotlessCheck` | Style gate on all touched Java |

## Definition of Done

- Every R-ID (R1–R17) is covered by at least one unit's test scenarios, and AE1–AE5 pass in the relevant fixture or generator tests.
- `./gradlew build` is green, including every JaCoCo gate at its current minimum (no gate lowered).
- No existing golden's content changed; `fixtures-both` goldens are new files, seeded missing-only and reviewed.
- `direct`-mode generated output is byte-identical to pre-change output for protos with no `recordbuf.protobuf_java` option and no `package_suffix`; suffixed `direct` runs move records as expected (characterization proof in U2).
- `avro_native`, `avroNative`, `protobufJava`, and `recordbuf.protobuf_java` are rejected with errors naming their replacements on every surface, and no page or build file presents them as live settings.
- Abandoned-attempt code is removed from the diff (no leftover dual switches, dead `Feature` arms, or commented-out old settings).

## Deferred / Open Questions

### From 2026-12-21 review

- **fixtures-direct to both changes test generation** — Implementation Unit 7 (P2, coherence, confidence 75)

  U7 re-points fixtures-direct from natural-package plus reference classes to protoMode both, so the test source set's generation changes in ways the unit does not pin down (project-wide vs per-source-set protoMode, and whether the test set keeps natural-package no-reference behavior).

- **R8 overpromises cross-format bridge coverage** — Product Contract — Key Decisions / Requirements (P1, scope-guardian, confidence 75)

  Implementers cannot tell whether R8 requires every bridge in every proto/Avro mode combination or only the combinations the tested matrix exercises; the Key Decisions section narrows the tested matrix while R8 states the broader guarantee.

- **Adapter convention requirement has no acceptance example** — Product Contract — Requirements / Acceptance Examples (P2, scope-guardian, confidence 50)

  R7 requires a shared naming and API convention for the proto and Avro adapters, but no acceptance example states what sameness means or how a reviewer would verify it.
