---
title: Protobuf Editions and proto2 - Plan
type: feat
date: 2026-12-23
topic: protobuf-editions
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Protobuf Editions and proto2 - Plan

## Goal Capsule

- **Objective:** Generate correct records from proto2 files and from files of editions 2023, 2024 and 2026, without scattering syntax checks through the generator.
- **Product authority:** the repository owner.
- **Open blockers:** none.
- **Stop conditions:** changing the content of an existing golden, lowering a coverage minimum, a change to the generated output of an existing proto3 file that R4 does not allow, and a benchmark outside the bars of `STRATEGY.md`. Each one stops the work and is surfaced.
- **Execution profile:** deep, eight units in four stages. Each stage ships as its own pull request and leaves `main` releasable.
- **Product Contract preservation:** changed with the owner's agreement during planning. R4, R15, R16 and AE6 now say how a map keeps an unknown enum number, and R8 what happens on a name clash. R21, R22 and AE9 are new.

---

## Product Contract

### Summary

recordbuf accepts proto3, proto2 and editions 2023, 2024 and 2026.
Each file's syntax and feature settings are resolved once into a few facts per field, and every output works from those facts.
Records of existing proto3 files keep their components; enum fields gain one accessor.

### Problem Frame

Protobuf Editions replace the `proto2` and `proto3` designations.
An edition is a set of defaults for settings that used to come with the syntax, and new editions are planned about once a year.
New protobuf behavior arrives through editions, so a generator that reads only proto3 falls further behind each year.

recordbuf models proto3 only.
Until recently it accepted proto2 files, and editions files through its build plugins, and lost or changed their data without an error.
A stopgap now rejects both.
That protects data, but it shuts out every team whose schemas are older than proto3 or newer than it, while `STRATEGY.md` counts editions constructs in the product's coverage metric.

### Key Decisions

- **Resolve settings once.** Syntax and edition differences become facts of the field: whether it tracks presence, whether it is required, its declared default, how it is encoded. No output format knows which syntax a file used. This is what makes broad support affordable; today several places in the generator work out presence from the proto3 flag themselves.
- **Accept proto2 as well as editions.** An editions file can switch on every proto2 behavior, so supporting the settings already covers proto2. Refusing the older syntax would save little.
- **Follow the schema on presence.** A field that tracks presence is nullable, as a proto3 `optional` field is today. In an editions file that is most fields. Hiding it behind a default would lose the difference between unset and default. A file that wants proto3-style records sets `features.field_presence = IMPLICIT`.
- **A declared default does not replace the null.** The component stays null when unset, so a round trip neither adds nor drops a value. The record offers the default through a separate accessor.
- **No annotation of our own for defaults.** Jackson's `@JsonProperty(defaultValue = ...)` records a default for tools but is never applied by Jackson. Without Jackson, nothing would read an annotation, and the accessor gives the value in code.
- **Required means `not_null`.** recordbuf already has a field that must be present and is never null. A second meaning of "required" would confuse.
- **Invalid UTF-8 stays an error.** A Java `String` cannot hold the bytes, so accepting them would change the data on the next write. This differs from protobuf-java, which accepts them where the schema turns validation off.

```mermaid
flowchart TB
  P3["syntax proto3"] --> R["Resolve settings, once per file"]
  P2["syntax proto2"] --> R
  ED["edition 2023, 2024, 2026"] --> R
  R --> F["Facts per field: presence, required, default, encoding"]
  F --> PB["Codec and Interop"]
  F --> JS["Jackson and JSON Schema"]
  F --> AV["Avro"]
  F --> GQ["GraphQL"]
```

### Requirements

**Accepted files**

- R1. Generation accepts files with `syntax = "proto2"`, `syntax = "proto3"`, and editions 2023, 2024 and 2026, through protoc, the CLI and both build plugins.
- R2. An edition recordbuf does not know fails with an error that names the file and the edition.
- R3. Files of different syntaxes can import each other and use each other's messages and enums.
- R4. The generated output of an existing proto3 file does not change, except for R16 (maps with enum values) and R21 (the accessor on enum fields).
- R5. A setting applies wherever protobuf allows it: on the file, or overridden on a message, enum, oneof or field.

**Presence, required and defaults**

- R6. A field that tracks presence has a nullable component. A field that does not has a component that is never null and starts at its default.
- R7. A required field behaves as a `not_null` field does: its component is never null, and a message without it fails to decode with a `RecordViolationException`.
- R8. A field with a declared default has an extra accessor, named after the field with the suffix `OrDefault`, that returns the declared default when the field is unset. If the name is taken it ends in an underscore, as other escaped names do.
- R9. With the Jackson surface on, the component of such a field also records the default in `@JsonProperty(defaultValue = ...)`.
- R10. The generated JSON Schema states the declared default.
- R11. A field without a declared default gets no extra accessor.

**Wire format**

- R12. A `DELIMITED` message field and a proto2 `group` are read and written in the group encoding, and appear in the record as an ordinary message.
- R13. Repeated fields are written packed or unpacked as the schema says. Both forms are read, whatever the schema says.
- R14. A string that is not valid UTF-8 fails to decode, whatever the schema's validation setting.

**Enums**

- R15. A number an enum does not have is kept in the unknown fields and written back, for open and closed enums. When known and unknown numbers occur for one field, the result matches protobuf-java.
- R16. An unknown enum number in a map value is no longer lost on a round trip. The Java map has the key with the default value, as today, and the number is kept beside it.
- R17. An enum without a zero constant works.
- R21. Every enum field, of any syntax, has an accessor named after the field with the suffix `Unrecognized` that returns the numbers that were not understood: a nullable number for a singular field or oneof member, a list for a repeated field, a map from key to number for a map. R8's rule for a taken name applies.
- R22. Setting a map key to a value other than the default, or removing the key, also drops the number kept for that key.

**Other outputs**

- R18. Jackson, Avro, GraphQL, JSON Schema, gRPC and `Interop` support files of every accepted syntax.

**Documentation**

- R19. The docs list what is supported per syntax and the differences from protobuf-java.
- R20. The docs show the one-line file setting that gives an editions file proto3-style records.

### Acceptance Examples

- AE1. **Covers R6.** Given an edition 2023 file with `int32 count = 1;`, when a message without the field is decoded, then `count()` is null. When the field was sent as 0, then `count()` is 0 and writing the record sends it again.
- AE2. **Covers R6, R20.** Given the same file with `option features.field_presence = IMPLICIT;`, when a message without the field is decoded, then `count()` is 0 and its type is not nullable.
- AE3. **Covers R8, R9.** Given `int32 retries = 1 [default = 3];`, when a message without the field is decoded, then `retries()` is null, `retriesOrDefault()` is 3, and writing the record sends nothing for the field.
- AE4. **Covers R7.** Given a proto2 `required string id = 1;`, when a message without it is decoded, then the decode throws a `RecordViolationException` that names `id`.
- AE5. **Covers R12.** Given a `DELIMITED` message field, when bytes written by protobuf-java are decoded and written again, then protobuf-java reads an equal message.
- AE6. **Covers R16, R21, R22.** Given a `map<string, Status>` named `statuses` and an entry `b` with the number 99, which `Status` does not have, when the message is decoded, then `statuses()` has `b` with the default value and `statusesUnrecognized()` is `{b=99}`. Written again, protobuf-java finds 99 under `b`. Built again without `b`, or with `b` set to another constant, the 99 is gone.
- AE7. **Covers R2.** Given a file of a future edition, when it is generated, then generation fails and the error names the file and the edition.
- AE8. **Covers R3.** Given an edition 2024 file that uses a message from a proto2 file, when both are generated, then each record follows the settings of its own file.
- AE9. **Covers R21.** Given a proto3 enum field `status` without `optional`, sent as 99, when the message is decoded, then `status()` is the default and `statusUnrecognized()` is 99. When the sender sent the default itself, then `statusUnrecognized()` is null. For a field that tracks presence, `status()` is null where it was the default here.

### Success Criteria

- Google's proto2 and editions conformance messages at the pinned protobuf release are part of the compatibility suite, and match protobuf-java. A construct that does not is listed in the gap ledger with its reason.
- The decoder fuzz test covers the new messages.
- Outside the step that resolves settings, no code of the generator asks for the syntax or edition of a file.
- The decode and encode benchmarks of the proto3 messages stay within the bars of `STRATEGY.md`.

### Scope Boundaries

**Deferred for later**

- A Java API for extensions, in proto2 and editions files. Files that declare them are accepted from the first stage that accepts their syntax; the data stays in the unknown fields and is written back.
- Editions after 2026.
- `NullValue` fields, a separate row of the gap ledger.
- The text format and `MessageSet`.

**Not planned**

- Accepting strings with invalid UTF-8.
- Following Java-specific settings that shape protobuf-java's own classes, such as `large_enum`. `Interop` has to compile against classes generated with them, and records keep their form.
- Checking naming style and symbol visibility. protoc enforces both before the generator runs.

### Dependencies / Assumptions

- protoc 36.2 and protobuf-java 4.36.2, the pinned versions, accept editions 2023, 2024 and 2026. Google's editions overview still names 2024 as the latest released edition.
- protobuf-java 3.25, the oldest supported runtime, predates editions. That the generated codec needs nothing newer for these files is an assumption.
- The change that rejects proto2 and editions files is in place, and this work lifts it.
- `Interop` and gRPC reflection need protobuf-java 4 for editions files, because the classes and descriptors behind them do. For proto2 files they also work on 3.25, with classes from the matching protoc.

### Sources / Research

- [Protobuf Editions overview](https://protobuf.dev/editions/overview/) and [feature settings](https://protobuf.dev/editions/features/): the settings, their scopes and their defaults per syntax and edition.
- `google/protobuf/descriptor.proto` and `java_features.proto` in protobuf-java 4.36.2: the settings as data, with their defaults.
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/Field.java`: `isNullable()`, the presence rule most outputs read.
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`: the second place that decides presence (boxed or primitive type), the loading of defaults (only string, bytes and bool today), packing, and group fields, which are treated as length-delimited messages.
- `generator/src/main/java/bijnagte/recordbuf/plugin/core/MapEntryCodecSourceMapping.java`: where a map value's unknown enum number is replaced by a default.
- `runtime/src/main/java/bijnagte/recordbuf/runtime/Groups.java`: reads unknown groups today.
- `fixtures/src/test/resources/golden/conformance-manifest.md`: the proto2, editions, delimited-field and UTF-8 groups that are marked not applicable, and `gap-ledger.md` for the map enum gap.
- `docs/solutions/design-patterns/unknown-field-capture-reemit.md` says unknown groups are rejected. That is out of date: they are kept.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **protobuf-java resolves the settings.** The generator builds protobuf-java `Descriptors` from the request and reads `hasPresence()`, `isRequired()`, `isPacked()`, `getType()` (`GROUP` for a delimited field), `getDefaultValue()` and `legacyEnumFieldTreatedAsClosed()`. The last one belongs to the field, not the enum: a proto2 field of an enum from a proto3 file is closed although the enum is open. For a map it is read from the entry's value field. They are public, and checked to give the right answer for proto2 and for editions 2023, 2024 and 2026. Resolving feature sets ourselves would copy scoping rules that change with every edition. The generator always runs with the protobuf-java it is built with, so the 3.25 floor of the runtime does not matter here.
- KTD2. **One type holds the facts.** The loader turns a field's descriptor into a small immutable value: presence, required, declared default, packed, delimited, closed. `Field` carries it instead of `proto3Optional`, `unpacked` and the unused `defaultValue`. The writers read only `Field`. The descriptors do not leave the model package.
- KTD3. **Refactor before extending.** The first unit moves proto3 onto the facts and proves identical output. Presence is decided today in `Field.isNullable()`, in `ModelLoader.fieldType` and in four checks of the raw proto3 flag; an edition field would pass some of them and fail others.
- KTD4. **Unsupported settings fail until their unit lands.** The syntax check becomes a check of the facts. Between stages a file with a required field, a declared default, a closed enum or a delimited field gets an error that names the field.
- KTD5. **Required is `not_null`.** The loader adds the constraint to the facts, so every output treats the field as it treats `not_null` now. It does not turn on the Jakarta annotations of the file, which an explicit constraint does.
- KTD6. **A map keeps an unrecognized entry whole.** Decoding puts the key in the map with the default value and adds an entry with the key and the number to the unknown fields under the map's number. The message decoder rebuilds that entry from the decoded key, because the entry decoder reads in place. When a later entry for the same key has a known number, the decoder drops the kept one, also when that number is the default: only the decoder knows the order. The constructor drops a kept entry when the map lacks its key or maps it to anything but the default. The encoder leaves out the default-valued entry of a key that has a kept one, so a reader sees one entry. Constructor and encoder parse the kept entries once, and only when there are unknown fields. protobuf-java omits the key for a closed enum; the difference is documented.
- KTD7. **`Unrecognized` accessors read the unknown fields on demand.** They add no component and no state. A record with no unknown fields answers without scanning.
- KTD8. **A closed enum field keeps both the known value and the unknown number.** protobuf-java does the same: whatever the order on the wire, the known value is the field's and the number stays in the unknown fields. Writing both back is safe, because a reader that treats the field as closed ignores the number. The constructor's rule that drops a superseded number therefore applies to open enum fields only; a builder setter drops the number for both. For an open enum the last occurrence counts, so the decoder drops a kept number when a known one follows, also when that is the zero constant, which today's code misses.
- KTD9. **Groups are captured, then decoded.** `Groups` already finds the end of a group with the depth limit applied. The decoder hands the captured bytes, without the end tag, to the message's existing nested decode. Encoding writes a start tag, the message body and an end tag; it still takes the body's size from `SizeCache`, or later nested messages would get the wrong one. Teaching every generated decode loop about end tags would touch the hot path of all messages for a rare encoding.
- KTD10. **Declare editions support as a range.** The plugin response sets `FEATURE_SUPPORTS_EDITIONS` with the minimum proto2 and the maximum 2026. The maximum is a constant of ours, not protobuf-java's, so a dependency upgrade never enables an untested edition.
- KTD11. **Fixtures of editions files get a source directory of their own, and a small module for the oldest runtime.** `compatTest` with protobuf 3.25 also selects protoc 3.25, which cannot read editions, and `Interop` classes from protoc 36 do not compile against 3.25. The three fixture modules leave the directory out for that version. A fourth, unpublished module generates the editions protos as codec only with the pinned protoc, and runs them on 3.25.

### High-Level Technical Design

The generator, from request to output:

```mermaid
flowchart TB
  REQ["CodeGeneratorRequest"] --> FT["FileTable: protos by name"]
  FT --> D["protobuf-java Descriptors, built once per file"]
  D --> S["Field facts: presence, required, default, packed, delimited, closed"]
  FT --> ML["ModelLoader"]
  S --> ML
  ML --> CHK{"Every fact supported?"}
  CHK -->|no| ERR["Error naming file and field"]
  CHK -->|yes| M["Field, Message, Enum model"]
  M --> W["All writers"]
```

An enum number in a map value, at run time:

```mermaid
flowchart TB
  E["Map entry on the wire"] --> K{"Number known?"}
  K -->|yes| P["Put key and constant"]
  K -->|no| Q["Put key and default; keep entry bytes in unknown fields"]
  P --> C["Constructor"]
  Q --> C
  C --> T{"Kept entry's key still maps to the default?"}
  T -->|yes| KEEP["Keep the entry; encoder writes it instead of the default"]
  T -->|no| DROP["Drop the entry"]
```

### Assumptions

- A codec of an editions file needs nothing from protobuf-java that 3.25 lacks. U3 tests it.
- Copying a captured group once per nesting level is acceptable, because the depth limit and the budget for nested bytes (64 MiB by default) bound it. U6 measures it.

### Sequencing

| Stage | Units | What users get |
|---|---|---|
| 1 | U1, U2 | Nothing new in syntax; maps keep unknown enum numbers, and enum fields report them |
| 2 | U3 | Editions files that behave like proto3, with nullable fields |
| 3 | U4, U5 | Required fields, declared defaults, closed enums |
| 4 | U6, U7, U8 | Group encoding, `syntax = "proto2"`, the documentation of the whole |

U1 comes before U3 and everything after it. U2 does not depend on it and can land before or after.

### System-Wide Impact

- **Every output format** reads presence from `Field`, so U1 touches codec, `Interop`, Jackson, Avro, GraphQL and JSON Schema. Identical output is the proof that it changed none.
- **Public API of generated records** grows by one method per enum field and one per declared default. Names that are taken get an underscore, so no existing schema stops compiling.
- **Runtime API.** Generated code calls new runtime members in U2, U5 and U6. `RuntimeApi.LEVEL` stays 1 only while no release has shipped it; otherwise it goes up with the generator's constant.
- **Schemas for other systems.** Avro and JSON Schema of proto3 files do not change. An editions file has nullable unions where the same proto3 file had plain types.

### Risks

- **About 50 test files build descriptors by hand, some incomplete.** `Descriptors` rejects what protoc would never send, such as a missing import. How many fail is not known, so U1 may be larger than its file list. U1 fixes such tests, and does not add a fallback path to the generator that only tests use.
- **Most fields of an editions file become boxed and nullable.** That costs memory and speed against proto3. The benchmarks cover proto3 messages, so U3 records numbers for one editions message and the docs name the `IMPLICIT` setting.
- **The conformance messages are large.** `TestAllTypesProto2` has about as many fields as the proto3 one, and extensions and `MessageSet` besides. Constructs out of scope are commented out with a gap marker, as in the proto3 copy.
- **Edition 2024 changes protobuf-java's class names.** Classes are no longer nested by default, and the default outer class name is different. `Interop` breaks at compile time if U3 misses a case.
- **Hostile groups.** A group has no length, so a decoder finds its end by scanning. The existing depth limit and the fuzz test cover it.

---

## Implementation Units

### U1. Read field facts from protobuf-java's descriptors

- **Goal:** Presence, packing and defaults come from one resolved source, with no change to generated output.
- **Requirements:** R4, R5
- **Dependencies:** none
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/FieldFacts.java` (new)
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/FileTable.java`, `ModelLoader.java`, `Field.java`, `FieldLabel.java`, `ProtoOptions.java`, `Relations.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/GenerationRun.java`, `core/ScalarCodec.java`, `core/EnumCodec.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/model/FieldFactsTest.java` (new), `FieldTest.java`, `FieldShapeTest.java`
- **Approach:** `FileTable` builds the descriptors of the request in dependency order and finds a field's descriptor by message name and number. `ModelLoader` asks for the facts once per field and passes presence to the type choice. The oneof checks use `getRealContainingOneof()`. `Field.proto3Optional`, `unpacked` and `defaultValue` go away.
- **Execution note:** Record the generated output of every fixture and sample proto before the change, in the mode combinations the fixtures use, and compare after it.
- **Patterns to follow:** `ProtoOptions` as the single reader of recordbuf options.
- **Test scenarios:**
  - A proto3 `int32` without `optional` has no presence; with it, presence, and it is not a oneof member.
  - A proto3 message field and a oneof member have presence; a repeated and a map field do not.
  - A proto3 repeated `int32` is packed; with `[packed = false]` it is not; a repeated `string` is never packed.
  - For edition 2023, a file-level `IMPLICIT` applies to a field, and a field-level `EXPLICIT` overrides it.
  - A file that imports another resolves the facts of both.
  - A request whose import is missing fails with an error that names the file.
- **Verification:** The output comparison shows no difference, and a search of the plugin package finds no use of the proto3 `optional` flag outside the model package.

### U2. Keep and report unrecognized enum numbers

- **Goal:** Maps stop losing enum numbers, and every enum field can say what it did not understand.
- **Requirements:** R15, R16, R21, R22, AE6, AE9
- **Dependencies:** none
- **Files:**
  - `runtime/src/main/java/bijnagte/recordbuf/runtime/UnknownFields.java`, `Wire.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/core/MapEntryCodecSourceMapping.java`, `MapCodec.java`, `RecordSourceMapping.java`, `InteropSourceMapping.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroConverterSourceMapping.java`, `ValueCoders.java`
  - `runtime/src/test/java/bijnagte/recordbuf/runtime/UnknownFieldsTest.java`
  - `fixtures-direct/src/test/java/bijnagte/recordbuf/fixture/all/AllCasesDirectTest.java`, `fixtures-native/src/test/java/bijnagte/recordbuf/fixture/all/AllCasesNativeTest.java`
  - `fixtures/src/main/proto/test_messages_proto3.proto`, `fixtures/src/test/resources/golden/gap-ledger.md`, `conformance-manifest.md`
  - `site/docs/reference/generated-output.md`, `site/docs/features/evolution.md`
- **Approach:** As KTD6 and KTD7. The runtime gets the helpers that read numbers, and entries by key, from the unknown fields; generated accessors call them. Keys are compared as decoded values, not bytes. An entry decoder reports an unknown number to the message decoder beside the entry it returns. The constructor's rule sits beside the one that drops superseded numbers of singular enum fields. `Interop.from` takes the number from the protobuf-java map's value accessor. This closes the ledger gap `enum-unknown-number-map-value`.
- **Patterns to follow:** `supersededEnumNumbers` in `RecordSourceMapping`; `JavaNames.usable` for a taken name.
- **Test scenarios:**
  - Covers AE6. Decode `{a=SHIPPED, b=99}`: the map, the accessor and the bytes read by protobuf-java are as described.
  - Covers AE6. Rebuild without `b`: 99 is gone. Rebuild with `b` as another constant: 99 is gone. Change only `a`: 99 stays.
  - The same key first with 99 and then with a known constant, then with the default constant, and each the other way round: protobuf-java reads the last one after a round trip.
  - A singular open enum field sent as 99 and then as its zero constant: the field is the zero constant, its accessor is null and 99 is gone.
  - Covers AE9. A singular field sent as 99, sent as its zero constant, and not sent.
  - A repeated field with known and unknown numbers lists the unknown ones in wire order.
  - A oneof whose enum member holds 99 has no member set, and that member's accessor returns 99.
  - A message with fields `status` and `status_unrecognized` compiles, and the accessor is `statusUnrecognized_()`.
  - Unknown numbers of maps with `int64`, `bool` and `string` keys survive `Interop` and both Avro modes.
  - A malformed kept entry in an `UnknownFields` built by hand does not make the accessor throw.
- **Verification:** The gap marker and its ledger row are gone, the fuzz test passes, and the decode benchmarks of messages without unknown fields are unchanged.

### U3. Accept editions files that behave like proto3

- **Goal:** Files of editions 2023, 2024 and 2026 generate in every output, unless they use a setting of a later unit.
- **Requirements:** R1, R2, R3, R5, R6, R13, R14, R18, AE1, AE2, AE7
- **Dependencies:** U1
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/GenerationRun.java`, `model/FileTable.java`, `model/JavaNames.java`, `core/InteropSourceMapping.java`, `grpc/GrpcServiceSourceMapping.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/SchemaShapeTest.java`
  - `fixtures/src/main/proto-editions/editions_2023.proto`, `editions_2024.proto`, `editions_2026.proto`, `test_messages_proto3_editions.proto` (new)
  - `fixtures-editions-oldest/build.gradle.kts` (new), `settings.gradle.kts`, `fixtures-direct/build.gradle.kts`, `fixtures-native/build.gradle.kts`, `fixtures-both/build.gradle.kts`, `build.gradle.kts`
  - `fixtures/src/test/java/bijnagte/recordbuf/fixture/editions/EditionsCases.java` (new), `golden/GoldenCaseRegistry.java`, `golden/GapLedger.java`
  - `fixtures-direct/src/test/java/bijnagte/recordbuf/fixture/fuzz/DecoderFuzzTest.java`
  - `fixtures/src/test/resources/golden/conformance-manifest.md`, `gap-ledger.md`
  - `benchmarks/src/main/proto/` (one edition 2023 message) and its benchmark
  - `site/docs/reference/proto-syntax.md` (new), `site/mkdocs.yml`, `site/docs/reference/generated-output.md`
- **Approach:** The syntax check moves from `GenerationRun` into the model package and becomes the edition range of KTD10 and the check of KTD4. An edition that protobuf-java does not know has no name there, so the error gives its number. The CLI and the build plugins ask protoc for descriptors, so the range check runs in the generator for them too. The protobuf-java class of a message follows `nest_in_file_class` and the edition's default outer class name. Google's proto3-as-editions message joins the conformance tests. `GoldenCaseRegistry` finds the editions cases through `ServiceLoader`, so it compiles when they are left out, and the gap ledger scans the new directory too. The fuzz test allows a rejected UTF-8 string only for messages that have, at any depth, a string field with validation turned off.
- **Test scenarios:**
  - Covers AE1. `int32 count` in edition 2023, absent, sent as 0 and sent as 5, through codec, `Interop`, Jackson and Avro.
  - Covers AE2. The same field under file-level `IMPLICIT`.
  - Covers AE7. An edition above 2026 fails through the generator entry point the CLI uses, and through protoc.
  - A field-level override inside a file with the opposite setting.
  - A `java_type` field and a `flatten` view in an editions file.
  - An edition 2024 file without `java_multiple_files`, and one with `nest_in_file_class = YES`, both with `Interop`.
  - A repeated field with `EXPANDED` is written unpacked; packed bytes for it are read.
  - A string with invalid UTF-8 fails to decode where the file sets `utf8_validation = NONE`.
  - A proto3 file imports a message and an enum from an edition 2024 file, and the other way round.
  - Required, declared default, closed enum and delimited fields each fail with an error that names the field.
  - A file that declares an extension range is accepted, and extension data survives a round trip.
  - The codec of an editions message runs on protobuf-java 3.25.8, in the module of KTD11.
- **Verification:** `TestAllTypesProto3Editions` passes the same conformance scenarios as the proto3 message. The UTF-8 group of the manifest is covered, and scenarios that expect invalid UTF-8 to be accepted are rows of the gap ledger as a deliberate difference. `compatTest` with the oldest versions passes and includes the new module. Decode and encode numbers of the editions message are recorded beside its proto3 equivalent, as information and not as a gate.

### U4. Support required fields and declared defaults

- **Goal:** Required fields act as `not_null`, and records offer declared defaults.
- **Requirements:** R7, R8, R9, R10, R11, AE3, AE4
- **Dependencies:** U1, U3
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`, `ProtoOptions.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/core/RecordSourceMapping.java`, `JacksonLeafSurface.java`, `CompositeJsonSourceMapping.java`, `ViewSourceMapping.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGenerator.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/core/DeclaredDefaultEmissionTest.java` (new), `generator/src/test/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGeneratorTest.java`
  - `fixtures/src/main/proto-editions/legacy_settings.proto` (new), `fixtures/src/test/java/bijnagte/recordbuf/fixture/editions/EditionsCases.java`
  - `site/docs/reference/proto-syntax.md`, `generated-output.md`
- **Approach:** As KTD5. Defaults come from the descriptor as typed values, so escapes, `inf` and `nan` need no parsing. A view declares the accessor too, and a flattened field forwards it.
- **Test scenarios:**
  - Covers AE3. Absent, sent as 3 and sent as another value.
  - Covers AE4. A missing required field, and two missing at once, are reported together.
  - A required field of each kind is always written, also when it holds its zero value.
  - A missing required field inside a nested and a repeated message is reported with its path.
  - Defaults of each scalar type: a negative `int64`, a `uint64` above the signed range, `inf`, `nan`, a string with quotes and a line break, bytes with escapes, an enum constant, `true`.
  - `retries` with a default beside a field `retries_or_default`: the accessor is `retriesOrDefault_()`.
  - The Jackson annotation carries the default, and is absent with the Jackson surface off.
  - The JSON Schema `default` of a `uint64` and of an enum has the form the JSON has.
- **Verification:** The generated code of the new fixtures passes the null-safety and style checks, and every accessor returns what protobuf-java's getter returns for an unset field.

### U5. Support closed enums and enums without a zero constant

- **Goal:** Closed enums decode as protobuf-java decodes them.
- **Requirements:** R15, R17
- **Dependencies:** U1, U2, U3, U4
- **Files:**
  - `runtime/src/main/java/bijnagte/recordbuf/runtime/Wire.java`, `ProtobufJavaEnums.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/core/EnumCodec.java`, `EnumSourceMapping.java`, `InteropSourceMapping.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroSchemaGenerator.java`
  - `fixtures/src/main/proto-editions/legacy_settings.proto`, `fixtures/src/test/java/bijnagte/recordbuf/fixture/editions/EditionsCases.java`
  - `fixtures-direct/src/test/java/bijnagte/recordbuf/fixture/fuzz/DecoderFuzzTest.java`
  - `site/docs/reference/proto-syntax.md`
- **Approach:** As KTD8. A closed enum cannot be a field without presence, so its unset value is null and the fallback constant matters only for map values and repeated fields. `Interop` needs a second path: protobuf-java has no by-number accessors (`getKindValue`) for a closed enum field, so the generated code uses the typed ones and leaves unknown numbers in the unknown fields. For a map, protobuf-java leaves the key out and holds the entry in its unknown fields; `Interop.from` puts the key back with the default value before it builds the record, or the constructor would drop the entry, and `Interop.to` leaves such a key out.
- **Test scenarios:**
  - A known and an unknown number, in both orders: a closed field keeps the known value and writes both back, an open one follows the last; protobuf-java reads the same in all four cases.
  - Setting a closed field through the builder drops its unknown number.
  - A map entry with an unknown number goes through `Interop` in both directions without loss.
  - An unknown number alone leaves the field null, and `Unrecognized` returns it.
  - An enum whose first constant is 1 round-trips in a singular, repeated and oneof field, in every format.
  - Defaults of the Avro schema for a repeated and a nullable field of such an enum are valid Avro.
- **Verification:** The fuzz test gains a comparison: for closed-enum messages, protobuf-java's parse of the re-encoded bytes equals its parse of the original ones. It compares only acceptance today, so it would miss a wrong value.

### U6. Read and write the group encoding

- **Goal:** `DELIMITED` fields behave as other message fields do, in their own encoding.
- **Requirements:** R12, AE5
- **Dependencies:** U1, U3
- **Files:**
  - `runtime/src/main/java/bijnagte/recordbuf/runtime/Groups.java`, `Wire.java`, `DecodeScope.java`, `PendingMerges.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/core/MessageCodec.java`, `CodecSourceMapping.java`, `CodecTraits.java`
  - `runtime/src/test/java/bijnagte/recordbuf/runtime/GroupsTest.java` (new)
  - `fixtures/src/main/proto-editions/editions_2023.proto`, `test_messages_edition2023.proto` (new)
  - `site/docs/reference/proto-syntax.md`
- **Approach:** As KTD9. The field's wire type becomes start-group, so the existing wire-type check sends a length-delimited occurrence to the unknown fields. Later occurrences merge as they do for length-prefixed messages; `PendingMerges` gets an entry point that takes captured bytes, because its present one reads a length.
- **Test scenarios:**
  - Covers AE5. Singular, repeated and oneof group fields, both directions against protobuf-java.
  - Two occurrences of a singular group merge.
  - A group with unknown fields inside keeps them.
  - An unclosed group, a wrong end tag and an end tag without a start are an `IOException`.
  - Groups nested past the depth limit are rejected without a stack overflow.
  - Groups whose nested bytes exceed the 64 MiB budget are an `IOException`.
  - A length-delimited occurrence of a group field is kept as an unknown field.
  - A group inside a length-prefixed message and the other way round encode with the right sizes, with another nested message after them.
- **Verification:** The delimited-field group of the conformance manifest is covered. The time of the slowest group message the default limits allow is recorded beside its length-prefixed equivalent.

### U7. Accept `syntax = "proto2"`

- **Goal:** proto2 files generate, with extensions kept as unknown fields.
- **Requirements:** R1, R3, R18, AE8
- **Dependencies:** U3, U4, U5, U6
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/GenerationRun.java`, `model/ModelLoader.java`, `model/JavaNames.java`
  - `generator/src/test/java/bijnagte/recordbuf/plugin/SchemaShapeTest.java`
  - `fixtures/src/main/proto/proto2_cases.proto`, `test_messages_proto2.proto` (new), `fixtures/src/main/proto-editions/test_messages_proto2_editions.proto` (new)
  - `fixtures/src/test/java/bijnagte/recordbuf/fixture/proto2/Proto2Cases.java` (new), `fixtures-native/src/test/java/bijnagte/recordbuf/fixture/conformance/`
  - `fixtures/src/test/resources/golden/conformance-manifest.md`, `gap-ledger.md`
  - `site/docs/reference/proto-syntax.md`
- **Approach:** The edition range already starts at proto2, so this unit lifts the last check, handles the naming of `group` fields, and brings in the conformance messages. proto2 fixtures sit with the proto3 ones, because protoc 3.25 reads them.
- **Test scenarios:**
  - An `optional`, a `required` and a repeated field without `packed`, which is written unpacked.
  - `optional group Result = 1 { ... }` gives a component `result`, and its JSON name matches protobuf-java's.
  - An extension field sent by protobuf-java survives a round trip and is among the unknown fields.
  - A proto2 message with singular, repeated and map fields of an enum from a proto3 file, through the codec and `Interop`: the fields are closed.
  - Covers AE8. An edition 2024 file uses a message and a closed enum of a proto2 file.
  - A proto2 file with a service generates gRPC stubs that talk to protobuf-java ones.
  - The oldest-versions run covers the proto2 fixtures, `Interop` included.
- **Verification:** The proto2 and proto2-as-editions conformance messages pass, or their failures are rows of the gap ledger. The decoder fuzz test covers them.

### U8. Document what is supported

- **Goal:** A reader finds what each syntax gives them and where recordbuf differs from protobuf-java.
- **Requirements:** R19, R20
- **Dependencies:** U7
- **Files:**
  - `site/docs/reference/proto-syntax.md`, `site/docs/features/evolution.md`, `site/docs/guides/protobuf-java.md`, `site/docs/reference/decode-limits.md`
  - `CONCEPTS.md`, `STRATEGY.md`, `docs/compatibility-suite.md`, `docs/solutions/design-patterns/unknown-field-capture-reemit.md`
- **Approach:** U3 creates the syntax page with the `IMPLICIT` line and a list of the settings that still fail, and each later unit updates it, so the docs are true at every release. This unit finishes the table of settings per syntax and the differences: extensions, invalid UTF-8, maps of closed enums, a missing required field as a violation.
- **Test expectation:** none beyond the strict site build and the snippet test; the pages describe behavior the other units test.
- **Verification:** The site builds in strict mode, and no page says that only proto3 is accepted.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Full build with every quality gate | `./gradlew build` | every unit |
| Oldest supported libraries | `./gradlew compatTest -Pcompat=oldest` | every unit |
| Unchanged proto3 output | comparison of generated files before and after, `graphql=on,jsonschema=on` and `avro_mode=native,proto_mode=both` | U1, and U3 to U7 for proto3 files |
| Larger fuzz run | `./gradlew :recordbuf-fixtures-direct:test --tests '*DecoderFuzzTest' -Precordbuf.fuzz.iterations=100000` | U2, U5, U6, U7 |
| Decode and encode speed, proto3 | `./gradlew :recordbuf-benchmarks:jmh` against `main`, within the bars of `STRATEGY.md` | U1, U2, U6 |
| Build plugins | `./gradlew -p gradle-plugin/smoke check` and `./gradlew mavenPluginBuild` | U3, U7 |
| Docs site | `zensical build --strict` in `site/` | U2 to U8 |

New goldens of the Jackson format are recordbuf's own output and need a review before they are committed.

## Definition of Done

- R1 to R22 hold, and each acceptance example has a test that names it.
- The conformance manifest has no group marked not applicable because of proto2 or editions, except `MessageSet`, the text format and the unstable edition.
- Outside the model package, no generator code reads the syntax or edition of a file, or uses `com.google.protobuf.Descriptors`. Reading `DescriptorProtos` messages, as the gRPC bridge does, is fine.
- No existing golden changed and no coverage minimum went down.
- Every pull request states which settings still fail generation, and the docs agree with it.
- Code of abandoned approaches is removed.
