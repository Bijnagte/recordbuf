---
title: Test Module Split - Plan
type: refactor
date: 2026-12-20
topic: test-module-split
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Test Module Split - Plan

## Goal Capsule

- **Objective:** Split the fixtures and benchmarks into direct and native modules over shared trees, without changing the generator. Direct tests proto through recordbuf codecs; native tests protobuf-java and native Avro.
- **Product authority:** the repository owner.
- **Open blockers:** none.

## Product Contract

### Summary

`fixtures/` and `benchmarks/` become non-module shared trees. Four modules consume them: `fixtures-direct`, `fixtures-native`, `benchmarks-direct`, and `benchmarks-native`. No tests or goldens are deleted. The generator, its settings (`avroNative`, `protobufJava`), and all other modules are unchanged.

### Problem Frame

The fixtures and benchmarks each hold two generation modes in one module, plus separate `*-avro-native` mirror modules that re-generate the same protos. The direct and native paths are therefore tested in overlapping, partially duplicated arrangements, and a change to one mode risks silently affecting the other. The larger `direct-native-format-modes` refactor addressed this by also redesigning the generator; that proved too large for one change, and `main` has moved since. This slice takes only the test-module separation, which can land and be verified on its own.

### Key Decisions

- **Generator untouched.** No `proto_mode`/`avro_mode`, no `ProtoConverter`, no removal of the per-message `recordbuf.protobuf_java` interop. Native still means today's settings: `protobufJava = true` and `avroNative = true`.
- **Shared tree, no module.** `fixtures/` and `benchmarks/` keep their protos, case sources, golden framework, hand-written types, and goldens, and stop being Gradle modules. Each new module adds those sources via `srcDir`/`srcDirs`; nothing is copied.
- **Direct is reference-free for proto.** The direct module generates no protobuf-java reference classes and runs no oracle or interop check. Proto is verified against frozen goldens only. (The protobuf-java jar itself is still present transitively through `:recordbuf-runtime`, whose `Wire`/`Decoder` use `CodedInputStream`/`CodedOutputStream`; 'off the classpath' was corrected during planning — what direct drops is generated reference classes, `protobuf-java-util`, and the oracle.)
- **Native owns the reference libraries.** The native module keeps `protobufJava = true` (reference classes, interop, `parityReference`) and `avroNative = true` (SpecificCompiler classes and converters). It owns proto3-JSON, conformance, interop, and golden seeding.
- **Coverage is measured per module.** No tests or goldens are deleted, so combined coverage is preserved, but codec lines run only in direct and converter/interop lines only in native. Each module's JaCoCo gate is set from its own measured counters with a small margin below measured, documented as the new baseline. Today's shared LINE 0.8 / BRANCH 0.7 minimums are not forced onto either module.

### Requirements

**Module layout**

- R1. `fixtures/` and `benchmarks/` are not Gradle modules; they hold only shared sources, protos, and goldens.
- R2. New modules `:recordbuf-fixtures-direct`, `:recordbuf-fixtures-native`, `:recordbuf-benchmarks-direct`, and `:recordbuf-benchmarks-native` exist, and `:recordbuf-fixtures`, `:recordbuf-fixtures-avro-native`, `:recordbuf-benchmarks`, and `:recordbuf-benchmarks-avro-native` do not.
- R3. Each new module consumes the shared tree by directory reference; no proto, case, golden, or hand-written source is duplicated into a module directory.
- R4. `settings.gradle.kts` and root build wiring reference only the four new modules.

**Direct module**

- R5. `fixtures-direct` generates with Avro wrappers (the default) and no `protobufJava`: no generated protobuf-java reference classes and no `protobuf-java-util` dependency. The protobuf-java jar arrives transitively through `:recordbuf-runtime` (the codec's `CodedInputStream`/`CodedOutputStream`), which is expected.
- R6. `fixtures-direct` verifies proto through the recordbuf codecs against frozen goldens only. A missing golden for an applicable case fails the test instead of skipping it.
- R7. `fixtures-direct` runs the protobuf-binary, Jackson, and Avro golden formats; it does not run proto3-JSON, conformance, interop, or parity tests.
- R8. `benchmarks-direct` benchmarks the codec and Avro wrapper paths with the same settings as `fixtures-direct`.

**Native module**

- R9. `fixtures-native` generates with `protobufJava = true` and `avroNative = true`, using the same `packageSuffix` as the direct module so shared sources compile in both.
- R10. `fixtures-native` verifies proto against protobuf-java (reference classes, interop, byte-compat oracle) and Avro against SpecificCompiler classes and converters.
- R11. `fixtures-native` is the only module that runs proto3-JSON goldens, the conformance mirror, interop and parity tests, and `seedGoldens`.
- R12. `benchmarks-native` benchmarks the protobuf-java and native Avro paths; performance bars are measured by comparing results across the two benchmark modules.

**Shared behavior**

- R13. Every case that compiles without protobuf-java runs in both fixture modules, in every golden format other than proto3-JSON. Cases whose source imports protobuf-java move whole-family to native. No golden file content changes; adding goldens is allowed, deleting none of the existing ones.
- R14. Every bridge present today (GraphQL, JSON Schema, Jackson, gRPC, native-image metadata) is generated and tested in both fixture modules, as it is today.
- R15. Each fixture module has its own JaCoCo coverage gate, set from its measured LINE and BRANCH counters with a small margin below measured, and the measured and gated values are recorded in the module build. The gate must not be lowered below its recorded baseline afterward without a reviewed reason.
- R16. `AGENTS.md` (and any root docs naming the old modules) describe the four new modules and the direct/native split.

### Acceptance Examples

- AE1. **Covers R5, R6, R13.** `fixtures-direct` passes the protobuf-binary, Jackson, and Avro goldens with no generated protobuf-java reference classes and no oracle, verifying proto through the codecs alone.
- AE2. **Covers R9, R10, R11.** `fixtures-native` passes the same goldens through protobuf-java and native Avro, plus proto3-JSON and conformance, and `seedGoldens` runs only there.
- AE3. **Covers R15.** After the split, each fixture module's gate holds at its recorded measured-minus-margin baseline, and neither gate requires the other module's lines.
- AE4. **Covers R2, R3.** `./gradlew build` is green with only the four new modules, and no shared source exists in two places.

### Scope Boundaries

- Generator changes: `proto_mode`/`avro_mode`, `ProtoConverter`, removing `recordbuf.protobuf_java` / `avro_native` / `protobufJava` — deferred to later slices.
- All-cases schema consolidation and retiring fixture families — deferred.
- Samples, Gradle/Maven plugins, and the docs site — unchanged, except root docs that name the old modules.

### Dependencies / Assumptions

- The `fixtures-avro-native` / `benchmarks-avro-native` shared-`srcDir` pattern is the precedent for the shared trees.
- The frozen goldens are complete enough to verify direct mode without a live protobuf-java oracle; gaps found are closed in the native module.
- WKT `.proto` sources for direct generation come from the recordbuf CLI's own resources (`generator/src/main/java/bijnagte/recordbuf/plugin/cli/ProtocCache.java`), so direct generation needs no protobuf-java dependency (resolved in the Planning Contract).

### Sources

- Prior plan: `docs/plans/2026-12-14-002-refactor-direct-native-format-modes-plan.md` (its U8/U9 fixture and benchmark splits; its generator units are out of this slice).
- Current shared-tree precedent: `fixtures-avro-native/build.gradle.kts`, `benchmarks-avro-native/build.gradle.kts`.
- Current coverage gate: `fixtures/build.gradle` (`jacocoTestCoverageVerification`).
- Proto oracle in the direct module today: `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/ProtobufBinaryFormat.java`.


---

## Planning Contract

**Product Contract preservation:** R5, R13, AE1 corrected during planning: the protobuf-java jar cannot be removed from direct (the runtime codec uses `CodedInputStream`/`CodedOutputStream`), so 'off the classpath' became 'no generated reference classes, no `protobuf-java-util`, no oracle'. WKT/options includes come from the recordbuf CLI's own resources (`generator/src/main/java/bijnagte/recordbuf/plugin/cli/ProtocCache.java`).

### Key Technical Decisions

- KTD1. **Shared sources are pulled in by `compileTestJava` `source()` filters, not source sets.** The `fixtures-avro-native` precedent already does this: a source set's include list would also filter the generated records out, so the golden framework and `*Cases.java` join the compile task via a filtered `fileTree`. The new modules follow it; mode-specific tests live in each module's own `src/test/java` and are never shared.
- KTD2. **Formats stay typed against protobuf-java; the oracle is conditional.** `ProtobufBinaryFormat`, `ReferenceTypes`, and `Proto3JsonFormat` keep their compile-time protobuf-java types — the jar is present in both modules via `:recordbuf-runtime`. What changes is only applicability: `ProtobufBinaryFormat` applies to every `ProtobufMessage` record and its oracle step runs only when a reference class resolves, so direct verifies pb.hex through `fromBytes` alone. `Proto3JsonFormat` is unchanged: with no reference classes in direct, `notApplicableReason` reports it inapplicable there. Direct keeps `protobuf-java-util` (test scope) only so `Proto3JsonFormat` compiles; it generates no reference classes.
- KTD3. **A test is native-only iff it needs a generated reference class or `protobuf-java-util`.** The protobuf-java jar is present in both modules (transitively via `:recordbuf-runtime`), so plain `com.google.protobuf.*` imports (`CodedOutputStream`, WKT classes) compile in direct. Native-only criteria: a compile-time import of `com.google.protobuf.util.*`, a reference to a natural-package (non-`.rec`) generated class, or an `Interop` dependency. Such tests move whole-family to `fixtures-native/src/test/java` — including every `*Cases` source meeting a criterion, even when it also declares Jackson/Avro/pb.hex outcomes. Everything else stays in the shared tree and must compile in both modules. The direct module's compile failure is the enforcement mechanism.
- KTD4. **Build language follows the protobuf-gradle-plugin need.** `fixtures-native` stays Groovy (the plugin's per-task DSL is not cleanly drivable from Kotlin — see the header comment in `fixtures/build.gradle`). `fixtures-direct`, `benchmarks-direct`, and `benchmarks-native` are Kotlin DSL, following `fixtures-avro-native/build.gradle.kts` and `benchmarks-avro-native/build.gradle.kts`.
- KTD5. **Fixture gates measure only their own test run.** Each gate measures the runtime/json/avro/graphql/grpc module classes plus its own generated `.rec` output, from its own `test` exec data only — no generator or codegen exec data (both keep their own gates, so including them would only dilute the fixture signal).
- KTD6. **Thresholds are measured, then locked with margin.** After each module is green, run its `jacocoTestReport`, read the LINE and BRANCH ratios, and set the gate to the measured ratio floored to two decimals minus 0.01. Record measured and gated values in a comment beside the rule. No gate is set before measurement.

### High-Level Technical Design

```mermaid
flowchart TB
  S[Shared tree: fixtures/<br/>protos, golden framework, *Cases, goldens]
  S -->|compileTestJava source() filters| D[fixtures-direct<br/>KTS, recordbuf plugin only<br/>wrappers, no protobuf-java]
  S -->|compileTestJava source() filters| N[fixtures-native<br/>Groovy + protobuf-gradle-plugin<br/>protobufJava + avroNative, parityReference]
  D -->|goldens only| G[(frozen goldens)]
  N -->|oracle, interop, conformance| R[protobuf-java + Avro]
  N -->|seedGoldens, missing only| G
  B[Shared tree: benchmarks/<br/>protos, jmh sources] --> BD[benchmarks-direct]
  B --> BN[benchmarks-native]
```

### Assumptions

- The shared golden framework, after KTD2, compiles without protobuf-java; any shared source that still needs it is reclassified native-only under KTD3 rather than given a direct-side workaround.
- `recordbuf.golden.formats` filtering stays as the mechanism that excludes proto3-JSON from direct; direct sets it to the non-proto3-JSON formats, native leaves it unset.

---

## Implementation Units

### U1. Decouple the shared golden framework and partition the tests

- **Goal:** Make the shared test sources compile without protobuf-java, and move every native-only test out of the shared tree into `fixtures-native/src/test/java`, so the direct module can be created in U2 without touching the old module's behavior.
- **Requirements:** R3, R5, R6, R7, R10, R11, R13.
- **Dependencies:** None.
- **Files:**
  - `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/ProtobufBinaryFormat.java` (modify)
  - `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/ReferenceTypes.java` (modify)
  - `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/ProtobufBinaryFormatTest.java` (modify — oracle-present and oracle-absent cases)
  - `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/ReferenceTypesTest.java` (modify or move)
  - Native-only test sources moved to `fixtures-native/src/test/java/bijnagte/recordbuf/fixture/...` (conformance/, cli/, interop*, canonicalformat/, grpcstubs interop and reflection tests, and any test meeting a KTD3 criterion (protobuf-java-util import, natural generated class, Interop dependency) — the full list is produced by the grep in Verification)
  - `fixtures/build.gradle` (modify — test `source` includes the new `fixtures-native` test dir until U3 lands, so the old module stays green)
- **Approach:** Make the pb.hex oracle conditional (KTD2): `notApplicableReason` applies to every `ProtobufMessage`, and the oracle step runs only when a reference class resolves. Then classify every `*Test.java` under `fixtures/src/test/java` by the KTD3 criteria and move the native-only ones whole-family; update `ProtobufBinaryFormatTest`'s reference-absent cases to the new applicability (a record without a reference class is applicable and decodes via `fromBytes`).
- **Patterns to follow:** `fixtures-avro-native/build.gradle.kts` compile-task `source()` filtering; the existing `ReferenceTypes` name-derivation logic, unchanged.
- **Test scenarios:**
  - Oracle present: a pb.hex reverse test with a reference class on the classpath still fails when the golden bytes differ from a protobuf-java re-serialization (Covers AE2).
  - Oracle absent: the same reverse test passes via `fromBytes` alone when no reference class resolves, and the format is applicable (not `NotApplicable`) (Covers AE1).
  - `ReferenceTypes` resolution still maps `.rec` records to natural-package classes for top-level and nested messages, and reports missing reasons for non-`.rec` and map-entry types.
  - Every moved test still runs and passes in the old `:recordbuf-fixtures` module via the temporary `source` include.
- **Verification:** `./gradlew :recordbuf-fixtures:check` green; `grep -rl 'import com\.google\.protobuf\.util' fixtures/src/test/java` returns only the moved native set (none remain in the shared tree), and no shared file references a natural (non-`.rec`) generated class.

### U2. Create `fixtures-direct` over the shared tree

- **Goal:** A Kotlin DSL module that generates the shared protos with the recordbuf plugin only (Avro wrappers, no `protobufJava`) and runs the shared tests against frozen goldens, with no generated reference classes or oracle (protobuf-java jar only via `:recordbuf-runtime`).
- **Requirements:** R1, R2, R3, R5, R6, R7, R13, R14.
- **Dependencies:** U1.
- **Files:**
  - `fixtures-direct/build.gradle.kts` (create)
  - `settings.gradle.kts` (modify — add `:recordbuf-fixtures-direct` → `fixtures-direct/`)
  - `fixtures-direct/src/test/java/` (create only if a direct-only test is needed; otherwise the module has no own sources)
- **Approach:** Mirror `fixtures-avro-native/build.gradle.kts`: `recordbuf` block with `graphql`/`jsonSchema`/`nativeImage`, `packageSuffix = ".rec"` on main, proto srcDirs pointing at `../fixtures/src/main/proto` and `../fixtures/src/test/proto`, hand-written Java from `../fixtures/src/main/java`, goldens read in place from `../fixtures/src/test/resources`. No `protobufJava`, no `protobuf-gradle-plugin`, no `libs.protobuf` / `protobuf-java-util` dependencies. Error Prone + NullAway blocks copied from `fixtures-avro-native` with the wrapper-mode `excludedPaths` (protobuf-java reference and SpecificCompiler exclusions dropped, wrapper and carrier classes in scope). Add explicit Spotless and Checkstyle source includes for the shared `../fixtures/src/test/java` and `../fixtures/src/main/java` trees, since the root wiring scopes those gates to each module's own `src/` and the shared tree is now a non-module. Test task sets `recordbuf.golden.formats` to the non-proto3-JSON formats and the Avro trust `jvmArgs`; `test` depends on nothing parity-related.
- **Test scenarios:**
  - Direct `test` passes the full shared suite with `recordbuf.golden.formats` excluding proto3-JSON (Covers AE1).
  - Resolved test runtime classpath contains no `protobuf-java` artifact (asserted by a build check or by inspection of the dependencies report).
  - A pb.hex case whose golden is temporarily removed fails rather than skips (missing-applicable-golden behavior, Covers R6).
- **Verification:** `./gradlew :recordbuf-fixtures-direct:check` green; `./gradlew :recordbuf-fixtures-direct:dependencies --configuration testRuntimeClasspath` shows no protobuf-java.

### U3. Promote `fixtures-native` (Groovy) and retire `fixtures` / `fixtures-avro-native`

- **Goal:** The native module takes over everything `fixtures/build.gradle` and `fixtures-avro-native/build.gradle.kts` do today — protobuf-java references, `parityReference`, Avro native, conformance, interop, `seedGoldens` — and the two old module directories are removed.
- **Requirements:** R1, R2, R4, R9, R10, R11, R13, R14, R16.
- **Dependencies:** U1, U2.
- **Files:**
  - `fixtures-native/build.gradle` (create — Groovy, grown from `fixtures/build.gradle`)
  - `fixtures-native/src/test/java/` (populated by U1; own tests only)
  - `settings.gradle.kts` (modify — add `:recordbuf-fixtures-native`, remove `:recordbuf-fixtures` and `:recordbuf-fixtures-avro-native`)
  - Delete `fixtures/build.gradle` and `fixtures-avro-native/` (after moving its `src/test/java/bijnagte/recordbuf/fixture/avronative/` tests — `NativeAvroModeTest`, `NativeAvroGoldenMatrixTest`, `NativeAvroBindingsTest` — into `fixtures-native/src/test/java/`)
  - `build.gradle.kts` (modify — `mustRunAfter` module lists at the `mavenPluginBuild` and sample tasks)
- **Approach:** Port `fixtures/build.gradle` wholesale into `fixtures-native/build.gradle`, changing only: proto/java/resource srcDirs to `../fixtures/...`, the `recordbuf` block gains `avroNative = true`, the `test` task keeps its parity/`shadowJar` dependencies and system properties with `../fixtures` proto dirs, `seedGoldens` points at `../fixtures/src/test/resources/golden`, and the Error Prone `excludedPaths` use the native set from `fixtures-avro-native`. The `compileTestJava` source filter includes the shared framework and `*Cases` from `../fixtures/src/test/java` plus this module's own tests. The `protobuf` block, `extractWkt`, `generateParityReferenceProto` wiring, and `verifyRecordbufGeneratorClasspath` move unchanged.
- **Test scenarios:**
  - Native `test` passes the shared suite plus conformance, interop, cli parity, and Avro-native tests (Covers AE2).
  - `seedGoldens` in native writes only missing goldens and never overwrites (existing `GoldenSeederTest` behavior, Covers R11).
  - Avro formats run in native against SpecificCompiler classes (the `fixtures-avro-native` behavior, now without the format filter since native runs all formats).
- **Verification:** `./gradlew :recordbuf-fixtures-native:check` green; `./gradlew :recordbuf-fixtures-direct:check :recordbuf-fixtures-native:check` green together; `git status` shows no remaining references to `:recordbuf-fixtures` or `:recordbuf-fixtures-avro-native` outside `docs/plans/` history.

### U4. Split benchmarks into `benchmarks-direct` and `benchmarks-native`

- **Goal:** Both benchmark modules generate the shared protos and compile the shared JMH sources, direct with wrappers and native with `avroNative = true`; the old `benchmarks/` and `benchmarks-avro-native/` module builds are removed.
- **Requirements:** R2, R8, R12.
- **Dependencies:** None (independent of U1–U3; can land in parallel).
- **Files:**
  - `benchmarks-direct/build.gradle.kts` (create — from `benchmarks-avro-native/build.gradle.kts` minus `avroNative`, plus the `profile` task ported from `benchmarks/build.gradle`)
  - `benchmarks-native/build.gradle.kts` (create — from `benchmarks-avro-native/build.gradle.kts`, unchanged in behavior)
  - `settings.gradle.kts` (modify — add `:recordbuf-benchmarks-direct` and `:recordbuf-benchmarks-native`, remove the two old includes)
  - `build.gradle.kts` (modify — `mustRunAfter` module lists)
  - Delete `benchmarks/build.gradle` and `benchmarks-avro-native/`
- **Approach:** JMH sources are partitioned, not shared wholesale: `SmallMessageBenchmark`, `ConformanceBenchmark`, `ViolationBenchmark`, and `AvroDatumCodec` are shared; `AvroSmallMessageBenchmark` and `AvroConformanceBenchmark` exist in two variants with the same FQCN (wrapper in direct, converter/native in native), so each module compiles its own variant from its own `src/jmh/java` (native's variant is the one `benchmarks-avro-native` holds today). Both keep `packageSuffix = ".rec"` and `protobufJava = true` (benchmarks compare against protobuf-java in both modes, as today). Each module adds explicit Spotless/Checkstyle source includes for the shared JMH sources it compiles. The `profile` task moves to `benchmarks-direct` as a Kotlin DSL `JavaExec` with the same `-Pbench`/`-PprofileQuick` behavior.
- **Test scenarios:**
  - `Test expectation: none -- JMH benchmarks are not unit tests; verification is a smoke `jmh` run per module (see Verification).`
- **Verification:** `./gradlew :recordbuf-benchmarks-direct:jmh -PjmhIncludes=SmallMessageBenchmark` and `:recordbuf-benchmarks-native:jmh -PjmhIncludes=AvroSmallMessageBenchmark` each complete with rows; `:recordbuf-benchmarks-direct:profile -Pbench=ConformanceBenchmark.decode -PprofileQuick` produces a JFR artifact.

### U5. Measure and lock per-module JaCoCo gates

- **Goal:** Each fixture module has its own coverage gate set from measured counters with margin, replacing the single `fixtures` gate.
- **Requirements:** R15.
- **Dependencies:** U2, U3.
- **Files:**
  - `fixtures-direct/build.gradle.kts` (modify — `jacoco` report + verification)
  - `fixtures-native/build.gradle` (modify — `jacoco` report + verification, carried from `fixtures/build.gradle` with module-local paths)
- **Approach:** Port the `coveredClassDirectories` scope from `fixtures/build.gradle` into each module, dropping the generator and codegen class directories and their exec data (KTD5) and keeping only the runtime/json/avro/graphql/grpc classes plus the module's own generated `.rec` output from its own `test` run. Run each module's `jacocoTestReport`, record LINE and BRANCH ratios, and set each gate to the measured ratio floored to two decimals minus 0.01 (KTD6), with a comment recording measured and gated values and the date. Do not set either gate before its measurement.
- **Test scenarios:**
  - Each module's `jacocoTestCoverageVerification` passes at its recorded gate (Covers AE3).
  - Deliberately breaking a covered path (temporarily) makes the corresponding module's gate fail, proving the gate is live.
- **Verification:** `./gradlew :recordbuf-fixtures-direct:jacocoTestCoverageVerification :recordbuf-fixtures-native:jacocoTestCoverageVerification` green; both build files record measured and gated values.

### U6. Update root docs and do the final green pass

- **Goal:** `AGENTS.md` describes the four modules and the direct/native split, and the whole build is green with no stale module references.
- **Requirements:** R4, R16.
- **Dependencies:** U3, U4, U5.
- **Files:**
  - `AGENTS.md` (modify — module list, Error Prone/NullAway, coverage, and golden-matrix sections)
  - `README.md` (modify only where it names the old modules)
- **Approach:** Rewrite the `:recordbuf-fixtures`, `:recordbuf-fixtures-avro-native`, `:recordbuf-benchmarks`, and `:recordbuf-benchmarks-avro-native` entries as the four new modules; update the coverage section from one gate to per-module measured gates; keep the golden rules (frozen goldens, missing-only seeding — now native-only) intact.
- **Test scenarios:**
  - `Test expectation: none -- documentation only; verification is the full build below.`
- **Verification:** `./gradlew build` green; `grep -rnE 'recordbuf-(fixtures|benchmarks)-avro-native([^A-Za-z0-9_-]|$)|:recordbuf-(fixtures|benchmarks)([^A-Za-z0-9_-]|$)' --include='*.kts' --include='*.gradle' --include='*.md' . --exclude-dir=build --exclude-dir=.git` returns only historical `docs/plans/` and `docs/solutions/` references (the trailing-character class keeps the new `-direct`/`-native` module names from matching the old names).

---

## Verification Contract

| Check | Command | Covers |
|---|---|---|
| Direct fixtures | `./gradlew :recordbuf-fixtures-direct:check` | R5, R6, R7, R13, R14, AE1 |
| Native fixtures | `./gradlew :recordbuf-fixtures-native:check` | R9, R10, R11, R13, R14, AE2 |
| Coverage gates | `./gradlew :recordbuf-fixtures-direct:jacocoTestCoverageVerification :recordbuf-fixtures-native:jacocoTestCoverageVerification` | R15, AE3 |
| Benchmark smoke | `./gradlew :recordbuf-benchmarks-direct:jmh -PjmhIncludes=SmallMessageBenchmark :recordbuf-benchmarks-native:jmh -PjmhIncludes=AvroSmallMessageBenchmark` | R8, R12 |
| Full build | `./gradlew build` | R2, R4, R16, AE4 |

## Definition of Done

- All four new modules exist and the four old ones do not; `fixtures/` and `benchmarks/` are shared trees with no build files.
- `./gradlew build` is green with no golden file content changed.
- Direct runs with no generated reference classes and no oracle (protobuf-java jar only transitively via `:recordbuf-runtime`); native owns seeding, conformance, interop, and parity.
- Both fixture modules have live, recorded, measured-minus-margin JaCoCo gates.
- `AGENTS.md` describes the new layout; the old module names survive only in historical plan/solution docs.
