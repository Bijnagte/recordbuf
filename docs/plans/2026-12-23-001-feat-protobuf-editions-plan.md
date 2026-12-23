---
title: Protobuf Editions and proto2 - Plan
type: feat
date: 2026-12-23
topic: protobuf-editions
artifact_contract: ce-unified-plan/v1
artifact_readiness: requirements-only
product_contract_source: ce-brainstorm
execution: code
---

# Protobuf Editions and proto2 - Plan

## Goal Capsule

- **Objective:** Generate correct records from proto2 files and from files of editions 2023, 2024 and 2026, without scattering syntax checks through the generator.
- **Product authority:** the repository owner.
- **Open blockers:** none.

---

## Product Contract

### Summary

recordbuf accepts proto3, proto2 and editions 2023, 2024 and 2026.
Each file's syntax and feature settings are resolved once into a few facts per field, and every output works from those facts.
Records of existing proto3 files do not change.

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
- R4. The generated output of an existing proto3 file does not change, except where R16 fixes a map.
- R5. A setting applies wherever protobuf allows it: on the file, or overridden on a message, enum, oneof or field.

**Presence, required and defaults**

- R6. A field that tracks presence has a nullable component. A field that does not has a component that is never null and starts at its default.
- R7. A required field behaves as a `not_null` field does: its component is never null, and a message without it fails to decode with a `RecordViolationException`.
- R8. A field with a declared default has an extra accessor, named after the field with the suffix `OrDefault`, that returns the declared default when the field is unset.
- R9. With the Jackson surface on, the component of such a field also records the default in `@JsonProperty(defaultValue = ...)`.
- R10. The generated JSON Schema states the declared default.
- R11. A field without a declared default gets no extra accessor.

**Wire format**

- R12. A `DELIMITED` message field and a proto2 `group` are read and written in the group encoding, and appear in the record as an ordinary message.
- R13. Repeated fields are written packed or unpacked as the schema says. Both forms are read, whatever the schema says.
- R14. A string that is not valid UTF-8 fails to decode, whatever the schema's validation setting.

**Enums**

- R15. A number an enum does not have is kept in the unknown fields and written back, for open and closed enums. When known and unknown numbers occur for one field, the result matches protobuf-java.
- R16. An unknown enum number in a map value is no longer lost on a round trip.
- R17. An enum without a zero constant works.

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
- AE6. **Covers R16.** Given a `map<string, Status>` and an entry with a number `Status` does not have, when the message is decoded and written again, then protobuf-java still finds that number under the same key.
- AE7. **Covers R2.** Given a file of a future edition, when it is generated, then generation fails and the error names the file and the edition.
- AE8. **Covers R3.** Given an edition 2024 file that uses a message from a proto2 file, when both are generated, then each record follows the settings of its own file.

### Success Criteria

- Google's proto2 and editions conformance messages at the pinned protobuf release are part of the compatibility suite, and match protobuf-java. A construct that does not is listed in the gap ledger with its reason.
- The decoder fuzz test covers the new messages.
- Outside the step that resolves settings, no code of the generator asks for the syntax or edition of a file.
- The decode and encode benchmarks of the proto3 messages stay within the bars of `STRATEGY.md`.

### Scope Boundaries

**Deferred for later**

- A Java API for proto2 extensions. They stay in the unknown fields and are written back.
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

### Outstanding Questions

**Deferred to Planning**

- Which value does protobuf-java keep when a closed enum field occurs with a known and then an unknown number? R15 follows the answer.
- How does a map keep an entry whose enum number is unknown? A map component has no place for it.
- What happens when the `OrDefault` accessor's name is taken by another field?
- Do `Interop` and `proto_mode=native` work for editions files on protobuf-java 3.25, or do they need version 4?
- Does accepting editions through protoc need all three editions declared at once, or can they be enabled one at a time?
- Which parts can ship separately, so that editions files that behave like proto3 work first?

### Sources / Research

- [Protobuf Editions overview](https://protobuf.dev/editions/overview/) and [feature settings](https://protobuf.dev/editions/features/): the settings, their scopes and their defaults per syntax and edition.
- `google/protobuf/descriptor.proto` and `java_features.proto` in protobuf-java 4.36.2: the settings as data, with their defaults.
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/Field.java`: `isNullable()`, the presence rule most outputs read.
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`: the second place that decides presence (boxed or primitive type), the loading of defaults (only string, bytes and bool today), packing, and group fields, which are treated as length-delimited messages.
- `generator/src/main/java/bijnagte/recordbuf/plugin/core/MapEntryCodecSourceMapping.java`: where a map value's unknown enum number is replaced by a default.
- `runtime/src/main/java/bijnagte/recordbuf/runtime/Groups.java`: reads unknown groups today.
- `fixtures/src/test/resources/golden/conformance-manifest.md`: the proto2, editions, delimited-field and UTF-8 groups that are marked not applicable, and `gap-ledger.md` for the map enum gap.
- `docs/solutions/design-patterns/unknown-field-capture-reemit.md` says unknown groups are rejected. That is out of date: they are kept.
