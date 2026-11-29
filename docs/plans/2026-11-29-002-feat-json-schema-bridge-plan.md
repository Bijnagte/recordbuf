---
title: JSON Schema Bridge - Plan
type: feat
date: 2026-11-29
topic: json-schema-bridge
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# JSON Schema Bridge - Plan

## Goal Capsule

- **Objective:** Add an opt-in JSON Schema bridge. For each proto file with the Jackson surface on, generate one schema file describing the JSON the generated records read and write, including their constraints.
- **Product authority:** This Product Contract, then the Planning Contract. `STRATEGY.md` bounds scope: recordbuf generates models and their bindings, not servers or clients. Product Contract unchanged by planning.
- **Stop conditions:** Stop and surface the change instead of making it if any of these happen:
  - an existing golden would change;
  - the JaCoCo minimums in `fixtures/build.gradle` would need lowering;
  - the vendored `test_messages_proto3.proto` would need an edit;
  - a schema construct cannot meet a requirement without changing product behavior.
- **Execution profile:** Options and bridge plumbing first (U1), then the generator (U2, U3), fixtures wiring and validation (U4, U5), docs last (U6). Code passes Spotless, Checkstyle, Error Prone/NullAway and `-Werror` at every unit.
- **Tail ownership:** Implementation ends with `./gradlew build` green from the repo root and the docs updated (U6). Commit and PR follow the repo's git workflow.
- **Open blockers:** None.

---

## Product Contract

### Summary

An opt-in bridge emits one JSON Schema file per proto file, with a `$defs` entry per message. The schema describes the Jackson wire format and carries the `recordbuf.constraints` that JSON Schema can express. The spec version is a plugin parameter that defaults to the latest supported version. Clients use the file for codegen or preflight validation.

### Problem Frame

Records already have a defined JSON shape (the Jackson surface) and declared constraints (`recordbuf.constraints`). Neither is published in a form non-Java clients can use. A client wanting typed models or a preflight check today hand-writes a schema that mirrors the proto, which drifts. The GraphQL bridge established the pattern: a generated schema file is the deliverable, next to the generated Java.

### Requirements

**Enablement and versioning**

- R1. The bridge is off by default. A plugin parameter enables it for all files, and a per-file option turns it on or off for one file, overriding the parameter.
- R2. A file with the bridge on and `recordbuf.jackson = false` fails generation, with an error naming both options.
- R3. A plugin parameter selects the JSON Schema spec version. Its default is the latest version recordbuf supports, and the emitted `$schema` names the version used.
- R4. An unsupported version value fails generation and lists the supported values.

**Schema content**

- R5. Each enabled proto file produces one schema file. Each message and enum in it is a named entry under `$defs`. References to messages in other files point at that file's schema.
- R6. The schema describes the JSON the Jackson surface produces and accepts. That covers `json_name` renames, `json_ignored` omission, oneof representation, and the renderings for temporal, bytes, `FieldMask`, `Empty`, 64-bit integer and dynamic well-known types.
- R7. Objects allow additional properties, matching Jackson's unknown-field retention.
- R8. `required` appears only where a constraint demands it (`not_null`, `not_blank`, `not_empty`).

**Constraints**

- R9. Constraints with a JSON Schema equivalent are emitted: `size`, `min`, `max`, `positive`, `email`, `not_blank`, `not_empty`, and `pattern` where expressible.
- R10. Constraints with no faithful equivalent are omitted without a warning: `past`, `future`, and patterns that use flags. The documentation lists them. The record's Jakarta validation remains authoritative.

**Verification**

- R11. Every applicable Jackson golden output validates against its generated schema.
- R12. Live-serialized output of the fixture records validates against the schema.
- R13. Negative tests show that payloads violating emitted constraints fail validation.
- R14. Each generated fixture schema validates against the metaschema for its version.

### Key Decisions

- **One file per proto file, not per message.** This mirrors the `.graphqls` precedent. A client feeds one file to codegen or a validator.
- **Lenient over strict.** The schema accepts what Jackson accepts, so a payload the records can read is never rejected. The cost is weaker typo catching and weaker codegen.
- **Best-effort constraints.** Omitting inexpressible constraints keeps emission simple. The schema can therefore accept a payload the record's validation rejects.
- **Default version is "latest".** This follows the stated preference, and the cost is that upgrading recordbuf can change emitted schemas. Pinning the default is the alternative if that becomes a problem.
- **Schemas are not frozen as goldens.** Validation tests catch wrong schemas, and avoiding schema goldens avoids a reviewed file per fixture on every generator change.

### Scope Boundaries

**Deferred for later**

- Per-file version override, so one build could mix spec versions.
- A strict mode with closed objects.
- Schemas for non-Jackson wire formats (proto3 JSON, Avro JSON).

### Dependencies / Assumptions

- A JSON Schema validator is needed in `:recordbuf-fixtures` at test scope only. No runtime dependency is added for adopters.
- Generated schemas carry no Java dependency, so enabling the bridge does not change adopter classpaths.
- The initial supported-version set is the single version `2020-12`, which `latest` resolves to.

### Outstanding Questions

None blocking. The questions deferred from the brainstorm (validator library, file naming and parameter names, pattern compatibility, oneof and dynamic-type forms) are resolved or scoped in the Planning Contract.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **A new `JsonSchemaBridge` in the existing bridge registry.** It follows `GraphQlBridge`: `enabledFor` resolves `per-file option > plugin flag > off`, `emit` throws when `file.jackson()` is false, and a per-request output-owner map rejects two files that claim the same output path. No change to record or codec generation.
- KTD2. **Plugin parameters `jsonschema=on|off` and `jsonschema_version=<value>`; file option `recordbuf.json_schema` (bool, tag 50017).** The tag is the next free one after `ref` (50016). `BridgeContext` gains `jsonSchemaEnabled(file)` and `jsonSchemaVersion()`, and `ModelLoader` reads the file option the way it reads `recordbuf.graphql`. `ProtoFile` gains a nullable `jsonSchemaToggle` component.
- KTD3. **Versions live in a `JsonSchemaVersion` enum.** It starts with `2020-12` only. `latest` is an alias that resolves to the newest enum constant, and an unknown value throws with the supported list. Each constant owns its `$schema` URI and any keyword differences, so adding a draft later is a new constant plus its mapping branches.
- KTD4. **Schema built as a Jackson tree.** `tools.jackson` databind is already a generator `implementation` dependency, so no new dependency. Member order is deterministic: fixed top-level keys, then `$defs` in message order, then properties in record-component order.
- KTD5. **One new generator model, not a reuse of `GraphQlModel`.** `GraphQlModel` validates GraphQL names, entities and edges, none of which apply here. `JsonSchemaGenerator` walks `ProtoFile` directly and reuses `WellKnownTypes`, `FileTable` and the `Field`/`Oneof` model. Its type naming for nested messages is its own and independent of GraphQL naming.
- KTD6. **Output path `jsonschema/<java package path>/<FileStem>.schema.json`**, away from the Java sources so a build can package `**/*.schema.json` as resources, as it does for `.graphqls`. Cross-file references are relative paths from the referencing file to the target file, plus `#/$defs/<Name>`. Schemas set no absolute `$id`.
- KTD7. **Wire shapes come from the Jackson surface, verified by tests rather than copied from code.** Known renderings from the goldens: oneofs are flat properties plus a discriminator property, an unset oneof is omitted, `int64` is a JSON number, `Duration` is an `{seconds: string, nanos}` object or an ISO string depending on `jackson_format`, `Timestamp` is an ISO string, bytes are base64 strings, a `FieldMask` is `{paths: [...]}`, and dynamic types are unconstrained. Where a shape accepts more than one form, the schema allows all of them (R7 leniency).
- KTD8. **Presence-bearing fields also accept `null`.** Jackson reads `null` for message fields, `optional` scalars and wrapper types, and the schema describes what it accepts. Non-presence scalars do not accept `null`. U5 proves both directions.
- KTD9. **Constraint mapping, one place.** A `JsonSchemaConstraints` helper maps `Constraints` to keywords by field shape: string `size` to `minLength`/`maxLength`, repeated `size` to `minItems`/`maxItems`, map `size` to `minProperties`/`maxProperties`, `min`/`max` to `minimum`/`maximum`, `positive` to `exclusiveMinimum: 0`, `email` to `format: email`, `not_blank` to `minLength: 1` plus `pattern: \S`, `not_empty` to `minLength: 1` / `minItems: 1` / `minProperties: 1`, and `not_null` to the field in `required`. A `pattern` with no flags is emitted verbatim when it passes the ECMA-262 compatibility screen in Deferred to Implementation. `past`, `future`, flagged patterns and `valid` produce nothing (R10).
- KTD10. **Validation tests use a validator that loads schemas from the classpath and checks the metaschema.** The candidate is `com.networknt:json-schema-validator` (supports 2020-12 and metaschema validation). Its Jackson line must be checked first, because fixtures use Jackson 3 (`tools.jackson`). If it pulls Jackson 2 databind, that is acceptable at test scope only; `dev.harrel:json-schema` is the fallback. Either way the dependency goes in the version catalog and `testImplementation` of `:recordbuf-fixtures`.
- KTD11. **Record-to-schema lookup in tests needs no extra emission.** A record class maps to every schema file whose resource directory equals the class's package path and whose `$defs` holds the class's nested name. The Java package plus the type name is unique, so the stem is not needed.

### High-Level Technical Design

```mermaid
flowchart TB
  P[plugin params jsonschema, jsonschema_version] --> C[BridgeContext]
  F[file option recordbuf.json_schema] --> M[ModelLoader / ProtoFile]
  C --> B[JsonSchemaBridge]
  M --> B
  B -->|jackson off| X[fail generation, name both options]
  B -->|version unknown| Y[fail generation, list versions]
  B --> G[JsonSchemaGenerator]
  G --> K[JsonSchemaConstraints]
  G --> O[jsonschema/pkg/Stem.schema.json]
  O --> T[fixtures tests: metaschema, goldens, live output, negatives]
```

### Assumptions

- The Jackson surface's JSON output is the contract. When a schema and a Jackson output disagree, the schema is wrong unless the Jackson output is itself a bug, which is then surfaced rather than patched in the schema.
- `recordbuf_options.proto` is the only place option tags are declared, so 50017 is free. U1 confirms this by grep before use.

### Deferred to Implementation

- The ECMA-262 compatibility screen for Java regexes (R9, KTD9). Start with a conservative reject list (possessive quantifiers, inline flags, `\p{...}` classes without a JS equivalent, `\A`/`\Z`/`\z`, atomic groups), and extend it when a fixture shows a gap.
- Naming of nested message entries in `$defs` (for example `Outer.Inner` versus an underscore join).
- Exact shapes for `float`/`double` special values, `uint64`/`fixed64` and enum aliases, settled by what Jackson actually writes and reads.
- The oneof schema form (`allOf` with `if`/`then` on the discriminator versus `oneOf`/`not`), settled by what keeps codegen output usable and validation correct.

---

## Implementation Units

### U1. Options, model and bridge context

- **Goal:** Add the file option, the plugin parameters, the version enum and the resolution logic, with no output yet.
- **Requirements:** R1, R3, R4.
- **Dependencies:** None.
- **Files:**
  - Modify `options/src/main/proto/recordbuf_options.proto` (add `optional bool json_schema = 50017;` to `FileOptions` with the comment style used for `graphql`).
  - Modify `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoFile.java` and `ModelLoader.java` (the `jsonSchemaToggle` component and its read).
  - Modify `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/BridgeContext.java`.
  - Create `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/JsonSchemaVersion.java`.
  - Test: create `generator/src/test/java/bijnagte/recordbuf/plugin/JsonSchemaToggleTest.java`.
- **Approach:** Mirror `GraphQlToggleTest` and the `graphqlToggleFor` read path, including the uninterpreted-option path. `jsonSchemaVersion()` returns the resolved enum constant and throws `IllegalStateException` listing the supported values for an unknown one. Update every `ProtoFile` construction site the compiler flags.
- **Patterns to follow:** `bridge/BridgeContext#graphqlEnabled`, `model/ModelLoader#graphqlToggleFor`, `GraphQlToggleTest`.
- **Test scenarios:**
  - Covers R1. Absent option and absent flag resolve to off.
  - Covers R1. `jsonschema=on` enables, `jsonschema=off` disables, and the other spellings (`true`/`1`/`false`/`0`) match the GraphQL flag.
  - Covers R1. A file option `true` beats `jsonschema=off`, and `false` beats `jsonschema=on`; a varint value and an uninterpreted-option value both read.
  - Covers R3. No `jsonschema_version` and `jsonschema_version=latest` both resolve to the newest constant, and `2020-12` resolves to the same.
  - Covers R4. `jsonschema_version=draft-99` throws and the message lists `2020-12` and `latest`.
- **Verification:** The new test and existing `GraphQlToggleTest` and `AvroToggleTest` pass; the options module still builds.

### U2. Schema generator core and bridge

- **Goal:** Emit one valid schema file per enabled proto file, covering every field shape, without constraints.
- **Requirements:** R2, R5, R6, R7, R8 (the empty `required` part).
- **Dependencies:** U1.
- **Files:**
  - Create `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/JsonSchemaBridge.java`.
  - Modify `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/BridgeRegistry.java` (register after GraphQL).
  - Create `generator/src/main/java/bijnagte/recordbuf/plugin/writer/JsonSchemaGenerator.java` and `JsonSchemaNames.java`.
  - Test: create `generator/src/test/java/bijnagte/recordbuf/plugin/JsonSchemaBridgeTest.java` and `generator/src/test/java/bijnagte/recordbuf/plugin/writer/JsonSchemaGeneratorTest.java`.
- **Approach:** `JsonSchemaBridge` follows `GraphQlBridge`: skip files with no messages or enums, fail on `recordbuf.jackson = false`, claim output paths. `JsonSchemaGenerator` builds the tree per KTD3 to KTD8. Each enum is a `string` schema with `enum` of its constant names. Each message is an object with `properties` named by `json_name` (default per Jackson), `json_ignored` fields omitted, `additionalProperties` left unset (R7), and oneofs per the Deferred form. Repeated fields are arrays, maps are objects with `additionalProperties` set to the value schema, well-known and dynamic types follow KTD7, and a message in another file is a relative `$ref` (KTD6).
- **Execution note:** Start with a failing generator test that builds a `FileDescriptorProto` for a message with every field kind, as `GraphQlSchemaGeneratorTest` and `GraphQlFixtures` do.
- **Patterns to follow:** `GraphQlBridge`, `GraphQlSchemaGenerator`, `GraphQlFixtures`, `WellKnownTypes.resolve`.
- **Test scenarios:**
  - Covers R5. A file with two messages and an enum produces one file at the KTD6 path with one `$defs` entry each, and `$schema` is the `2020-12` URI.
  - Covers R5. A reference to a message in another file renders as a relative `$ref` with the right `../` depth, including across different Java packages.
  - Covers R6. `json_name` renames the property; a `json_ignored` field is absent.
  - Covers R6. A oneof renders the flat member properties plus the discriminator property named by `json_oneof` or the default; two members of one oneof cannot both validate in the generated form.
  - Covers R6. Timestamp, Duration (both `jackson_format` values), bytes, FieldMask, an int64 field, an enum, a map and a repeated field each render the KTD7 shape.
  - Covers R7, R8. Objects carry no `additionalProperties: false`, and `required` is absent when no constraint is set.
  - Covers R2. A file with the bridge on and `recordbuf.jackson = false` throws, and the message names `recordbuf.json_schema` and `recordbuf.jackson`.
  - Two files that claim the same output path throw and name both files.
  - A file with no messages and no enums emits nothing; a disabled bridge emits nothing.
  - Integration: the registry, given an enabled file, returns the schema file alongside the record and (when on) GraphQL files without changing them.
- **Verification:** Generator tests pass; running the launcher over a sample `.proto` with `jsonschema=on` writes a parseable schema file.

### U3. Constraint mapping

- **Goal:** Carry the expressible `recordbuf.constraints` into the schema.
- **Requirements:** R8, R9, R10.
- **Dependencies:** U2.
- **Files:**
  - Create `generator/src/main/java/bijnagte/recordbuf/plugin/writer/JsonSchemaConstraints.java`.
  - Modify `generator/src/main/java/bijnagte/recordbuf/plugin/writer/JsonSchemaGenerator.java`.
  - Test: create `generator/src/test/java/bijnagte/recordbuf/plugin/writer/JsonSchemaConstraintsTest.java`.
- **Approach:** Apply KTD9. Constraints attach to the field's schema (or the array/object schema for repeated and map fields), `not_null` adds to the owning object's `required`, and a wrapper or `$ref` field that needs sibling keywords uses the 2020-12 form that allows them. Unexpressible constraints add nothing and warn nothing.
- **Patterns to follow:** `ConstraintAnnotationEmissionTest` for the field shapes each constraint is valid on; `model/Constraints`.
- **Test scenarios:**
  - Covers R9. `size {min,max}` on a string, a repeated field and a map each give the matching keyword pair; a one-sided bound gives one keyword.
  - Covers R9. `min`, `max` and `positive` on an integer give `minimum`, `maximum` and `exclusiveMinimum: 0`.
  - Covers R9. `email` gives `format: email`; `not_blank` and `not_empty` give the KTD9 keywords for strings, lists and maps.
  - Covers R8, R9. `not_null` puts the JSON name in `required`; two `not_null` fields both appear, in field order.
  - Covers R9. A flag-free plain pattern is emitted verbatim.
  - Covers R10. `past`, `future` and `valid` add no keyword; a pattern with `CASE_INSENSITIVE` adds none; a pattern the screen rejects adds none.
  - A constraint combined with a nullable message field keeps the `null` branch valid (KTD8).
- **Verification:** The test passes and `JsonSchemaGeneratorTest` still passes.

### U4. Fixtures wiring and validator dependency

- **Goal:** Generate schemas for every fixture file and make them loadable from the test classpath.
- **Requirements:** R11 to R14 (enabling).
- **Dependencies:** U2, U3.
- **Files:**
  - Modify `fixtures/build.gradle` (add `jsonschema=on` to both generate tasks; add `jsonschema/**/*.schema.json` to the resources include lists beside `graphql/**/*.graphqls`; add the validator as `testImplementation`).
  - Modify `gradle/libs.versions.toml` (validator version and library alias).
  - Modify `fixtures/src/test/proto/jackson_off.proto` (add `option (recordbuf.json_schema) = false;` beside the GraphQL opt-out).
- **Approach:** Same shape as the KTD14 GraphQL wiring. Check the validator's Jackson dependency first (KTD10) and record the outcome in the catalog comment. The Spotless, Checkstyle and EP scopes are unaffected because schema files are JSON resources.
- **Test expectation:** none, a build wiring unit; U5 exercises it.
- **Verification:** `./gradlew :recordbuf-fixtures:generateProto :recordbuf-fixtures:generateTestProto` succeeds, and schema files appear under `build/generated/sources/proto/*/recordbuf/jsonschema/`.

### U5. Fixture validation tests

- **Goal:** Prove the schemas are valid and describe the JSON the records produce.
- **Requirements:** R11, R12, R13, R14, and R8 to R10 as observed behavior.
- **Dependencies:** U4.
- **Files:**
  - Create `fixtures/src/test/java/bijnagte/recordbuf/fixture/jsonschema/JsonSchemaRegistry.java` (loads every `*.schema.json` from the classpath and implements the KTD11 lookup).
  - Create `fixtures/src/test/java/bijnagte/recordbuf/fixture/jsonschema/JsonSchemaMetaschemaTest.java`, `JsonSchemaGoldenValidationTest.java`, `JsonSchemaLiveOutputTest.java` and `JsonSchemaConstraintNegativeTest.java`.
  - Test resources: none added. Existing goldens are read, never written.
- **Approach:** The golden test builds its cases from `GoldenCaseRegistry` and takes each case whose Jackson outcome is not `NotApplicable`; it validates the stored `.jackson.json` against the schema for the case's record class, and serializes the same built record through `JacksonFormat` and validates that too. The constraint test builds payloads for the `validation.proto` fixtures that break each emitted constraint and expects the validator to report an error at the right path. The metaschema test validates every loaded schema against the `2020-12` metaschema.
- **Execution note:** Run the golden test before the negative test, and treat any golden that fails to validate as a schema bug first. Changing a golden is a stop condition.
- **Patterns to follow:** `GoldenMatrix` dynamic tests, `GoldenCaseRegistry`, `ConstraintAnnotationTest`, `JacksonFormat`.
- **Test scenarios:**
  - Covers R14. Every generated schema validates against the metaschema.
  - Covers R11. Each applicable Jackson golden validates against its record's schema; the test name carries the case label so a failure names it.
  - Covers R12. The live-serialized record for each case validates.
  - Covers R13. For each emitted constraint kind (size on string/list/map, min, max, positive, email, not_blank, not_empty, a plain pattern, not_null) one violating payload fails and one boundary payload passes.
  - Covers R7. A payload with an extra top-level property validates.
  - Covers R10. A past-dated value in a `past` field, a case-mismatched value under a flagged pattern, and a `valid` nested violation all pass the schema, with a comment pointing at the documented omission.
  - Covers KTD8. A `null` in a presence-bearing field validates and a `null` in a non-presence scalar fails.
  - The registry fails the run when a record class maps to zero or more than one schema entry.
- **Verification:** The new tests pass, no golden changed (`git status` shows no golden diff), and the JaCoCo gate still passes at its current minimums.

### U6. Documentation

- **Goal:** Document the bridge and keep the repo's own docs current.
- **Requirements:** R1 to R4, R9, R10 (documented behavior).
- **Dependencies:** U1 to U5.
- **Files:**
  - Create `site/docs/reference/json-schema.md` (enablement, version parameter, the shape mapping table, the constraint mapping table, and the list of omitted constraints from R10).
  - Modify `site/docs/reference/plugin-parameters.md`, `site/docs/reference/options.md`, `site/docs/reference/generated-output.md`, `site/docs/setup/gradle.md`, `site/docs/setup/maven.md` and `site/mkdocs.yml`.
  - Modify `README.md` (feature line and module table text for `generator/` bridges) and `AGENTS.md` (fixtures bullet: both generate tasks pass `jsonschema=on`; `jackson_off.proto` opts out; the new bridge sentence).
  - Create `docs/solutions/design-patterns/json-schema-bridge-design.md` with the decisions that cost something.
- **Approach:** Never hard-code a version in a page; follow the macros in `site/main.py`. Show the `jsonschema=on` Gradle and Maven snippets exactly as the GraphQL pages show theirs. State the lenient-schema and best-effort-constraint trade-offs where a user decides to rely on the schema.
- **Test expectation:** none, documentation. Run `mkdocs build --strict` if the site toolchain is available locally; otherwise rely on the docs workflow.
- **Verification:** The new page is in the nav, and every plugin parameter and option from U1 appears in the reference tables.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Unit tests | `./gradlew :recordbuf-generator:test` | U1 to U3 |
| Generation | `./gradlew :recordbuf-generator:installDist :recordbuf-fixtures:generateProto :recordbuf-fixtures:generateTestProto` | U2 to U4 |
| Fixture tests | `./gradlew :recordbuf-fixtures:test` | U4, U5 |
| Format and style | `./gradlew spotlessCheck checkstyleMain checkstyleTest` | every unit |
| Coverage gate | `./gradlew :recordbuf-fixtures:jacocoTestCoverageVerification` | U5 |
| Full build | `./gradlew build` | final |
| Golden immutability | `git diff --stat -- fixtures/src/test/resources/golden` shows no changed existing file | U4, U5 |
| Sample round trip | `protoc` through the installed launcher with `jsonschema=on` over a fixture `.proto`; the output parses and validates against the metaschema | U2, U3 |

## Definition of Done

- Every R1 to R14 behavior has a passing test named in a unit above, and each unit's verification holds.
- `./gradlew build` is green from the repo root, with no JaCoCo minimum lowered and no existing golden changed.
- A fixture file with `recordbuf.jackson = false` and the flag on fails generation with a message naming both options, and `jackson_off.proto` generates cleanly through its opt-out.
- The site has the new reference page and updated parameter, option and setup pages; the README and AGENTS.md match the code.
- Abandoned-attempt code, such as an unused candidate validator or an experimental oneof form, is removed from the diff.
