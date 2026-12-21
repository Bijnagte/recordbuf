---
title: Fixture Consolidation - Plan
type: refactor
date: 2026-12-21
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-plan-bootstrap
execution: code
---

# Fixture Consolidation - Plan

## Goal Capsule

- **Objective:** Collapse the 53 main + 12 test fixture `.proto` files into one `all_cases.proto` schema (plus the protos that must stay separate), folding 42 golden families into eight themed case sources, then retire the folded families one theme at a time.
- **Authority hierarchy:** `AGENTS.md` fixture rules (frozen goldens, seeder missing-only, coverage gates) override this plan; the consolidation map in `docs/plans/2026-12-21-002-fixture-consolidation-map.md` (created by U1) is the per-family source of truth during execution.
- **Stop conditions:** any change to the *content* of an existing golden file; any lowering of a JaCoCo minimum; a fold that requires changing generated behavior for a staying family. Stop and surface, do not work around.
- **Execution profile:** Additive first (new schema, new cases, new goldens), then subtractive per theme. Each retirement unit lands only when the all-cases equivalents pass in all three fixture modules.
- **Tail ownership:** `ce-work` executes unit by unit; the implementer owns re-seeding and golden review at each step.

---

## Product Contract

### Summary

The fixture suite keeps one `.proto` per family (53 main, 12 test). This plan folds the 42 families whose protos set no differing file option into a single all-cases schema with themed case sources, and retires the old protos, cases, tests, and goldens only after the replacements prove equivalent in all three fixture modules.

### Problem Frame

One-proto-per-family layout means every construct is expressed in its own package, with its own `*Cases`, matrix runner, and golden directory. Adding a construct means adding a family; changing a generator behavior means touching many families. A prior attempt on the unmerged branch `refactor/direct-native-format-modes` built an all-cases schema (32 messages, eight themed case sources) and retired the folded families, but that work predates the three-module fixture split and the `proto_mode`/`avro_mode` merge, so it cannot be cherry-picked: its generator state, native-mode adapter (`ProtoConverter`), and goldens no longer match `main`. The consolidation still pays: fewer protos, one registration point per theme, and behavior tests re-pointed onto one message set instead of forty packages.

### Requirements

**Consolidation shape**

- R1. One new schema, `fixtures/src/main/proto/all_cases.proto`, proto package `bijnagte.recordbuf.fixture.all`, `java_multiple_files = true`, no file option, carrying every recordbuf surface the folded families exercise (Avro, Jackson, GraphQL, JSON Schema, native-image metadata, Avro logical types on).
- R2. Eight themed `*Cases` sources under `fixtures/src/test/java/bijnagte/recordbuf/fixture/all/` (scalars, collections, combined, enums, oneofs, WKT, format fields, surface), registered in `GoldenCaseRegistry` so the shared golden matrix runs them in all three fixture modules.
- R3. Fold/stay decided per family by the same rules the prior attempt used: fold when the proto sets no differing file option and the family exists only because of the one-proto-per-family layout; stay when the file toggles a feature, needs a second package, is the vendored corpus, or is a behavior fixture whose tests assert things no golden can. Exception: an Avro-off probe family folds only when U2 proves the same shapes generate and round-trip with Avro on under all-cases; a shape that fails that check stays in its own Avro-off proto.

**Safety**

- R4. No existing golden file's content changes. New `all-*` goldens are seeded missing-only and reviewed before commit; Jackson goldens get human review since they are recordbuf's own output.
- R5. Every JaCoCo minimum holds at every unit boundary (direct LINE 0.75 / BRANCH 0.63; native 0.63 / 0.50; both 0.63 / 0.57; generator 0.91 / 0.80; codegen 0.85 / 0.78). No minimum is lowered.
- R6. A folded family's proto, `*Cases`, matrix runner, non-matrix tests, and golden directory are removed only after the all-cases equivalents pass in `fixtures-direct`, `fixtures-native`, and `fixtures-both`.
- R7. Generator unit tests are removed only when every assertion in the candidate is mapped to a named fixture case or golden (U1, section 4) and the generator's JaCoCo gate still holds after removal. The gate alone is necessary, not sufficient evidence of redundancy.

**Scope boundaries**

- R8. Staying protos (13 main + 10 test at plan time: feature toggles like `format.proto` and `jackson_off.proto`, views, identity, the vendored `test_messages_proto3.proto`, behavior fixtures `validation.proto`, `wide_shapes.proto`, `doc_comments.proto`, gRPC) are not folded and their tests are not rewritten.
- R9. The benchmarks split (`benchmarks-direct`/`benchmarks-native`) is out of scope; it was a separate leftover of the old branch.

### Acceptance Examples

- AE1. Given a folded family (e.g. `int`), when its proto and golden directory are removed, then the same constructs are covered by an `all-*` case passing forward and reverse in all five formats in all three modules.
- AE2. Given a staying family (e.g. `format.proto`, logical types off), when consolidation completes, then its proto, cases, goldens, and tests are byte-identical to before.
- AE3. Given the seeder runs after adding `all_cases.proto`, when it writes goldens, then only missing `all-*` files are created and every pre-existing golden is reported skipped and unchanged.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **Re-derive, do not transplant.** The old branch's `all_cases.proto` and case sources are a starting draft, not a patch: they were built against a generator that had `ProtoConverter` instead of nested `Interop`, and their goldens were seeded on that branch. Execution re-validates every message against the current generator and re-seeds missing-only on `main`. Rationale: transplanting goldens would bypass the frozen-golden rule's review step and could hide generator drift.
- KTD2. **Additive before subtractive.** U2 adds the schema and cases with all families intact; retirement happens per theme in U3–U5. Rationale: the all-cases equivalents must pass in all three modules before anything is deleted, and a mid-fold failure leaves a working suite.
- KTD3. **One consolidation map on `main`.** U1 lands a fold/stay map derived from the branch-only `docs/plans/2026-12-14-002-consolidation-map.md`, re-checked against current `main` (53 main + 12 test protos, 999 goldens, current module wiring). Rationale: the branch doc names `ProtoConverter` tests and a two-module layout; decisions must be re-grounded before deletion work starts.
- KTD4. **Retire in theme batches, not one big-bang.** U3 (scalars/collections/combined/enums), U4 (oneofs/WKT/format-fields/surface), U5 (behavior-test re-points and stragglers). Rationale: a batch that fails review can be reverted without unpicking forty families; each batch re-runs the three modules' checks.
- KTD5. **Generator unit-test trims are last and evidence-gated.** The prior attempt listed candidates (builder emission, oneof emission, enum mapping, WKT codec, Jackson surfaces, `java_type` surfaces, Avro schema/converter tests); U6 removes a test only after the generator JaCoCo gate holds without it. Rationale: fixture coverage proves behavior end-to-end, but only the gate proves nothing else depended on the unit test.

- KTD6. **Single all-cases file, with a themed-file fallback.** One `all_cases.proto` is the default because the prior attempt proved 32 messages coexist in one package. U1 inventories message, nested-type, enum, Avro-twin, GraphQL, and Jackson names across the folded families; if a collision cannot be resolved without renaming a behavior-bearing type, or an Avro-off shape fails the Avro-on check, U2 splits into themed proto files (one per theme, same `fixture.all` package family) instead of forcing the single file. Rationale: the themed case sources already exist; splitting the schema keeps the registration benefit without a single point of naming failure.

### High-Level Technical Design

```mermaid
flowchart TB
  subgraph shared["fixtures/ shared tree (non-module)"]
    proto["all_cases.proto"] --> cases["fixture/all/*Cases (8 themes)"]
    cases --> registry["GoldenCaseRegistry"]
    registry --> matrix["GoldenMatrix"]
    matrix --> goldens["golden/all-*/ (seeded missing-only)"]
  end
  subgraph modules["three fixture modules (srcDir the shared tree)"]
    direct["fixtures-direct: protoMode both"]
    native["fixtures-native: protoMode native, avroMode native"]
    both["fixtures-both: protoMode both, avroMode direct"]
  end
  proto -. generated by .-> direct & native & both
  goldens -. read by .-> direct & native & both
  retire["per-theme retirement: delete old proto, *Cases, tests, golden/<family>/"]
  matrix -. pass in all three .-> retire
```

### Sequencing

U1 (map) → U2 (schema + cases + seed) → U3 (retire scalars/collections/combined/enums) → U4 (retire oneofs/WKT/format/surface) → U5 (re-point behavior tests, `_adapters`/`_selftest` stragglers) → U6 (generator unit-test trims). U3 and U4 are sequential, not parallel: both delete from the same shared tree and golden directories.

---

## Implementation Units

### U1. Land the consolidation map on main

- **Goal:** A reviewed, `main`-grounded fold/stay map covering all 53 main + 12 test protos, replacing the branch-only doc as the execution source of truth.
- **Requirements:** R3, R8.
- **Dependencies:** none.
- **Files:**
  - Create: `docs/plans/2026-12-21-002-fixture-consolidation-map.md`
  - Source (read only, from the old branch): `docs/plans/2026-12-14-002-consolidation-map.md` on `refactor/direct-native-format-modes`
- **Approach:** Re-derive each row against current `main`: confirm the proto's file options, the case sources that consume it, the module-local tests (`fixtures-native`, `fixtures-direct`, `fixtures-both`), and the golden directories. Re-express the stay reasons in current terms (`Interop`, not `ProtoConverter`; three modules, not two). Record per-family non-matrix tests that U3–U5 must re-point or delete. Flag every Avro-off family separately (R3 exception). Add a name-collision inventory: message, nested-type, enum, Avro-twin, GraphQL, and Jackson names across the folded families, feeding KTD6's split decision. Add section 4: the generator unit-test trim candidates and never-candidates from U6, with each candidate assertion mapped to the fixture case or golden that proves it (R7).
- **Patterns to follow:** The branch doc's table shape (proto → cases → decision → all-cases home).
- **Test scenarios:**
  - Every one of the 65 current protos appears exactly once in the map with a fold or stay decision. (Happy path)
  - Every staying proto names a concrete reason (toggle, cross-package, vendored, behavior-only). (Edge case)
  - No row references `ProtoConverter` or a two-module layout. (Error path: stale terminology from the branch doc)
- **Verification:** `main` builds unchanged; the map is the only diff.

### U2. Add all_cases.proto, themed cases, and seed its goldens

- **Goal:** The consolidated schema and its eight themed case sources, additive only — no family removed.
- **Requirements:** R1, R2, R4.
- **Dependencies:** U1.
- **Files:**
  - Create: `fixtures/src/main/proto/all_cases.proto`
  - Create: `fixtures/src/test/java/bijnagte/recordbuf/fixture/all/{Scalar,Collection,Combined,Enum,Oneof,Wkt,FormatField,Surface}Cases.java`
  - Create: `fixtures/src/test/java/bijnagte/recordbuf/fixture/all/AllCases{Collections,Enums,Json,Oneof,UnknownFields,AvroSchema}Test.java` (behavior tests re-pointed onto all-cases messages)
  - Modify: `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/GoldenCaseRegistry.java` (register the eight sources; disambiguate `OneofCases`/`WktCases` simple-name clashes by qualified name until U3–U4 retire the old ones)
  - Create: `fixtures/src/test/resources/golden/all-*/**` (seeded, reviewed)
- **Approach:** Start from the old branch's schema as a draft; re-validate each message against the current generator (nested-type Avro twin names unique per package; no file option). Mirror the old branch's deliberate deviations: drop `message/single-and-one-item` (redundant with `populated`), collapse the three `mapvalues`-style Map cases into one message, declare `ExpectedAfterTrip` for singular enum fields Avro always writes and for sub-microsecond timestamps, mark `unknown-multiple-wire-order` Avro not-applicable. Seed with `:recordbuf-fixtures-native:seedGoldens` and `:recordbuf-fixtures-both:seedGoldens` (missing-only); `fixtures-direct` has no seeder because it shares the same golden files (its main generation is `protoMode both` with direct Avro, like `fixtures-both`). Review every new Jackson golden against the old family's Jackson golden field-by-field before committing. Add all-cases Interop/proto3-JSON equivalents (native behavior test over the all-cases messages, exercising nested `Interop` and proto3 JSON) so U4 can unregister `NativeGoldenCaseRegistry` sources without losing native coverage. Apply KTD6's collision inventory: if a name collision or Avro-off shape blocks the single file, split into themed proto files here, before any retirement.
- **Patterns to follow:** `fixtures/src/test/java/bijnagte/recordbuf/fixture/i32/IntCases.java` and `jackson/JacksonGoldenCases.java` (five formats fixed, declare only the Jackson outcome when lossless); `GoldenCase` outcome model (`Lossless` / `ExpectedAfterTrip` / `NotApplicable`).
- **Test scenarios:**
  - Happy path: a scalar case round-trips forward and reverse in all five formats in all three modules.
  - Edge case: a case with a sub-microsecond timestamp declares its Avro `ExpectedAfterTrip` instead of failing reverse equality.
  - Edge case: `unknown-multiple-wire-order` is `NotApplicable` for Avro in all three modules that run Avro, and its wire order is asserted by the direct behavior test.
  - Error path: seeder run creates only `all-*` files; every pre-existing golden is reported skipped (AE3).
  - Integration: `GoldenCaseRegistry` matrix test enumerates the eight new sources alongside the 38 existing ones.
- **Verification:** `./gradlew :recordbuf-fixtures-direct:check :recordbuf-fixtures-native:check :recordbuf-fixtures-both:check` green with all old families still present; `git status` shows only additions plus the registry edit; every Avro-off shape has a passing Avro-on round-trip case (R3 exception evidence).

### U3. Retire the scalars, collections, combined, and enums families

- **Goal:** Delete the folded protos, cases, tests, and golden directories for the first theme batch, after U2's equivalents pass.
- **Requirements:** R6.
- **Dependencies:** U2.
- **Files:**
  - Delete: `fixtures/src/main/proto/{int,fixed,string,bytes,packed,repeated,optional,order,message,map,map_keys,map_values,interop_map_values,avro_map_values,compat,interop_enum,avro_enum,enum_alias,interop_bytes}.proto` (final list from U1's map)
  - Delete: the corresponding `fixtures/src/test/java/bijnagte/recordbuf/fixture/<family>/` packages and their golden directories `fixtures/src/test/resources/golden/<family>/`
  - Delete: `fixtures-native/src/test/java/bijnagte/recordbuf/fixture/interopenum/InteropEnumCases.java`, `fixtures-native/src/test/java/bijnagte/recordbuf/fixture/interopmapvalues/InteropMapValuesCases.java`
  - Modify: `GoldenCaseRegistry.java` and `fixtures-native/src/test/java/bijnagte/recordbuf/fixture/golden/NativeGoldenCaseRegistry.java` (unregister folded sources; drop qualified-name workarounds where the clash is gone)
  - Re-point (in this unit, before verification): `PackedTest` unpacked-decode, `MessageBuilderTest`, `MapValuesEntryTest`, `UnknownFieldRoundTripTest` (including its wire-order method), `EnumAliasJacksonTest`, `fixtures-direct/.../fixture/avro/AvroInteropTest.java`, `AvroApiIntegrationTest.java`, `fixtures-native/.../fixture/golden/GoldenSeederTest.java`, `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/AvroTypesTest.java` onto all-cases types
- **Approach:** Per family, confirm the all-cases equivalent passes in all three modules, then delete proto + cases + tests + goldens in one commit per family (or per small batch). Re-point generic tests that only borrowed a family's `Sample` type onto an all-cases type.
- **Patterns to follow:** The branch doc's section 3 re-point table, re-grounded in U1.
- **Test scenarios:**
  - Happy path: after deleting `int.proto` and `golden/int/`, the suite still covers int32 min/max/-1 via `all-scalars` in all three modules.
  - Edge case: `mapvalues` and `interopmapvalues` entry-missing-key/value behavior is asserted by the all-cases collections test before the old `MapValuesEntryTest` is deleted.
  - Error path: deleting a family whose all-cases equivalent is missing makes the matrix test fail loudly (missing golden), never silently skip.
- **Verification:** All three fixture modules' `check` green after this unit's re-points; JaCoCo minimums unchanged and holding; `git diff --stat` shows deletions only within the batch's families.

### U4. Retire the oneofs, WKT, format-fields, and surface families

- **Goal:** Delete the second theme batch: oneof, well-known-type, dynamic, format-field, and surface families.
- **Requirements:** R6.
- **Dependencies:** U3.
- **Files:**
  - Delete: `fixtures/src/main/proto/{oneof,oneof_names,avro_oneof,oneof_order,oneof_wkt,interop_oneof,wellknown,interop_wkt,avro_wkt_singular,avro_wkt_repeated_wrappers,avro_wkt_repeated_structured,dynamic,interop_dynamic,avro_recursive,jackson_format,canonical_format,annotations,format_logical,interop_optional_enum,interop_names,edge_names}.proto` plus `fixtures/src/test/proto/{jackson_avro,jackson_oneof}.proto` (final list from U1's map)
  - Delete: corresponding `fixture/<family>/` packages, module-local `fixtures-native/.../Interop*Cases.java` for folded interop families, and golden directories
  - Modify: `GoldenCaseRegistry.java`, `fixtures-native/.../golden/NativeGoldenCaseRegistry.java` (unregister folded sources)
  - Re-point (in this unit, before verification): `OneofRoundTripTest`, `JacksonOneofRoundTripTest`, `WktInteropTest`, `JacksonDynamicWktTest`, `fixtures/src/test/java/bijnagte/recordbuf/fixture/jacksonformat/JacksonFormatTest.java`, `ProtoCanonicalJsonTest`, `InteropEnumInteropTest` (undeclared enum numbers), `fixtures-direct/.../fixture/avro/AvroSchemaEvolutionTest.java` onto all-cases equivalents; re-point `_adapters/dyn-*` goldens onto `Dynamics` by re-seeding missing-only after the type swap
- **Approach:** Same per-family discipline as U3. Watch the Avro-off families (`oneof_names`, `interop_oneof`): their shapes must generate with Avro on under all-cases, which U2 already proves; the fold is safe only because the all-cases messages carry the same shapes with logical types on. `format.proto` (logical types off) stays — do not trim it here.
- **Patterns to follow:** U3's per-family commit discipline; U1's map section 3.
- **Test scenarios:**
  - Happy path: `SnakeOneof` covers the `oneof_names`/`avro_oneof` shapes with Avro on in all three modules.
  - Edge case: `Dynamics`/`Payload` cover the `jackson_avro` `Dyn` cases; `_adapters/dyn-*` goldens are re-pointed onto `Dynamics` in this unit, not copied.
  - Error path: a folded oneof family whose all-cases case lacks a `NotApplicable` reason for a lossy format fails at case-build time, not at golden time.
- **Verification:** All three fixture modules' `check` green; JaCoCo minimums holding; `NativeGoldenCaseRegistry` contains only staying sources.

### U5. Re-point generic and adapter tests; clear stragglers

- **Goal:** Finish the subtraction: the remaining generic tests that borrowed a folded family's type (those not re-pointed in U3/U4), the `_selftest` golden directory, and any module-local leftovers.
- **Requirements:** R6, R8.
- **Dependencies:** U4.
- **Files:**
  - Modify (exact files from U1's map; no directory globs): `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/GoldenAssertions.java`, `GoldenAssertionsTest.java`, `GoldenMatrixTest.java`, `fixtures/src/test/java/bijnagte/recordbuf/fixture/jackson/JacksonResolutionTest.java`, `JacksonRoundTripTest.java`, `GraphQlJacksonParityTest.java`, `fixtures-native/src/test/java/bijnagte/recordbuf/fixture/conformance/BinaryBehaviorConformanceTest.java` — type swaps only. Any additional file must be added to U1's map before this unit starts.
  - Modify or delete: `fixtures/src/test/resources/golden/_adapters/`, `golden/_selftest/`, `golden/avro-schema/` entries naming folded types
  - Verify untouched: every staying proto, case, and golden from R8 (AE2)
- **Approach:** Swap borrowed types to all-cases equivalents one test at a time, running the owning module's check after each. `_adapters` goldens move to all-cases types by re-seeding missing-only after the type swap; never hand-edit a golden.
- **Patterns to follow:** `ReferenceTypes.java` (the shared reference-type helper) for tests that need a generic record.
- **Test scenarios:**
  - Happy path: `AvroInteropTest` passes against all-cases `Scalars`/`Wkts` types.
  - Edge case: a test that needs both a staying type (`jackson_full`) and a folded type keeps the staying import and swaps only the folded one.
  - Error path: deleting a `_adapters` golden whose type was not re-pointed fails the adapter test, surfacing the miss instead of hiding it.
- **Verification:** `./gradlew check` green at the repo root; `git diff` shows no change under any staying family's paths.

### U6. Trim generator unit tests proven redundant by fixtures

- **Goal:** Remove generator unit tests whose behavior the fixture suite now proves end-to-end, without dropping the generator's JaCoCo gate.
- **Requirements:** R7.
- **Dependencies:** U5.
- **Files:**
  - Candidates (from U1's map, section 4): `generator/src/test/java/bijnagte/recordbuf/plugin/BuilderEmissionTest.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/OneofEmissionTest.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/OneofJsonSurfaceTest.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/core/{EnumSourceMappingTest,WktCodecWrapKindTest,JsonBytesSurfaceTest,JsonAnySurfaceTest,JacksonSurfaceMappingTest,JavaTypeRecordSurfaceTest,MapJavaTypeSurfaceTest,RecordSourceMappingTest}.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/types/WellKnownTypeFormatMatrixTest.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/model/{JavaTypeOptionTest,MapJavaTypeOptionTest}.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/avro/{AvroSchemaGeneratorTest,AvroConverterSourceMappingTest,AvroWrapperEquivalenceTest,AvroWrapperStructureTest}.java`
  - Never candidates: `core/ConstraintAnnotationEmissionTest`, `core/NullRejectionEmissionTest` (validation stays), `graphql/*`, `model/Views*`, `model/IdentityCasesTest`, `core/Composite*` (staying fixtures)
- **Approach:** One test (or one construct group) at a time: confirm every assertion is mapped to a named fixture case or golden in U1's section 4 (R7), delete, run `:recordbuf-generator:check` including its JaCoCo gate, restore if the gate or a behavioral assertion fails. The gate is a necessary check, not the redundancy proof. Keep option-validation cases (error messages, parameter/option handling) even inside otherwise-removed files — split rather than delete when mixed.
- **Patterns to follow:** The branch doc's section 4 rule: a test stays if it asserts an error message, generation failure, or parameter/option behavior the fixtures do not set.
- **Test scenarios:**
  - Happy path: deleting `EnumSourceMappingTest` leaves `:recordbuf-generator:check` green because `all-enums` goldens prove enum/alias emission.
  - Edge case: `RecordSourceMappingTest` (largest candidate) is split by construct; only construct groups with fixture coverage are removed.
  - Error path: deleting a candidate that drops the generator below LINE 0.91 / BRANCH 0.80 restores the test; the minimum is never lowered.
- **Verification:** `:recordbuf-generator:check` green with the gate holding; `git diff --stat` shows deletions only under `generator/src/test`; delete the `refactor/direct-native-format-modes` branch once this unit lands.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Fixture modules | `./gradlew :recordbuf-fixtures-direct:check :recordbuf-fixtures-native:check :recordbuf-fixtures-both:check` | U2–U5 |
| Seeding (missing-only) | `./gradlew :recordbuf-fixtures-native:seedGoldens :recordbuf-fixtures-both:seedGoldens` | U2, U5 |
| Generator | `./gradlew :recordbuf-generator:check` | U6 |
| Full build | `./gradlew build` | Final |
| Golden freeze | `git diff --name-only` shows no modified (only added/deleted) files under `fixtures/src/test/resources/golden/` except newly seeded `all-*` and `avro-schema` additions | Every unit |

## Definition of Done

- `all_cases.proto` and eight themed case sources exist; the folded families' protos, cases, tests, and golden directories are gone; the staying 23 protos are untouched (AE2).
- All three fixture modules pass `check` with their JaCoCo minimums unchanged; the generator's gate holds after trims.
- No existing golden file's content changed at any point; every new golden was seeded missing-only and reviewed (Jackson reviewed field-by-field against the old family).
- The consolidation map landed on `main` and matches the final state (every proto accounted for).
- No dead-end or experimental code remains in the diff; the old branch `refactor/direct-native-format-modes` is deleted once U6 lands.

## Appendix: Sources and Research

- Prior attempt (read-only input, not a patch): branch `refactor/direct-native-format-modes`, commits `b855a1fd` (all-cases schema) and `928e6b83` (retire folded families); its `docs/plans/2026-12-14-002-consolidation-map.md` is the fold/stay source re-derived in U1.
- Golden framework: `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/` (`GoldenCase`, `GoldenCaseRegistry`, `GoldenMatrix`, `GoldenStore`, `GoldenSeeder` copies in `fixtures-native` and `fixtures-both`).
- Module wiring: `fixtures-direct/build.gradle.kts`, `fixtures-native/build.gradle.kts`, `fixtures-both/build.gradle.kts` — all three `srcDir` the shared `fixtures/` tree; `fixtures/` is not a Gradle module.
- Binding rules: `AGENTS.md` ("Fixtures: golden matrix"); `CONCEPTS.md` ("Golden", "Gap ledger"); `docs/solutions/design-patterns/proto-codegen-wire-compat-interop-harness.md` (family = one proto, golden-matrix model).
- Measured baseline on `main` (`acde3c87`): 53 main + 12 test protos, 999 goldens, `GoldenCaseRegistry` 38 sources, `NativeGoldenCaseRegistry` 10 sources. Target: 24 protos (1 all-cases + 23 staying), goldens roughly flat (~1,020).
