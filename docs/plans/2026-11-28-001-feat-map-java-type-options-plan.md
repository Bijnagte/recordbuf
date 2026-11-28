---
title: Map Java Type Options - Plan
type: feat
date: 2026-11-28
topic: map-java-type-options
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Map Java Type Options - Plan

## Goal Capsule

- **Objective:** Let a proto `map` field hold format types (e.g. `UUID`, `URI`) as its keys, its values, or both, with every serialization surface still carrying the plain string form.
- **Product authority:** This Product Contract. It extends `docs/plans/2026-11-27-004-feat-java-type-format-fields-plan.md`, which owns the format registry and the string-on-the-wire principle.
- **Open blockers:** None.

---

## Product Contract

### Summary

Two new field options, `recordbuf.key_java_type` and `recordbuf.value_java_type`, apply to map fields. Each names a Java type by fully-qualified class name. The record's map component then holds that type for the keys, the values, or both. Wire, proto3 JSON, Jackson and Avro keep the string form. Conversion goes through the existing format registry.

### Problem Frame

`recordbuf.java_type` works on singular and repeated `string` fields but is rejected on map fields: a map's key and value are synthetic entry fields with nowhere to carry an option. A schema such as `map<string, string> pets_by_id` therefore stays `Map<String, String>`, and consumers parse the identifiers by hand. The only workaround today is wrapping the value in a message, and there is none for keys.

### Requirements

- R1. `key_java_type` and `value_java_type` are field options on map fields. Each is independent; either or both may be set.
- R2. `key_java_type` is valid only when the map key type is `string`. `value_java_type` is valid only when the map value type is `string`. Any other shape, an empty value, or use on a non-map field is a generation error naming the field.
- R3. The record component becomes `Map<KeyType, V>`, `Map<K, ValueType>` or `Map<KeyType, ValueType>`. The map is never null.
- R4. Wire, proto3 JSON (including JSON object keys), Jackson and Avro carry the string form. Wire bytes and existing data are unchanged.
- R5. Conversion resolves through the existing format registry, so built-in `UUID` and `URI` and user-provided formats work for keys and values alike.
- R6. A string that fails to parse fails the decode, as with `java_type`.
- R7. If two wire strings parse to the same typed key, the last one wins, the same as duplicate wire keys.
- R8. A message that opts into the protobuf-java reference (`recordbuf.protobuf_java`) converts typed map keys and values through its Interop converter. No `optional` requirement applies, because map entries are always present.
- R9. `java_type` on singular and repeated fields behaves as before.

### Acceptance Examples

- AE1. Covers R1, R3, R4. `map<string, string> by_id = 1 [(recordbuf.key_java_type) = "java.util.UUID"]` generates `Map<UUID, String>`. Binary, proto3 JSON, Jackson and Avro round-trip it, and the JSON key is the UUID's string form.
- AE2. Covers R1, R5. Setting both options on `map<string, string>` generates `Map<UUID, URI>`.
- AE3. Covers R2. `key_java_type` on `map<int32, string>`, or `value_java_type` on `map<string, int32>`, fails generation with a message naming the field.
- AE4. Covers R6. A wire map holding the key `"not-a-uuid"` fails the decode.
- AE5. Covers R7. A wire map with keys `"ABC…"` and `"abc…"` for one UUID decodes to one entry holding the later value.

### Scope Boundaries

- Non-string map keys or values, such as int-keyed maps, are out.
- No change to the format registry or the `Format` contract.
- No new wire encoding.

### Success Criteria

- Fixture cases cover key-only, value-only and both-typed maps, with goldens in every applicable format of the golden matrix.
- The generated output passes NullAway, checkstyle and `-Werror`.
- The README "Format fields" section documents the two options and the generation errors.
- `./gradlew build` is green.

### Dependencies / Assumptions

- Assumption, unverified: the generator expands maps into entry types in `ModelLoader.maybeExpandMaps`, and the option can be read there. Planning should confirm.
- The Avro map schema already requires string keys, so typed keys convert at the boundary.

### Outstanding Questions

- Deferred to planning: how Jackson serializes typed keys, and how the entry codec and Interop converter thread the format.

---

## Planning Contract

Product Contract unchanged. The one unverified assumption above is now verified: `ModelLoader.maybeExpandMaps` / `buildMapField` build the map `Field`, and the map entry's key and value types are carried as generics on `Field.type()`.

### Key Technical Decisions

- **KTD1 — Two options, two model components.** `optional string key_java_type = 50011;` and `optional string value_java_type = 50012;` join the FieldOptions extension in `options/src/main/proto/recordbuf_options.proto`. `Field` gains `@Nullable String mapKeyJavaType` and `@Nullable String mapValueJavaType`. `java_type` stays untouched, and a map field's own `javaType` stays null, so the existing singular/repeated paths and the protobuf-java `optional` rule (which only inspects `javaType`) are unaffected (R9, R8).
- **KTD2 — Read at field load, validate at map expansion.** The options ride the synthetic repeated-message field `loadField` builds, and `buildMapField` copies them onto the map `Field`. A field carrying either option that is not a map is a generation error, raised where `maybeExpandMaps` passes the field through. The key/value type checks (R2) live in `buildMapField`, where the key and value proto types are known. `java_type` on a map field keeps its current "applies only to `string` fields (the field is message)" rejection.
- **KTD3 — The model's generics carry the typed types.** `buildMapField` builds `Map<KeyType, V>` / `Map<K, ValueType>` by substituting the named type into the generics. `mapKeyType()` / `mapValueType()` then feed the entry record (`RecordSourceMapping.mapEntryRecord`) and the codec's `valueType` unchanged. The wire tokens `mapKey` / `mapValue` stay `"string"`, so every existing wire-scalar lookup keeps selecting the string wire arm, and the new components alone say "convert".
- **KTD4 — Surfaces convert at the same seams a `string` map already has.** No new registry API and no new runtime classes. Each surface inserts `FormatRegistry.format(X.class).format(...)` / `.parse(...)` on the key or value (or both) and nowhere else. The entry decoder keeps a string-keyed `HashMap`-style accumulation, so duplicate keys collapse last-wins with no special code (R7).
- **KTD5 — Jackson uses `keyUsing` / `contentUsing`, not a whole-property pair.** The existing `FormatSerializer`/`FormatDeserializer` pair is applied to the whole property for a singular or `List` field. A map's value may be a message, so a whole-property serializer cannot cover a typed key on a message-valued map. A typed value reuses the pair as `contentUsing`; a typed key adds a key (de)serializer pair in the json module. Both resolve the declared types from the bean property's `Map<K, V>`, extending `JsonFormatField.Context` the way the `List` element type was added. The exact Jackson 3 key-serializer base types, and whether `contentUsing` hands the contextual pair the map property or its value type, are execution-time checks. Wire, JSON object keys and the generated annotations stay constant across fields, as for `List`.
- **KTD6 — Avro stays plain string.** The avsc map is already `map<string>`-keyed with string or other values. The converter's key and string-value arms convert instead of `toString()` / pass-through. No schema change, as for repeated format fields.
- **KTD7 — Interop converts entry by entry.** `convertsEntries` returns true when either side is typed, which switches the string map from the direct `new HashMap<>(x.getXMap())` copy to the per-entry loop. `mapKeyFrom/To` and `mapValueFrom/To` gain the format arms. The `optional` rule does not apply (map entries are always present), which is why the loader's refPkg guard needs no change (R8).
- **KTD8 — Fixture shape.** One new message, `MapFormatFields`, in `fixtures/src/main/proto/format.proto` (the same file and package as `FormatFields` / `RepeatedFormatFields`), with `protobuf_java` opted in:
  - `map<string, string> by_uid` — typed key `java.util.UUID`, string value
  - `map<string, string> links` — string key, typed value `java.net.URI`
  - `map<string, string> tokens` — both typed: `java.util.UUID` key, `com.github.f4b6a3.ulid.Ulid` value (the custom `UlidFormat` discovered from the test classpath)
  - `map<string, Sub> by_id_msg` — typed key `java.util.UUID`, message value (the case that rules out a whole-property pair)
  - `map<string, string> plain` — untouched control
  No gap-ledger rows: the construct lives in a non-vendored proto and is fully covered.

### Assumptions

- The Jackson 3 key (de)serializer API supports contextualization on the bean property (resolved at execution; if not, a generated key class per typed map is the fallback and would revisit KTD5).
- The Avro key side needs no schema work, because the generator already restricts Avro maps to string keys (`AvroSchemaGenerator` rejects the rest).
- Golden seeding writes only missing goldens; the new family files are additions, not edits to frozen goldens.

### Sequencing

U1 first. U2–U6 each need U1's model and are independent of each other; U5 (Jackson) is the largest and carries the one open API question. U7 (fixtures + goldens) needs U2–U6. U8 (docs) lands last.

---

## Implementation Units

| Unit | Title | Primary files | Depends on |
|---|---|---|---|
| U1 | Options, model, loader | `options/src/main/proto/recordbuf_options.proto`, `generator/.../model/Field.java`, `generator/.../model/ModelLoader.java` | — |
| U2 | Record surface | `generator/.../writer/RecordSourceMapping.java` | U1 |
| U3 | Wire codec (entry codec) | `generator/.../writer/CodecSourceMapping.java` | U1 |
| U4 | Interop proto3 JSON | `generator/.../writer/InteropSourceMapping.java` | U1 |
| U5 | Jackson surface | `json/.../json/{JsonFormatField,FormatSerializer,FormatDeserializer}.java`, new key pair, `generator/.../writer/RecordSourceMapping.java` | U1 |
| U6 | Avro converter | `generator/.../writer/AvroConverterSourceMapping.java` | U1 |
| U7 | Fixtures + goldens | `fixtures/src/main/proto/format.proto`, `fixtures/src/test/java/.../javatype/*`, `GoldenCaseRegistry.java` | U2–U6 |
| U8 | Docs | `README.md`, `docs/solutions/design-patterns/` | U7 |

### U1. Options, model, loader

- **Goal:** `key_java_type` and `value_java_type` exist, are read and validated, and land on the map `Field` with typed generics.
- **Requirements:** R1, R2, R3, R9.
- **Files:** `options/src/main/proto/recordbuf_options.proto` (two options, comment block in the file's style); `generator/src/main/java/bijnagte/recordbuf/plugin/model/Field.java` (two `@Nullable` components, convenience constructor); `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java` (tags 50011/50012, read next to `javaTypeFor`, validation, `buildMapField` generics); `generator/src/test/java/bijnagte/recordbuf/plugin/model/` (loader test, next to the existing `java_type` loader tests).
- **Approach:** Mirror the `java_type` read helper for both tags. Empty value fails loud. `buildMapField` substitutes the named types into `TypeRefs.MAP.withGenerics(...)` (KTD3).
- **Patterns to follow:** `javaTypeFor` and its validation block in `ModelLoader`; `JavaTypeRecordSurfaceTest` for writer-test layout.
- **Test scenarios:**
  - Covers AE3. `key_java_type` on `map<int32, string>` fails, naming the field.
  - Covers AE3. `value_java_type` on `map<string, int32>` fails.
  - `value_java_type` on `map<string, Msg>` fails.
  - Either option with an empty value fails.
  - Either option on a singular or repeated field fails.
  - `java_type` on a map field still fails with the existing message.
  - Covers AE1. `key_java_type` alone yields `Map<UUID, String>`; `value_java_type` alone yields `Map<String, URI>`.
  - Covers AE2. Both yield `Map<UUID, URI>`; `mapKey` / `mapValue` tokens stay `"string"`.
  - A plain `map<string, string>` is unchanged.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U2. Record surface

- **Goal:** The record component and the entry record carry the typed types; nothing else about the record changes.
- **Requirements:** R3.
- **Dependencies:** U1.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/writer/RecordSourceMapping.java`; `generator/src/test/java/bijnagte/recordbuf/plugin/writer/JavaTypeRecordSurfaceTest.java` (or a sibling test).
- **Approach:** The component and `mapEntryRecord` take their types from `mapKeyType()` / `mapValueType()`, which KTD3 already makes typed, so this unit is mostly proof. Confirm the map component stays non-null with its empty-map default, and that no `@Nullable` is added.
- **Test scenarios:** the component renders `Map<UUID, String>`; the nested entry record renders `(UUID key, String value)`; both-typed renders both; a plain string map renders unchanged.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U3. Wire codec

- **Goal:** The entry codec writes string keys and values formatted from the typed values, and decodes by parsing.
- **Requirements:** R4, R5, R6, R7.
- **Dependencies:** U1.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/writer/CodecSourceMapping.java` (`emitEntryCodec`, `entryValueEncode`, the size arm, the decode arm and the value local); test beside the existing codec tests.
- **Approach:** The key encode arm `v.key()` becomes `FormatRegistry.format(X.class).format(v.key())` when `mapKeyJavaType` is set, and the size arm measures the formatted string. The decode arm parses the key string before building the entry. The value side does the same for `mapValueJavaType`. Parse exceptions propagate, as for singular format fields. The entry's default-key handling for an absent key (`""`) parses `""`, which fails for UUID: decide at execution whether to keep that strict (matches the singular rule that a present `""` fails) and say so in the unit's test.
- **Test scenarios:**
  - Covers AE4. A wire entry whose key is `"not-a-uuid"` fails the decode.
  - Covers AE5. Two entries with keys differing only in UUID case decode to one entry holding the later value.
  - A typed value is written and read through the registry.
  - Both typed sides in one entry.
  - A message-valued map with a typed key leaves the value arm untouched.
  - An untyped map's arms are unchanged (regression guard).
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U4. Interop proto3 JSON

- **Goal:** The protobuf-java reference keeps `Map<String, ...>`; the generated Interop converts typed keys and values through the registry.
- **Requirements:** R5, R8.
- **Dependencies:** U1.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/writer/InteropSourceMapping.java` (`convertsEntries`, `mapKeyFrom/To`, `mapValueFrom/To`); test beside the existing Interop writer tests.
- **Approach:** KTD7. A typed map takes the per-entry branch; `mapKeyFrom` parses `_e.getKey()`, `mapKeyTo` formats it, and the value helpers format/parse a typed string value before falling through to the existing `convertFrom` / `convertTo` for other value kinds.
- **Test scenarios:** a string map with a typed key takes the entry loop instead of the direct copy; typed key and typed value convert in both directions; a message-valued map with a typed key converts the key and defers the value to the existing message arm; an untyped scalar map still takes the direct copy.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U5. Jackson surface

- **Goal:** Typed map keys render as JSON object-key strings and typed values as strings, parsed back through the registry.
- **Requirements:** R4, R5, R6.
- **Dependencies:** U1.
- **Files:** `json/src/main/java/bijnagte/recordbuf/json/JsonFormatField.java` (map context); `json/src/main/java/bijnagte/recordbuf/json/FormatSerializer.java` and `FormatDeserializer.java` (value side under `contentUsing`); new key serializer/deserializer classes beside them; `generator/src/main/java/bijnagte/recordbuf/plugin/writer/RecordSourceMapping.java` (`runtimeValueAnnotations` emits `keyUsing` for a typed key and the format `contentUsing` pair for a typed value); json module tests; `generator/src/test/java/bijnagte/recordbuf/plugin/writer/JacksonSurfaceMappingTest.java`.
- **Approach:** KTD5. The record writer emits the constant annotation pair for typed maps: `keyUsing` for the key, `contentUsing` (no `using`) for the value, so the map keeps its own serialization and a message value is untouched. The shared classes learn the key and value classes from the bean property's map type. A context without a property fails loud, as `FormatSerializer` does today. Resolve the two open Jackson 3 API points first (key-serializer base types and contextualization; what `contentUsing` receives as its property type) and record the result in the unit's PR note.
- **Test scenarios:**
  - Covers AE1. A `Map<UUID, String>` serializes with the UUID's string form as the JSON key and parses back.
  - A typed value serializes as a string under `contentUsing`.
  - Both typed.
  - A message-valued map with a typed key serializes the message value normally.
  - An unparseable key fails the read, wrapped as a Jackson failure.
  - An unregistered key or value type fails loud naming the type.
  - A jackson-disabled file emits no annotations.
- **Verification:** `./gradlew :recordbuf-json:test :recordbuf-generator:test`.

### U6. Avro converter

- **Goal:** The avsc stays a string-keyed map; the converter converts typed keys and string values through the registry.
- **Requirements:** R4, R5, R6.
- **Dependencies:** U1.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/writer/AvroConverterSourceMapping.java` (`mapToRecord` / `mapFromRecord`, `mapValueToRecord` / `mapValueFromRecord`); `AvroSchemaGenerator` — verify only; test beside the existing converter tests.
- **Approach:** KTD6. The to-record key expression `e.getKey().toString()` becomes the registry `parse` of it when typed; the from-record key expression `e.getKey()` becomes `format(e.getKey())`. The string value arm does the same under `mapValueJavaType`.
- **Test scenarios:** typed key and typed value convert in both directions; the avsc for a typed map is unchanged from the plain map; a message-valued map with a typed key converts the key only; a plain string map is unchanged.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U7. Fixtures + goldens

- **Goal:** The map fixture round-trips across all five golden adapters, including the custom ULID value and the failure branches.
- **Requirements:** R4–R7, AE1, AE2, AE4, AE5.
- **Dependencies:** U2–U6.
- **Files:** `fixtures/src/main/proto/format.proto` (`MapFormatFields`, KTD8, header comment updated); `fixtures/src/test/java/bijnagte/recordbuf/fixture/javatype/FormatCases.java` (map golden cases); `fixtures/src/test/java/bijnagte/recordbuf/fixture/javatype/FormatFieldTest.java` (failure and collision tests); `fixtures/src/test/resources/golden/javatype/` (seeded files for the new cases).
- **Approach:** Add the message to the existing family so the existing `UlidFormat` registration and `GoldenCaseRegistry` entry are reused; no registry change. Cases: all maps populated; each map alone; all maps empty (the never-null default). Seed with `./gradlew :recordbuf-fixtures:seedGoldens` (missing only); the new Jackson goldens are recordbuf's own output and need human review before commit. Existing goldens are frozen: any change to an existing golden is a stop condition.
- **Test scenarios:** forward and reverse matrix per applicable format for the new cases; AE4 and AE5 as direct decode tests in `FormatFieldTest`; an unregistered key type fails loud (reuse the `java.time.Duration` approach if a map case needs one); the plain control map round-trips unchanged.
- **Verification:** `./gradlew :recordbuf-fixtures:test :recordbuf-fixtures:jacocoTestCoverageVerification`.

### U8. Docs

- **Goal:** The README documents the two options, their errors and the string-everywhere behavior; a solutions note captures the mechanism.
- **Requirements:** Success Criteria (docs).
- **Dependencies:** U7.
- **Files:** `README.md` (options table row for each option, and a "Format fields" subsection: map keys and values, the string-only rule, last-wins on key collisions, generation errors); `docs/solutions/design-patterns/` (a note beside the existing `java_type` one: KTD3's generics substitution, KTD5's `keyUsing`/`contentUsing` rationale).
- **Test scenarios:** `Test expectation: none -- prose; cross-check every code reference against the merged code.`
- **Verification:** `./gradlew build` (doclint on any javadoc-adjacent changes).

---

## Verification Contract

- **Root build:** `./gradlew build` — compiles all modules, runs the golden matrix and writer tests, and enforces Error Prone + NullAway at error severity, `-Werror`, Spotless, Checkstyle and the fixtures JaCoCo gate (LINE 0.8 / BRANCH 0.7, not to be lowered).
- **Golden seeding:** `./gradlew :recordbuf-fixtures:seedGoldens` writes missing goldens only; review the new Jackson goldens by hand before commit.
- **Codegen regeneration:** the fixtures module generates, compiles and round-trips `MapFormatFields` as part of the root build, which satisfies the "regenerate a sample `.proto` and confirm it round-trips" rule.
- **Stop conditions (repo rules):** changing the content of an existing golden, or lowering a JaCoCo minimum.

---

## Definition of Done

- `./gradlew build` is green, including the golden matrix and the coverage gate at its existing minimums.
- `MapFormatFields` goldens exist for every applicable format; the Jackson goldens were human-reviewed; no pre-existing golden changed.
- AE1–AE5 are each enforced by a named test.
- Singular and repeated `java_type` behavior is unchanged (R9): their existing tests pass unmodified.
- README and the solutions note match the merged code.
- No new dependency was added to any module; the runtime format registry and `Format` contract are untouched.
