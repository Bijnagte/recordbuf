---
title: Avro Record Wrappers - Plan
type: feat
date: 2026-12-14
topic: avro-record-wrappers
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Avro Record Wrappers - Plan

## Goal Capsule

- **Objective:** By default, the Avro bridge generates its own specific-record wrapper around each recordbuf record instead of Avro `SpecificCompiler` classes plus converters. The wrapper is wire-identical to today's output and faster. The native classes remain available as an exclusive, run-wide opt-in mode, and a message whose graph crosses proto packages generates correctly in both modes.
- **Product authority:** the repository owner. The Product Contract outranks the Planning Contract; the Planning Contract outranks implementation convenience.
- **Open blockers:** none.
- **Stop conditions:** changing the content of an existing golden; lowering any JaCoCo minimum; changing the generated native-mode output for any graph that generates today (the cross-package fix may only add output where none was produced). Each one stops the run and is surfaced, not worked around.
- **Execution profile:** Deep, eight units. Units U1–U6 land with the built-in default still native; U7 flips the default to wrapper. Every unit leaves `./gradlew build` green.
- **Product Contract preservation:** changed: R10 — the mode is run-wide (plugin parameter, CLI flag, Gradle property) with no per-file option, because a file in each mode reaching the same message would emit two classes with one name (confirmed at plan time). R14 — the view fixtures keep the `view_far.proto` same-package arrangement, because moving it changes the namespace inside `Line`'s existing Avro goldens (a frozen-golden stop condition); new cross-package cases cover the gap instead.

---

## Product Contract

### Summary

By default, the Avro bridge emits a generated `XAvro` class per message. It extends Avro's `SpecificRecordBase`, wraps the recordbuf record, and writes it straight to Avro's encoder and reads it straight back through the custom-coder hooks. The wrapper keeps today's schema full names, so Kafka serdes and `SpecificData` find it by name and the frozen goldens pass byte for byte. The `SpecificCompiler` classes plus converters become an opt-in native mode, exclusive of the wrapper. New Avro JMH benchmarks prove the wrapper beats today's path.

### Problem Frame

Avro output today costs two copies. A record goes through a generated `XAvroConverter` into a `SpecificCompiler` class, and only then does Avro encode it; decoding reverses the chain. The specific classes are third-party code, so Error Prone, NullAway, checkstyle and coverage all exclude them, and generation depends on `avro-compiler` at build time.

The bridge also loses output without a word. A message whose fields reach a message in another proto package gets no specific record and no converter, and generation still reports success (`docs/known-findings.md`, "The Avro bridge skips a message whose fields reach another proto package"). The view fixtures work around it by keeping `view_far.proto` in `view.proto`'s package.

### Key Decisions

- **The wrapper is the class the schema names.** recordbuf owns the schema, so the schema's record full name points at the generated wrapper. Avro's `SpecificData` and Kafka serdes (Confluent/Apicurio with the specific reader) then load the wrapper with no extra configuration.
- **Wrapper names equal today's names.** Single-object encoding embeds the schema's CRC-64 fingerprint, and that fingerprint covers record full names. Keeping `<protoPackage>.<Name>Avro` keeps every `.avro.hex` and `.avro.json` golden valid unchanged.
- **Exclusive mode switch, not coexistence.** Both modes claim the same names from the same schema, so a run is generated in one mode: wrapper (default), native, or Avro off. One schema and one set of names give byte-identical wire output in both modes.
- **Custom coders carry the fast path.** The wrapper writes the record straight to the `Encoder` and reads straight into the record's builder from the `ResolvingDecoder`, with no intermediate record and no boxing through indexed `get`/`put`. Indexed `get`/`put` stay complete for Avro paths that use them.
- **Wrapper-only API.** Users wrap with `XAvro.of(record)` and unwrap with `.record()`, and the wrapper holds the bytes helpers. The generated record class gains nothing Avro-specific. Wrapper mode emits no converter.
- **Native mode keeps today's surface.** `SpecificCompiler` classes plus `XAvroConverter` stay as they are for users who want Avro's native classes.

```mermaid
flowchart TB
  R[recordbuf record] -->|"of(record)"| W[XAvro wrapper<br/>SpecificRecordBase]
  W -->|customEncode| E[Avro Encoder<br/>binary / JSON / single-object]
  D[Avro ResolvingDecoder] -->|customDecode| B[record builder]
  B -->|"record()"| R
  S[".avsc schema<br/>name = XAvro"] -.->|SpecificData / Kafka serde<br/>load by name| W
```

### Requirements

**Wrapper mode (default)**

- R1. For every message the Avro bridge covers today, wrapper mode generates one specific-record class with today's schema full name, and that class works with `SpecificDatumWriter`, `SpecificDatumReader`, `DataFileWriter`/`DataFileReader` and the Kafka Avro serdes.
- R2. Wrapper encode output is byte-identical to native mode for the same record, in Avro binary, single-object encoding and Avro JSON.
- R3. The wrapper decodes data written with a different but compatible writer schema, following Avro schema-resolution rules.
- R4. Users wrap and unwrap with `XAvro.of(record)` and `.record()`, and the wrapper offers single-object and encoder/decoder helpers equivalent to today's `toByteBuffer`/`fromByteBuffer`.
- R5. Wrapper mode generates no `SpecificCompiler` output, no converters, and does not run `avro-compiler` at generation time.
- R6. The generated wrapper code passes the same gates as other `.rec` output: Error Prone, NullAway, checkstyle, `-Werror` and coverage scope. It is not added to the third-party exclusion lists.
- R7. Every surface the bridge supports today is covered: logical types (with `avro_logical_types` on and off), unknown fields, oneofs, maps, enums, recursive messages, well-known types and the dynamic-WKT envelope.
- R8. Native-image metadata covers the wrapper classes, just as it covers the native twins today.

**Native mode (opt-in)**

- R9. A run can select native mode, which generates today's `SpecificCompiler` classes and converters unchanged.
- R10. The mode is selectable run-wide wherever Avro is configured for a run today: the plugin parameter, the CLI and the Gradle plugin extension. The per-file `(recordbuf.avro)` option keeps switching the bridge on or off. Off stays available.

**Cross-package graphs**

- R11. A message whose reachable graph crosses proto packages generates complete Avro output in both modes.
- R12. No Avro generation step swallows a failure. A graph that still cannot be mapped fails generation with a message that names the file and message.

**Verification**

- R13. The fixtures run the wrapper and native modes against the same `.avro.hex` and `.avro.json` goldens, with no golden content changed.
- R14. The fixtures include cross-package Avro cases with goldens: a oneof member from another package and a composite flattening a view declared in another package.
- R15. The JMH benchmarks add Avro encode and decode for `BenchmarkSmall` and `TestAllTypesProto3`, mirroring the protobuf benchmarks. Each measures three paths: wrapper, record → converter → native, and native classes encoded directly.

### Success Criteria

- On both benchmark messages, encode throughput beats the converter path and reaches at least `converter + 0.8 × (native − converter)`, i.e. it closes 80% or more of the gap to pure native Avro, and decode throughput is at least 1.25 × the converter path. The owner set the decode bar after U6 measured small-message decode closing 60% of the gap to native. The rest of that gap is Avro's mandatory `ResolvingDecoder` parser under `customDecode` and `String` creation, which native decode avoids by keeping `Utf8`. Results are recorded in `benchmarks/results/`.
- `./gradlew build` is green, with goldens untouched and coverage minimums unchanged.

### Scope Boundaries

- Changing Avro schema names, namespaces, schema shape or any golden.
- Avro-aware methods on the generated record (`toAvro()`/`fromAvro()`), and a converter-compatible shim in wrapper mode.
- Wrapper and native classes for the same file in one source set, and a per-file mode option.
- Renaming the unknown-field `I32` wire-type label (a separate finding).
- Sorting map entries on encode: both modes write a map in the record map's iteration order, as Avro does.

#### Deferred to Follow-Up Work

- Duplicate shared classes (`bijnagte.recordbuf.avro.wkt.*`, per-package shared records) when two separately generated modules both emit them. This predates the change and affects native mode equally.
- A runtime record-to-wrapper lookup for frameworks (for example a serde that accepts plain records).

### Dependencies / Assumptions

- Avro 1.12.2 (the catalog pin) exposes `SpecificRecordBase.hasCustomCoders`, `customEncode(Encoder)` and `customDecode(ResolvingDecoder)`; `SpecificDatumWriter.writeRecord` and `SpecificDatumReader.readRecord` call them when the model's `useCustomCoders()` is true. Confirmed from the 1.12.2 sources.
- The Kafka serdes resolve the record class's own `MODEL$`, so Kafka traffic takes the wrapper's custom-coder path. Confirmed from the current sources: Confluent's `AvroSchemaUtils.getDatumWriter` builds `new SpecificDatumWriter<>(schema, getSpecificDataForSchema(schema, …))`, and `getSpecificDataForSchema` returns `SpecificData.getForClass(clazz)` for a `SpecificRecordBase`; its deserializer uses the same lookup for `SpecificDatumReader(writer, reader, …)`. Apicurio's `DefaultAvroDatumProvider` uses `new SpecificDatumWriter<>(schema)` and `new SpecificDatumReader<>(writer, reader)`, which go through `SpecificData.getForSchema`. Older serde versions were not checked.

### Sources / Research

- `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroBridge.java`: `emitRoot`, the catch-all around `generateSpecifics`.
- `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroRegistry.java` (`Entry.namespace()` is the declaring file's proto package) and `AvroSchemaGenerator.java` (`document`, `oneofValueRecord`, `unknownFieldsEntryRecord`).
- Avro 1.12.2 sources: `SpecificData` (`getForClass` reads the class's `MODEL$`; `useCustomCoders` defaults to the `org.apache.avro.specific.use_custom_coders` system property, `false`), `SpecificDatumWriter.writeRecord`, `SpecificDatumReader.readRecord`, `SpecificCompiler.isCustomCodable` (false for any logical type or non-nulling union).
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/AvroBinaryFormat.java`, `AvroJsonFormat.java`, `AvroTypes.java`: today's golden adapters.
- `benchmarks/src/jmh/java/bijnagte/recordbuf/benchmarks/SmallMessageBenchmark.java`, `ConformanceBenchmark.java`.
- `docs/solutions/design-patterns/all-shapes-avro-structural-twin.md`, `docs/solutions/performance-issues/hotspot-huge-methods-in-generated-codecs.md`, `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`.
- Prior plans: `docs/plans/2026-11-05-001-feat-avro-bridge-plan.md`, `docs/plans/2026-11-17-012-feature-avro-structural-twin-plan.md`.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **The cross-package root cause is in the schema document.** A record in a foreign namespace refers to the shared unknown-field entry record as `"RecordbufUnknownField"`. Avro resolves an unqualified name against the enclosing namespace, so the reference becomes `identityfar.RecordbufUnknownField`, which is undefined. Parsing fails, and `AvroBridge` swallows the failure. Reproduced on `fixtures/.../identity/HolderAvroSchema.avsc`: adding an `identityfar.RecordbufUnknownField` copy makes the document parse and compile.
- KTD2. **Shared records are defined per namespace that uses them.** The unknown-field entry, the oneof-value wrapper and the dynamic-WKT envelope are defined once in every namespace whose records reference them, and a record always refers to its own namespace's copy. A single-namespace document is unchanged byte for byte, so no existing golden moves. A foreign record such as `identityfar.FarAvro` gets the same schema from every document that reaches it, which keeps its class's `SCHEMA$` independent of the root.
- KTD3. **One definition per Avro full name per request.** Every class is emitted once per request today (the first copy wins), so two documents that define one name differently would silently produce a class with only one of the schemas. The bridge now compares definitions across the request and fails loud, naming both files. The oneof-value union is computed per document, so this can bite in a new cross-package graph. A scan of every fixture `.avsc` found 222 names, each with one definition, so no existing graph fails.
- KTD4. **Wrapper mode emission mirrors native emission.** The wrapper bridge walks the same roots in the same order with the same dedupe, and takes each class's `SCHEMA$` from the same parsed document native mode would compile. Wrapper and native classes therefore carry identical schemas.
- KTD5. **The wrapper enables custom coders on its own model.** Each wrapper declares a `MODEL$` (`SpecificData`) with custom coders on and logical-type conversions registered to match native mode. `SpecificDatumWriter(Class|Schema)`, `SpecificDatumReader(Schema[, Schema])`, single-object coders and serdes built the same way then take the fast path with no global property. Code that uses Avro's default model takes indexed `get`/`put`, which must produce identical bytes.
- KTD6. **Indexed `get`/`put` speak Avro's base representation.** `get` returns what native mode's `get` would hand the writer after its conversions: nested wrappers for messages, carrier records for shared and pair records, `CharSequence`, `ByteBuffer`, boxed primitives, lists, maps. `put` accepts what a reader produces (`Utf8` or `String`, `GenericData.Array`, nested wrappers or `GenericData.Record`) and feeds the builder. Every reader-schema field is `put` on every read, so a reused instance is fully overwritten. This holds as long as the record is built lazily from the builder on `record()`.
- KTD7. **Carrier classes for the non-message named records.** The unknown-field entry, oneof value, dynamic envelope, map pair entries and the `bijnagte.recordbuf.avro.wkt` records (`Duration`, `Empty`) get small generated `SpecificRecordBase` classes. They exist for name lookup and the indexed path. The message wrapper's custom coders write their content inline and never allocate a carrier.
- KTD8. **Shared encode and decode helpers live in `:recordbuf-avro`.** Unknown-field arrays, the dynamic envelope, `Duration` (the floor pair: `toSeconds()` + `toNanosPart()`), timestamps and format fields are written and read by runtime helpers, and a runtime base class holds the wrapper's record and builder lifecycle. That keeps generated code small and puts the subtle conversions in one tested place. The existing `WktAvroBridge` and `UnknownFieldsAvro` stay for native mode.
- KTD9. **Wrapper encoding is schema-driven.** The emitter walks the parsed Avro `Schema` of each field beside its model `Field`. Union branch indices, null-first ordering and branch order therefore come from the schema itself, not from a second copy of the mapping rules. One coder strategy exists per field shape, mirroring `FieldCodecs` in `plugin.core`.
- KTD10. **Wide messages are chunked.** `customEncode`, both `customDecode` branches (in order, and with `readFieldOrderIfDiff`) and `get`/`put` split into parts past `CodecTraits.CHUNK_SLOTS` slots, as the protobuf codec does, so HotSpot compiles them for `TestAllTypesProto3`.
- KTD11. **The wrapper's schema constant is split when large.** The `SCHEMA$` JSON literal is split into concatenated pieces below the class-file constant limit, as `SpecificCompiler` does.
- KTD12. **The mode is a run-wide feature, `avro_native`.** It is a new `Feature` with no file option, following `NATIVE_IMAGE`: plugin parameter `avro_native=on|off`, CLI `--avro-native`, Gradle property `avroNative`. The built-in default is on (native) until U7 flips it to off (wrapper). `(recordbuf.avro)` keeps its on/off meaning.
- KTD13. **Wrapper null-marking is per class.** A wrapper lives in its proto package, which may also hold protobuf-java classes (it does in the fixtures). Each wrapper and carrier carries a class-level `@NullMarked` instead of a package-info, so NullAway scopes to the generated Avro classes only.
- KTD14. **Native mode is proven in its own module.** `:recordbuf-fixtures-avro-native` (`fixtures-avro-native/`, never published) generates the fixtures' main and test protos with the same settings except `avroNative = true`, compiles the golden framework and case sources from `fixtures` as shared source dirs (the `samples/scenarios` pattern), reads the goldens in place, and runs the golden matrix limited to the Avro formats, plus a few native-API tests. Each mode compiles against its own classes, so no runtime class shadowing is needed. Decided during U5 in place of a classpath-shadowed test task.
- KTD15. **Map order is a test concern.** Both modes write a map in the record map's iteration order. The golden adapters rebuild the record with every map in key order (reflectively, through record components and canonical constructors) before wrapping, so the wrapper's raw bytes are compared byte for byte.
- KTD16. **The benchmark baseline is a package-renamed copy.** A Gradle `Sync` task copies `benchmark_small.proto` and `benchmark_conformance.proto` with their `package` and `java_package` lines rewritten into a build directory. A native-mode source set generates from that copy. The raw binary datum (no single-object header) is identical, and the protos keep one source of truth.

### High-Level Technical Design

Generation in each mode, after U7:

```mermaid
flowchart TB
  F[ProtoFile + root message] --> REG[AvroRegistry<br/>names, namespaces]
  REG --> DOC[AvroSchemaGenerator.document<br/>shared records per namespace]
  DOC --> CHK{one definition<br/>per full name?}
  CHK -->|no| FAIL[fail generation<br/>name both files]
  CHK -->|yes| AVSC[.avsc per reachable message]
  CHK --> MODE{avro_native}
  MODE -->|off, default| WRAP[wrapper emitter<br/>XAvro + carriers]
  MODE -->|on| NAT[SpecificCompiler<br/>+ XAvroConverter]
  WRAP --> HINTS[native-image hints]
  NAT --> HINTS
```

The wrapper's two paths, both producing identical bytes:

```mermaid
flowchart TB
  W[XAvro wrapper] --> Q{model's useCustomCoders}
  Q -->|"true: wrapper MODEL$"| CE[customEncode / customDecode<br/>record fields straight to the coder<br/>runtime helpers for shared shapes]
  Q -->|"false: SpecificData.get(), GenericData"| GP[indexed get / put<br/>nested wrappers and carriers]
  CE --> BYTES[Avro binary or JSON]
  GP --> BYTES
```

Wrapper lifecycle (directional):

```mermaid
stateDiagram-v2
  [*] --> Holding: of(record)
  [*] --> Empty: no-arg constructor (Avro instantiates by name)
  Empty --> Building: customDecode or first put
  Empty --> Holding: record() builds the default record
  Building --> Building: put
  Building --> Holding: record() builds once
  Holding --> Building: put on a reused instance
  Holding --> [*]
```

The fixture runs that prove both modes:

```mermaid
flowchart TB
  P[main + test protos] --> G1[recordbuf main/test<br/>wrapper mode]
  P --> G2[fixtures-avro-native module<br/>native mode]
  G1 --> T1[test: golden matrix, all formats<br/>plus both wrapper coder paths]
  G2 --> T2[its tests: Avro golden formats<br/>and native-API tests]
  GOLD[(frozen goldens)] --> T1
  GOLD --> T2
```

### Sequencing

1. U1 (cross-package fix) and U2 (runtime helpers) are independent; land them first.
2. U3 (generator wrapper emitter and the `avro_native` feature, default still native) needs U1 and U2.
3. U4 (Gradle plugin property) needs U3's flag.
4. U5 (fixtures on the wrapper, native-mode fixtures module) needs U1, U3 and U4.
5. U6 (benchmarks) needs U3 and U4.
6. U7 (flip the default, migrate samples) needs U5 and U6; U8 (docs) needs U7.

### Risks

| Risk | Mitigation |
|---|---|
| A shape whose wrapper bytes differ from native slips through because no golden covers it | Byte-equality tests compare wrapper and native output on every golden case (U5), and generator tests enumerate every field shape (U3) |
| The indexed `get`/`put` path drifts from the custom-coder path | Every golden case runs through both paths (U5) |
| `JsonEncoder`/`JsonDecoder` behave differently under custom coders | The `.avro.json` goldens run through custom coders and through `get`/`put`; a failure surfaces in U5 before the default flips |
| Schema resolution under `customDecode` (defaults, promotions, union branch remapping) | Evolution tests with an older and a newer writer schema (U5) |
| Shared golden and case sources drift between the two fixture modules | Both modules compile the same source dirs from `fixtures`; nothing is copied |
| The flip breaks adopters' code that calls converters | Migration note in the docs and release notes (U8); `avroNative = true` restores today's output |

---

## Implementation Units

### U1. Cross-package Avro schemas and no swallowed failures

**Goal:** A graph that crosses proto packages generates a valid document and complete native output; no Avro generation failure is silent.

**Requirements:** R11, R12, R14

**Dependencies:** none

**Files:**
- `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroRegistry.java`
- `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroSchemaGenerator.java`
- `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroBridge.java`
- `generator/src/test/java/bijnagte/recordbuf/plugin/avro/AvroRegistryTest.java`, `AvroSchemaGeneratorTest.java`, `AvroBridgeTest.java`
- `fixtures/src/main/proto/` (new cross-package view case: a composite flattening a view from a new far-package file)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/...` golden case sources for `identity.Holder` and the new composite, `GoldenCaseRegistry`
- `fixtures/src/test/resources/golden/<family>/` (new goldens only, seeded)
- `docs/known-findings.md` (remove the cross-package finding)

**Approach:**
- The registry records which namespaces each shared record is used in. The document defines the unknown-field entry, oneof-value wrapper and dynamic envelope once per such namespace, and each record references its own namespace's copy (KTD2). Collision handling for the shared names applies per namespace.
- Replace the catch-all around `generateSpecifics` with a failure that names the file and root message (R12).
- Add the request-wide definition check (KTD3) in the bridge. It keys each named type by full name and compares canonical definitions across documents in the request.
- Add golden cases for `Holder` with its far member set, and for the new cross-package composite. Seed the missing goldens with `seedGoldens` (native output today) and review them.

**Execution note:** Start with a failing generator test that parses the `Holder` document with `AvroBridge.parseDocument`.

**Patterns to follow:** `AvroRegistry`'s existing collision prefixing; `docs/solutions/design-patterns/all-shapes-avro-structural-twin.md`.

**Test scenarios:**
- Happy path: the `Holder` document defines `RecordbufUnknownField` in both `bijnagte.recordbuf.fixture.identity` and `identityfar`, `FarAvro`'s `unknownFields` resolves to the `identityfar` copy, and the document parses.
- Happy path: a single-namespace document (`avrooneof.Sample`) is byte-identical to the one before the change.
- Happy path: `FarAvro`'s record schema is identical whether emitted from `Holder`'s document or `identity_far.proto`'s own.
- Edge case: a foreign namespace that needs the oneof-value wrapper gets its own copy with that namespace.
- Error path: two documents in one request that define the same full name differently fail generation, and the message names both files and the type.
- Error path: a `SpecificCompiler` failure now fails generation with the file and message named, rather than skipping output (forced through a test seam).
- Integration: the fixtures build generates `HolderAvro`, `FarAvro` and their converters, and the new golden cases pass in every applicable format.

**Verification:** fixtures generate Avro output for `Holder` and the new composite; every pre-existing golden still passes untouched; the known finding is gone.

### U2. Avro runtime support for wrappers

**Goal:** `:recordbuf-avro` provides the base class and the encode/decode helpers the generated wrappers call.

**Requirements:** R2, R3, R7

**Dependencies:** none

**Files:**
- `avro/src/main/java/bijnagte/recordbuf/avro/` (new wrapper base class and wire helpers; names settled in implementation)
- `avro/src/test/java/bijnagte/recordbuf/avro/` (tests for each helper)

**Approach:**
- The base class extends `SpecificRecordBase`. It holds the record (nullable until built) and a lazily created builder, reports `hasCustomCoders()` true, builds the record once on `record()`, and overrides `equals`/`hashCode` to delegate to the record. Subclasses supply the builder, the per-field code and `MODEL$`/`SCHEMA$`.
- Wire helpers write and read: the unknown-field array (the entry record's three fields in schema order), the dynamic-WKT envelope, `Duration` as the floor pair, timestamps (micros, and the record form when logical types are off), the WKT wrapper unions, and format fields through the format registry.
- Every reader takes a `ResolvingDecoder`, so promotions and defaults resolve through it.

**Patterns to follow:** `avro/.../wkt/WktAvroBridge.java`, `avro/.../UnknownFieldsAvro.java`, `runtime/.../Wire.java` for the helper style; the AGENTS.md note on the `Duration` floor pair.

**Test scenarios:**
- Happy path: each helper's output equals what Avro's `GenericDatumWriter` writes for the same value under the same schema fragment, in binary and JSON.
- Edge case: a negative sub-second `Duration` (-1.5 s) writes `{seconds: -2, nanos: 500000000}` and reads back as -1.5 s.
- Edge case: an empty unknown-field array, and unknown fields of every wire type, round-trip.
- Edge case: a timestamp at microsecond precision round-trips; a nanosecond remainder follows the existing `ExactMicros` contract.
- Error path: the base class's `record()` on a wrapper that was never populated returns the default record and does not throw.

**Verification:** `./gradlew :recordbuf-avro:check` green, with coverage of every helper.

### U3. Generator: the wrapper emitter and the `avro_native` feature

**Goal:** The generator emits wrappers and carriers when `avro_native` is off and today's output when it is on. The built-in default stays native for now.

**Requirements:** R1, R2, R4, R5, R6, R7, R8, R9, R10

**Dependencies:** U1, U2

**Files:**
- `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroBridge.java` (mode dispatch)
- `generator/src/main/java/bijnagte/recordbuf/plugin/avro/` (new: wrapper source mapping, carrier source mapping, per-shape coder strategies)
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/Feature.java` (`AVRO_NATIVE`, run-wide, no file option)
- `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GeneratorOptions.java` (`--avro-native`)
- `generator/src/main/java/bijnagte/recordbuf/plugin/core/CodecTraits.java` (`CHUNK_SLOTS` becomes public so both emitters share the threshold)
- `generator/build.gradle.kts` (`testImplementation(project(":recordbuf-avro"))` for the in-process wrapper compile)
- `generator/src/test/java/bijnagte/recordbuf/plugin/avro/` (new wrapper and carrier mapping tests; `AvroBridgeTest` mode tests)
- `generator/src/test/java/bijnagte/recordbuf/plugin/cli/` (flag test)

**Approach:**
- The mode dispatch sits after the document and definition checks, so both modes share U1's schema and failure behavior (KTD4).
- Per wrapper class: `SCHEMA$` (split when large, KTD11), `MODEL$` with custom coders on and native mode's conversions (KTD5), `getClassSchema`, a public no-arg constructor, `of(record)`, `record()`, `customEncode`/`customDecode` (with the `readFieldOrderIfDiff` branch), `get`/`put` (KTD6), and the single-object helpers (`getEncoder`, `getDecoder`, `createDecoder`, `toByteBuffer`, `fromByteBuffer`). Each class carries a class-level `@NullMarked` and Javadoc (KTD13).
- One coder strategy per field shape, driven by the parsed field `Schema` (KTD9): scalar (including bit-exact `uint64`), string, bytes, enum as string, message (nested wrapper or inline when cycle-closing nullable), WKT (primitive, nullable union, `Duration`/`Empty` record, logical types on and off), format fields, repeated, string-key map, pair-entry map, oneof union (message branches and the oneof-value wrapper), dynamic envelope, and unknown fields.
- Carriers (KTD7) emit as plain field-holding `SpecificRecordBase` classes.
- Chunk large bodies past `CodecTraits.CHUNK_SLOTS` (KTD10).
- Native-image hints list wrappers and carriers with constructors and the `MODEL$` field, initialized at run time (R8).
- All Java goes through the `J` facade with typed placeholders.

**Execution note:** Implement test-first against compiled output: each shape test generates a fixture message, compiles it in-process with the existing generator test compile harness, and compares wrapper bytes with Avro's own `GenericDatumWriter` output for the same schema.

**Patterns to follow:** `plugin/core/FieldCodecs.java` and `CodecTraits.java` (per-shape strategy, chunking); `AvroConverterSourceMapping` (value semantics per shape); `generator/src/test/java/bijnagte/recordbuf/plugin/core/RecordSourceMappingTest.java` (in-process compilation); `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`.

**Test scenarios:**
- Happy path: for each shape in R7, the compiled wrapper's `customEncode` bytes equal `GenericDatumWriter` bytes for an equivalent generic record, in binary and JSON.
- Happy path: decoding those bytes through `customDecode` returns a record equal to the original.
- Happy path: `get(i)` for every field index produces values `GenericDatumWriter` encodes to the same bytes, and a `GenericDatumReader` → `put` sequence rebuilds the record.
- Edge case: a recursive message with a nullable cycle-closing field at depth 3 encodes and decodes.
- Edge case: a message wider than `CHUNK_SLOTS` emits chunked parts, and every bytecode method stays under 8000 bytes (checked on the compiled class).
- Edge case: a schema literal past the constant limit is split, and `getClassSchema()` equals the parsed document's record schema.
- Edge case: `avro_logical_types` on and off emit the matching `MODEL$` conversions and coders.
- Error path: `put` with an index outside the schema throws `IndexOutOfBoundsException`.
- Integration: `avro_native=on` output for the fixture protos is identical to the pre-change output (diff of the generated trees before and after this unit).
- Integration: `avro_native=off` emits no converter and never invokes `SpecificCompiler`.
- Integration: `--avro-native` reaches `Feature.AVRO_NATIVE`, and the plugin parameter `avro_native=on|off` is parsed.

**Verification:** `./gradlew :recordbuf-generator:check` green at the existing coverage minimums; the generated-tree diff for native mode is empty.

### U4. Gradle plugin: `avroNative`

**Goal:** Builds select the mode through the recordbuf Gradle plugin.

**Requirements:** R10

**Dependencies:** U3

**Files:**
- `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/GeneratorSettings.java`, `RecordbufPlugin.java`
- `gradle-plugin/src/test/java/...` (unit and TestKit functional tests)

**Approach:** Add `avroNative` as a typed `Property<Boolean>` at extension and source-set level, passed as `--avro-native` like the other switches; unset passes nothing.

**Patterns to follow:** the existing `avro` and `avroLogicalTypes` properties.

**Test scenarios:**
- Happy path: `avroNative = true` passes `--avro-native=true`; a source-set value overrides the extension value.
- Edge case: unset passes no flag.
- Integration (TestKit): a build with `avroNative = true` generates `XAvroConverter`; with `false` it generates no converter.

**Verification:** `./gradlew -p gradle-plugin check` and `./gradlew -p gradle-plugin/smoke check` green.

### U5. Fixtures: wrappers against the goldens, native-mode fixtures module

**Goal:** The fixtures generate wrappers, pass every Avro golden through both wrapper paths, prove native mode against the same goldens, and gate the wrapper code.

**Requirements:** R1, R2, R3, R6, R13, R14

**Dependencies:** U1, U3, U4

**Files:**
- `fixtures/build.gradle` (`avroNative = false` for main and test; parity references pinned to `avro_native=off` until U7; Error Prone `excludedPaths`, JaCoCo class scope for the wrapper and carrier classes); root `build.gradle.kts` (checkstyle include for wrapper and carrier files); `settings.gradle.kts` and `fixtures-avro-native/` (the native-mode module)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/AvroTypes.java`, `AvroBinaryFormat.java`, `AvroJsonFormat.java` and their tests
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/` (ordered-map record helper; a variant run through the indexed path)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/avro/AvroInteropTest.java`, `AvroCanonicalFormTest.java`, and the other Avro tests that use converters (`avroenum`, `avrologicaltypes`, `avrosingular`, `validation`, `jackson`)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/avro/` (new: evolution and Avro-API integration tests)
- `AGENTS.md` (fixtures exclusions and gates)

**Approach:**
- The adapters resolve a record's Avro binding: the converter when one exists (native), otherwise the wrapper. Wrappers are indexed by record type from the generated native-image reflection metadata, which lists every wrapper, reading each wrapper's `of` parameter type.
- Before wrapping, the adapters rebuild the record with maps in key order (KTD15), matching `AvroTypes.compareKeys`.
- The binary and JSON formats run each case through custom coders (the wrapper's model) and, in a second registered variant, through `SpecificData.get()` with custom coders off. Both compare to the same golden.
- Add an equality test that encodes every Avro golden case's record with the wrapper and compares it with the golden bytes. That is R2's proof against native output, since the goldens are native output.
- The native-mode module (KTD14) compiles the golden framework and case sources from `fixtures`, generates the same protos with `avroNative = true`, and runs the Avro golden formats plus native-API tests.
- Migrate the converter-based tests to `XAvro.of`/`record()`; keep each test's assertion.
- Bring the wrapper and carrier classes into Error Prone, NullAway, checkstyle and JaCoCo scope; the native-mode outputs keep today's exclusions.

**Patterns to follow:** the existing golden adapters and `GoldenMatrix`; `parityReference` as the precedent for an extra fixtures source set.

**Test scenarios:**
- Happy path: every `.avro.hex` and `.avro.json` golden passes forward and reverse through the wrapper's custom coders.
- Happy path: every golden passes through the indexed path with `SpecificData.get()`.
- Happy path: `:recordbuf-fixtures-avro-native:check` passes every Avro golden with native classes.
- Integration: `DataFileWriter`/`DataFileReader` with `SpecificDatumWriter(XAvro.class)` round-trip a file of three records.
- Integration: `SpecificDatumWriter(schema)` + `SpecificDatumReader(writer, reader)` (the serde construction) round-trip, and `SpecificData.getForSchema` returns the wrapper's model with custom coders on.
- Integration (R3): bytes written with an older writer schema (one field fewer) decode with the field at its default; bytes with a newer schema (one extra field) decode with the field skipped; an `int` → `long` promotion decodes.
- Edge case: a reused wrapper instance passed back into `SpecificDatumReader.read` holds the second record, not a mix.
- Edge case: the `AvroInteropTest` sub-second `Duration` cases hold through the wrapper.
- Covers R14: the cross-package goldens from U1 pass through the wrapper.

**Verification:** `./gradlew :recordbuf-fixtures:check` green with no golden modified, the JaCoCo minimums unchanged, and the wrapper classes inside every gate.

### U6. Avro JMH benchmarks

**Goal:** Measure wrapper, converter and native Avro encode/decode on both benchmark messages and record the result.

**Requirements:** R15, Success Criteria

**Dependencies:** U3, U4

**Files:**
- `benchmarks/build.gradle` (`avroNative = false` for main; proto-copy `Sync` task and native-mode source set, KTD16; exclusions for native output only)
- `benchmarks/src/jmh/java/bijnagte/recordbuf/benchmarks/AvroSmallMessageBenchmark.java`, `AvroConformanceBenchmark.java`
- `benchmarks/results/avro-wrappers.md`

**Approach:**
- Each benchmark encodes the raw binary datum through a reused `BinaryEncoder` and decodes with a reused `BinaryDecoder`: `wrapperEncode`/`wrapperDecode` (returning the record), `converterEncode`/`converterDecode`, and `nativeEncode`/`nativeDecode` on a prebuilt native object with Avro's default model.
- The setup uses the same field values as the protobuf benchmarks.
- An informational `wrapperEncodeIndexed` runs the indexed path.
- Record the JMH table with `-prof gc`, and compute the bar per pair (Success Criteria).

**Patterns to follow:** `ConformanceBenchmark`, `SmallMessageBenchmark`; `docs/solutions/performance-issues/profiling-jmh-benchmarks-with-jfr-and-async-profiler.md` when a pair misses the bar.

**Test scenarios:**
- Test expectation: none for throughput; the setup asserts once that wrapper, converter and native raw bytes are equal, so a benchmark never compares different work.

**Verification:** `./gradlew :recordbuf-benchmarks:jmh` runs; `benchmarks/results/avro-wrappers.md` shows each wrapper pair meeting the bar, or the miss is profiled and fixed before U7.

### U7. Flip the default to wrapper; migrate samples

**Goal:** Wrapper mode becomes the built-in default, and every in-repo consumer uses it.

**Requirements:** R9, R10 (default), R4

**Dependencies:** U5, U6

**Files:**
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/Feature.java` (`AVRO_NATIVE` default off)
- `fixtures/build.gradle`, `benchmarks/build.gradle` (drop the now-default `avroNative = false`)
- `samples/petstore/src/main/java/io/github/bijnagte/petstore/domain/AvroEventLog.java`, the `petstore-micronaut` and `petstore-quarkus` copies
- `generator/src/test/java/...` (default test)

**Approach:** Flip the default; the event logs wrap with `OrderEventAvro.of(event).toByteBuffer()` and unwrap with `OrderEventAvro.fromByteBuffer(bytes).record()`; keep their trusted-package setup.

**Test scenarios:**
- Happy path: with no `avro_native` setting, generation emits wrappers and no converters.
- Integration: each sample's event scenarios pass (`EventScenarios`, `ServiceTest`).

**Verification:** `./gradlew build` green, which runs every sample.

### U8. Documentation

**Goal:** Adopter and internal docs describe the wrapper default, native mode and the migration.

**Requirements:** R4, R9, R10

**Dependencies:** U7

**Files:**
- `README.md` (the binding list and the `SubAvroConverter` example)
- `site/docs/reference/bindings.md`, `generated-output.md`, `plugin-parameters.md`, `native-image.md`, `site/docs/setup/gradle.md` (property list), `site/docs/modules/index.md`
- `AGENTS.md` (module and gate notes)
- `docs/solutions/design-patterns/all-shapes-avro-structural-twin.md` (point to the wrapper default)

**Approach:** Document the wrapper API, the trusted-package requirement (unchanged), the run-wide `avro_native` switch, the fast path through the wrapper's model, and a short migration from converters. Correct `bindings.md`'s stale claim that unknown fields do not survive Avro.

**Test scenarios:**
- Test expectation: none — documentation; the docs workflow's `mkdocs build` must pass.

**Verification:** `mkdocs build` succeeds; no page still names a converter as the default API.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Full build (compile, tests, Spotless, Checkstyle, Error Prone, NullAway, `-Werror`, coverage, samples) | `./gradlew build` | every unit |
| Generator tests and coverage | `./gradlew :recordbuf-generator:check` | U1, U3, U7 |
| Avro runtime tests | `./gradlew :recordbuf-avro:check` | U2 |
| Native-mode output unchanged | diff of the generated fixture trees in native mode before and after | U1, U3 |
| Plugin unit and functional tests | `./gradlew -p gradle-plugin check` and `./gradlew -p gradle-plugin/smoke check` | U4 |
| Fixtures, both modes | `./gradlew :recordbuf-fixtures:check :recordbuf-fixtures-avro-native:check` | U1, U5, U7 |
| Goldens untouched | `git status fixtures/src/test/resources/golden` shows only added files | U1, U5 |
| Benchmarks | `./gradlew :recordbuf-benchmarks:jmh`; every wrapper pair meets the Success Criteria bar | U6 |
| Protoc round trip | `./gradlew :recordbuf-generator:installDist`, generate a sample proto, compile, round-trip through the wrapper | U3, U7 |
| Docs | `mkdocs build` (docs workflow) | U8 |

---

## Definition of Done

- Every requirement R1–R15 is met, and each unit's verification holds.
- The built-in default is wrapper mode; `avro_native=on` reproduces today's output.
- No golden's content changed; new cross-package goldens were reviewed.
- JaCoCo minimums are unchanged, and the wrapper and carrier classes are inside every quality gate.
- `benchmarks/results/avro-wrappers.md` shows the success bar met on both messages for encode and decode.
- `docs/known-findings.md` no longer lists the cross-package finding.
- No abandoned-attempt code, debug output or temporary flags remain in the diff.
