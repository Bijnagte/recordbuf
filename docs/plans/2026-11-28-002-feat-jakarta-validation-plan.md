---
title: Jakarta Validation Constraints and Decode Violations - Plan
type: feat
date: 2026-11-28
topic: jakarta-validation
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Jakarta Validation Constraints and Decode Violations - Plan

## Goal Capsule

- **Objective:** Let `.proto` authors declare Jakarta-style constraints that land as annotations on generated records, and give producers field-level feedback when decoding proto wire or JSON fails, with explicit nulls rejected instead of silently defaulted.
- **Product authority:** The Product Contract below. Where planning disagrees with it, the Product Contract preservation note says so.
- **Authority hierarchy:** Product Contract, then Planning Contract, then unit text. Frozen goldens and the JaCoCo minimums outrank everything.
- **Execution profile:** `code`. Units run in dependency order. U1 is the foundation; U8 is optional and benchmark-gated.
- **Stop conditions:** Stop and surface if (a) any existing golden file's content would change, (b) a JaCoCo minimum would have to be lowered, (c) the valid-input decode benchmark falls outside the performance bar, or (d) a proto3 JSON conformance case that passes today would start failing.
- **Open blockers:** None.

---

## Product Contract

**Product Contract preservation:** changed: R4, R7, R11, R14, R15, AE1, AE5, Key Decisions (not-null, collection), Outstanding Questions. Reason: planning research found that the mirrored protobuf JSON conformance suite requires JSON `null` to mean the default on every field type, and that the confirmed scoping adopted collect-all violations and one exception type. R1-R3, R5, R6, R8-R10, R12, R13 and AE2-AE4 are unchanged; R4 and AE5 were restated because constructor null rejection touches every file, and R7 because protobuf-java keeps wire-type mismatches as unknown fields. New: R16, R17, AE6.

### Summary

Constraint options on `.proto` fields mirror an everyday subset of Jakarta Bean Validation annotations, and the generated records carry them. Decoding proto wire and JSON reports value-level failures, type mismatches and not-null violations as a `jakarta.validation.ConstraintViolationException` with a field path. Framework handlers therefore treat decode failures and `Validator` results the same way.

### Problem Frame

Records are `@NullMarked`, but NullAway checks only code it can see. A null that arrives from the wire or from Jackson is not caught by it. The generated compact constructor currently replaces nulls with defaults (`name` becomes `""`, `addedAt` becomes `Instant.EPOCH`, repeated fields become empty lists) for every non-`@Nullable` component. A producer who sends an explicit null, or who omits a field the consumer needs, gets no feedback, and bad data is silently accepted. The record also cannot tell "omitted" from "set to the default".

Value-level decode failures are plain `IllegalArgumentException` or `IllegalStateException` (for example an unparseable `java_type` value) with no field path. Producers cannot tell what they did wrong, and servers cannot map the failure to a consistent error response.

Constraints have no home in the `.proto` today, so users who want Jakarta validation on generated records must wrap or hand-maintain them.

### Key Decisions

- **Annotations plus a bridge; recordbuf never calls a `Validator`.** Spring validates on `@Valid` on its own. gRPC and other hosts call a `Validator` themselves. Running validation inside the codec or marshaller is out of scope.
- **The bridge is a real `ConstraintViolationException`.** Existing framework handlers work untouched. The cost is that `jakarta.validation-api` is on the decode path for every user, including files with no constraints.
- **Using a constraint option turns on Jakarta output for that file.** There is no separate switch. Files without constraint options generate exactly as today.
- **Everyday subset, extensible option shape.** The first version covers a common subset. The option model leaves room for further annotations without breaking changes.
- **Not-null is enforced, not coerced.** NullAway cannot see values that come from the wire or Jackson, so null reaching a non-`@Nullable` component through code is rejected. The builder and constructor always reject it. JSON decode rejects an explicit null only on a not-null constrained field, because protobuf JSON conformance requires null to mean the default elsewhere. This is a deliberate breaking change for the builder and constructor.
- **Absent is not null.** A field the wire never sent, or a JSON key that is missing, still takes the proto3 default. A `NotNull` constraint additionally flags an absent value where absence is observable.
- **Collect, bounded.** Decode gathers all violations in a message up to a maximum, so a producer sees every mistake at once without hostile input ballooning memory.
- **Empty collections and maps are never violations.** An absent or null repeated or map field becomes the empty type.
- **Create-vs-stored shape: derived projection (follow-on).** One message with server-owned fields marked, and a generated create-side record without them. Validation groups would carry create-vs-stored constraints. Recorded as a lean only.

### Requirements

**Constraint options and generated annotations**

- R1. Field options mirror the everyday subset: `NotNull`, `NotBlank`, `NotEmpty`, `Size`, `Min`, `Max`, `Pattern`, `Email`, `Positive`, `Past`, `Future`.
- R2. A message-typed field can opt into `@Valid` cascade.
- R3. Generated records carry the matching Jakarta annotations on the corresponding components.
- R4. A file with no constraint option generates no Jakarta annotations and no constraint-specific code. It still gets constructor null rejection (R11).
- R5. A constraint option that does not apply to the field's type is a generation error, consistent with how `java_type` misuse fails today.

**Decode violations**

- R6. Proto wire decode and JSON decode report value-level failures as a `ConstraintViolationException` that names the field.
- R7. On JSON decode, a wrongly typed value is reported the same way. On wire decode, a known field number arriving with an unexpected wire type is kept as an unknown field, matching protobuf-java.
- R8. A field marked not-null whose absence or null is observable at decode is reported as a violation. Observable means a message field, an `optional` scalar or a oneof member on the wire, and an absent key or explicit null in JSON.
- R9. A field the wire never sent, or a JSON key that is missing, takes the proto3 default and is not a violation, unless a `NotNull` constraint applies and absence is observable (R8). A plain proto3 scalar is never flagged, because its absence is not visible on the wire.
- R10. Repeated and map fields that are absent or null are coerced to empty and are never violations.
- R11. An explicit null passed to a builder or record constructor for a non-`@Nullable` component is rejected, whether or not the field has a constraint option. On JSON decode, an explicit null is rejected only for a not-null constrained field; for any other field it keeps the proto3 meaning (the default), so protobuf JSON conformance holds.
- R12. Truncated, hostile and limit-breaching input stays a protocol error and is not reported as a violation.
- R13. JSON paths come from Jackson 3's mapping exceptions. Files with `jackson = false` get wire-side violations only.
- R14. Decode collects every violation in a message, up to a fixed maximum, then reports that the list was truncated. Field paths on proto wire decode are optional, kept only if they meet the performance bar. Violations without a path remain valid.

**Quality bars**

- R15. Decode of valid input stays within range of protobuf-java throughput and of the strategy's 20% allocation bar. Decode of violating input may be slower but must not balloon memory or time, which the collection maximum bounds. This bounds R14.
- R16. Builder, constructor, wire decode and JSON decode all throw the same `ConstraintViolationException` type for these failures.
- R17. A file with `jackson = false` gets the same constructor and builder rejection and the same wire-decode violations, and therefore needs `jakarta.validation-api` on its classpath.

### Acceptance Examples

- AE1. **Covers R8, R9, R11.** Given `Pet.addedAt` is marked not-null and `Pet.name` is not, when a wire message omits both, decode reports a violation for `addedAt` and `name` is `""`. When a JSON body sends `"name": null`, `name` is `""`. When it sends `"addedAt": null`, decode reports a violation. A builder given `name(null)` throws.
- AE2. **Covers R9, R10.** Given a proto3 `string name` and a repeated `tags` both marked not-null, when both are absent on the wire, decode reports no violation, `name` is `""` and `tags` is empty.
- AE3. **Covers R6, R13.** Given a JSON body with an unparseable UUID in `id`, when decoded through Jackson, a `ConstraintViolationException` is thrown naming `id`.
- AE4. **Covers R12.** Given a truncated wire message, decode fails as a protocol error, not as a `ConstraintViolationException`.
- AE5. **Covers R4.** Given a file with no constraint options, the generated records carry no Jakarta constraint annotations; only the constructor's null rejection differs from today.
- AE6. **Covers R14.** Given a wire message with 1,000 bad fields, decode reports at most the collection maximum of violations, marks the list truncated, and allocation stays bounded.

### Scope Boundaries

**Deferred for later**

- Running validation inside the codec or marshaller, including a gRPC interceptor.
- Validation groups and the less common built-ins (`Digits`, `DecimalMin`/`DecimalMax`, `Negative`, `AssertTrue`/`AssertFalse`).
- Removing the `jackson = false` opt-out so the JSON surface is always on. The project is already on Jackson 3, and validation does not depend on this.
- Create-vs-stored shape: the derived projection, its server-owned marker, and how it interacts with not-null on `id`.
- Strict handling of a missing JSON key on a not-null field. It would be stricter than proto3 JSON.

### Dependencies / Assumptions

- `jakarta.validation-api` becomes a dependency of the module that throws the exception. Assumed acceptable. The alternatives (scoping the throw to constraint-using files, or an opt-in module) were not chosen.
- The project is on Jackson 3 (`tools.jackson`) with `jackson-annotations` 2.21, so no Jackson 2 dependency exists.
- gRPC status mapping (invalid argument vs. protocol error) is the host's job. Violation types must be distinguishable enough to support it.

### Outstanding Questions

**Deferred to Planning**

- The exact option names and shape, and how `@Pattern` flags and `@Size` bounds are expressed (resolved in U3).
- How not-null is expressed for a message field that is already `@Nullable` in the record today (resolved in U3).
- Whether wire field paths ship by default or behind an opt-in (resolved by the benchmark in U8).
- Whether invalid UTF-8 in a string field should be a field violation rather than a protocol error (today `InvalidProtocolBufferException`).
- README migration note: R17 makes `jakarta.validation-api` a dependency for every user (U7).

### Sources / Research

- `options/src/main/proto/recordbuf_options.proto`: existing field options and how they ride the descriptor.
- `samples/petstore/src/main/proto/petstore/v1/petstore.proto`: `Pet.id` and the create case.
- `samples/petstore/src/main/java/io/github/bijnagte/petstore/rest/PetController.java`: the controller overwrites any client id on create.
- `samples/petstore/src/main/java/io/github/bijnagte/petstore/rest/RestExceptionHandler.java`: the single handler that would accept the new exception.
- `samples/petstore/build/generated/sources/proto/main/recordbuf/io/github/bijnagte/petstore/model/Pet.java`: the compact constructor coercion and `@Nullable` components.
- `gradle/libs.versions.toml`: Jackson 3.1.8 and `jackson-annotations` 2.21 pins.
- `STRATEGY.md`: performance and hardening tracks, and the "limited to models" non-goal.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **The exception and its pieces live in `:recordbuf-runtime`.** Generated code calls only runtime, and the builder, constructor and wire decode all throw. The runtime gains `api(jakarta.validation-api)`. A new module was rejected because every user already needs this on the decode path (R17), so a separate module only adds a coordinate.
- KTD2. **One `ConstraintViolation` implementation, one `Path` implementation, one collector.** The collector is a small mutable object created lazily on the first violation, so valid input allocates nothing. It holds at most a fixed maximum (start at 100) and a truncated flag. The exception message names the count and whether it was truncated.
- KTD3. **Violation metadata is the constraint's own vocabulary.** The violation carries property path, message, a message template naming the annotation (for example `jakarta.validation.constraints.NotNull.message`), and invalid value where known. Hibernate Validator results and recordbuf violations then look alike to a handler. The root bean is unavailable at decode time; `getRootBean` returns null and `getRootBeanClass` names the record.
- KTD4. **Protocol errors stay `IOException`.** The decode paths already separate protocol failure (`InvalidProtocolBufferException`, limit breaches) from value failure. Only value failures, JSON type mismatches and not-null violations feed the collector. A wire-type mismatch is not a violation; it becomes an unknown field. After a collected failure the decoder continues to the end of the message; a protocol error aborts at once and discards the collector.
- KTD5. **Presence is read before defaulting.** The decode arm for a not-null message field, WKT field (`Instant`, `Duration` and similar, which default to `EPOCH` or zero in the record) or `optional` scalar checks the builder's null default before the constructor normalizes it. Plain proto3 scalars are never checked (R9).
- KTD6. **A generated null-normalizing `@JsonCreator` on every Jackson-enabled record.** Today the compact constructor turns a JSON null into the default, which is the same place a user's `null` arrives. Only oneof records emit a `@JsonCreator` today (`Pet` has one, `Order` none). Every Jackson-enabled record gains a creator factory: an unconstrained field's null becomes its proto3 default, a not-null constrained field's null becomes a violation, and then the canonical constructor (which rejects null) is called. `Nulls.AS_EMPTY` is rejected because it gives no proto3 default for `Instant`, enums or messages.
- KTD7. **Constraint options reuse the `java_type` machinery.** Field options in `options/src/main/proto/recordbuf_options.proto`, read by tag in `ModelLoader`, carried on `Field`, emitted by `RecordSourceMapping`. A file with no constraint option gets no annotations (R4); the same file still gets constructor rejection (R16).
- KTD8. **Constraint option shape: one `recordbuf.constraints` message-valued option per field.** It holds typed members (`not_null`, `not_blank`, `size{min,max}`, `pattern{regexp,flags}`, `email`, `positive`, `past`, `future`, `valid`, and numeric `min`/`max`) with optional per-constraint `message`. One extension tag keeps the field-option namespace small and makes later annotations additive. The plugin reads it by tag without linking the proto, like the other options. If reading a nested message from unknown fields proves awkward, planning falls back to one tag per constraint; U3 decides after a spike and records the choice.
- KTD9. **Collect, don't throw at the first.** The wire decoder records a violation and continues with a default or null so later fields are still checked. Violating decode builds no record: after the last field, a non-empty collector throws.

### High-Level Technical Design

*Directional guidance, not implementation specification.*

```mermaid
flowchart TB
  W[proto wire bytes] --> D[generated decoder]
  J[JSON body] --> K[Jackson 3 + recordbuf module]
  C[builder / constructor call] --> R[record compact constructor]
  D -->|value, not-null| X[Collector, bounded]
  D -->|wrong wire type| U[unknown-field carrier]
  K -->|mapping exception, null on not-null| X
  R -->|null on non-Nullable| X
  X -->|non-empty| E[ConstraintViolationException]
  D -->|protocol error| P[IOException, unchanged]
  D -->|valid| REC[record]
  K -->|valid| REC
  REC --> V[host calls Validator: annotations from options]
  V -->|violations| E2[ConstraintViolationException]
  E --> H[framework handler]
  E2 --> H
```

Decode never reaches the host's `Validator`; the host runs it on the finished record, and both routes end in the same exception type for one handler.

### Assumptions

- `jakarta.validation-api` 3.1.x and Hibernate Validator 9.x with an Expression Language implementation are used for the API and for tests. Versions are pinned in `gradle/libs.versions.toml` during U1 and U9.
- Jackson 3 wraps an exception thrown from a `@JsonCreator` during deserialization; U6 confirms how and unwraps it. If it cannot be unwrapped cleanly, U6 adds a `DeserializationProblemHandler` in the recordbuf module.
- Spring Boot's validation starter is available in the petstore sample (it already uses Spring Boot with the Jackson 3 line).

### Sequencing

U1 first. U2, U3 and U5 follow, and U5 needs U1 and U3's field model only for not-null flags. U4 needs U3. U6 needs U1, U2 and U5. U7 needs U3 to U6. U8 is optional and last.

```mermaid
flowchart TB
  U1 --> U2
  U1 --> U5
  U3 --> U4
  U3 --> U5
  U2 --> U6
  U5 --> U6
  U4 --> U7
  U6 --> U7
  U5 --> U8
```

### Deferred Implementation Notes

- Whether the Jackson path should translate through an exception unwrap or a problem handler (U6).
- The collection maximum's final value, set from the violating-input benchmark (U8).
- How `@Pattern` flags map from the option to the annotation's flag enum (U3).

---

## Implementation Units

### U1. Runtime violation model

**Goal:** Ship the `ConstraintViolationException` plumbing the rest builds on: violation, property path, bounded collector, and the exception that carries them.

**Requirements:** R6, R14, R16.

**Dependencies:** none.

**Files:**
- `gradle/libs.versions.toml` (add `jakarta-validation-api`)
- `runtime/build.gradle.kts` (add `api(libs.jakarta.validation.api)`)
- `runtime/src/main/java/bijnagte/recordbuf/runtime/validation/` (new: `Violations`, `RecordViolation`, `RecordPath`, `ViolationCollector`)
- `runtime/src/main/java/bijnagte/recordbuf/runtime/validation/package-info.java` (`@NullMarked`)
- `runtime/src/test/java/bijnagte/recordbuf/runtime/validation/ViolationCollectorTest.java`

**Approach:** The collector is created on first violation and reused for the whole decode; `throwIfAny` builds the exception. Path nodes use `jakarta.validation.Path`'s contract; nested paths are built outward as decode unwinds (U5). The message template is the annotation's `message` key. Respect the project's `-Werror`, NullAway and Checkstyle gates; document public types for doclint.

**Patterns to follow:** `runtime/src/main/java/bijnagte/recordbuf/runtime/format/FormatRegistry.java` for small, static, dependency-light runtime helpers; `runtime/src/main/java/bijnagte/recordbuf/runtime/DecodeLimits.java` for bounds.

**Test scenarios:**
- Happy path: adding two violations then `throwIfAny` throws one exception whose `getConstraintViolations()` has both, with the right path and message template.
- Edge: no violations, `throwIfAny` is a no-op and allocates no collector state.
- Edge: adding the maximum plus one violations keeps exactly the maximum and sets the truncated flag in the message.
- Edge: a path built through a nested message and a list index renders like a Hibernate Validator path (`items[2].name`).
- Error: a violation with a null invalid value is accepted and reports null.

**Verification:** `./gradlew :recordbuf-runtime:build` passes (including Checkstyle, Spotless and NullAway).

### U2. Reject null in builder and constructor

**Goal:** A null passed to a builder or record constructor for a non-`@Nullable` component throws, with or without a constraint option, in every file including `jackson = false` ones.

**Requirements:** R11, R16, R17.

**Dependencies:** U1.

**Files:**
- `generator/src/main/java/bijnagte/recordbuf/plugin/writer/RecordSourceMapping.java` (compact constructor and builder emission)
- `generator/src/test/java/bijnagte/recordbuf/plugin/writer/` (new `NullRejectionEmissionTest.java`)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/validation/NullRejectionTest.java` (new)
- `docs/known-findings.md` only if a conformance gap appears

**Approach:** Replace the per-field `x = x == null ? default : x` with a violation add for non-collection, non-`@Nullable` components, then a single throw at the end of the compact constructor. Collections keep coercion (R10). Presence-tracked, `optional` and oneof components stay nullable and are skipped, as today. KTD6 keeps JSON null working for unconstrained fields: this unit emits the null-normalizing `@JsonCreator` on every Jackson-enabled record (extending the existing oneof creator), and U6 translates the exceptions.

**Execution note:** Start by pinning today's JSON null conformance cases with a failing-then-passing check, so the constructor change cannot silently regress them.

**Patterns to follow:** the existing compact constructor in `RecordSourceMapping`, `docs/solutions/design-patterns/builder-carrier-chunked-decode-for-wide-messages.md` (the constructor is the carrier terminus for wide messages).

**Test scenarios:**
- Happy path: `Pet.builder().name("x").build()` succeeds; unset scalar components keep defaults.
- Error: `Pet.builder().name(null)` and `new Pet(null, ...)` throw `ConstraintViolationException` naming the component.
- Error: two null components in one constructor call collect both violations (R14).
- Edge: a record in a `jackson = false` file rejects null the same way (R17).
- Edge: repeated and map components given null are coerced to empty, not rejected (R10).
- Integration: a Jackson record without a oneof deserializes `{"name": null}` through the new creator to `name == ""`.
- Integration: wide message decode through the builder carrier is unchanged for valid input (existing corpus goldens still pass).

**Verification:** `./gradlew :recordbuf-generator:test :recordbuf-fixtures:test` green with no golden changes.

### U3. Constraint options and field model

**Goal:** Declare the constraint options, read them, validate them, and carry them on the model; turn Jakarta output on per file when one is used.

**Requirements:** R1, R2, R4, R5.

**Dependencies:** none (parallel with U1, U2).

**Files:**
- `options/src/main/proto/recordbuf_options.proto` (new field-option extension, tag from 50013 up)
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java` (read by tag; applicability checks)
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/Field.java` (constraint carrier)
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoFile.java` (file-level `usesConstraints`)
- `generator/src/test/java/bijnagte/recordbuf/plugin/model/ConstraintOptionLoadTest.java` (new)

**Approach:** Spike KTD8's nested-message option first and record the choice. A constraint on an inapplicable type fails generation with a message naming the field, as `java_type` misuse does (for example `Size` on an `int32`, `Email` on a non-string). `@Valid` applies only to message fields. A message-typed `NotNull` records a presence requirement for U5. A file is "constraint-using" when any field carries one.

**Patterns to follow:** `ModelLoader`'s `java_type` reading and its error messages; `docs/solutions/design-patterns/recordbuf-java-type-format-fields.md`.

**Test scenarios:**
- Happy path: each everyday constraint in R1 loads onto the field with its parameters.
- Edge: `Size{min:1}` with no max, and `Pattern` with flags, load correctly.
- Error: `Email` on an `int32` field, `Valid` on a scalar, `Positive` on a string each fail generation with a field-named message.
- Edge: a file with no constraint option reports `usesConstraints == false`.
- Edge: constraints on a oneof member and on a repeated field load.

**Verification:** `./gradlew :recordbuf-generator:test` green.

### U4. Emit Jakarta annotations on records

**Goal:** Constrained fields carry the matching annotations on the generated record components.

**Requirements:** R3, R4.

**Dependencies:** U3.

**Files:**
- `generator/src/main/java/bijnagte/recordbuf/plugin/writer/RecordSourceMapping.java` (annotation emission)
- `generator/src/main/java/bijnagte/recordbuf/plugin/types/TypeRefs.java` (Jakarta annotation refs)
- `fixtures/src/main/proto/validation.proto` (new; package `bijnagte.recordbuf.fixture.validation`)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/validation/ConstraintAnnotationTest.java` (new, structural reflection)

**Approach:** Emit constraint annotations through the existing annotation AST; the renderer already places Javadoc before annotations. List and map element constraints use type-use placement where the annotation allows it. The generated per-package `package-info` remains `@NullMarked`; files without constraints get no annotations (AE5).

**Patterns to follow:** how `@JsonProperty` and `@Nullable` are placed on components; `docs/plans/2026-11-12-001-refactor-ast-annotations-plan.md`.

**Test scenarios:**
- Happy path: reflection on the fixture record shows each annotation with the declared parameters on the right component.
- Covers AE5. A file without constraints carries no Jakarta constraint annotations.
- Integration: a Hibernate Validator `Validator` on a fixture record reports the expected violations for a bad record and none for a good one.
- Edge: `@Valid` cascades into a nested message.

**Verification:** `./gradlew :recordbuf-fixtures:test` and `spotlessCheck` green, generated `.rec` output Checkstyle-clean.

### U5. Wire decode violations

**Goal:** Wire decode reports value-level failures, type mismatches and not-null violations as collected violations, leaving protocol errors alone.

**Requirements:** R6, R7, R8, R9, R10, R12, R14, R15, R16.

**Dependencies:** U1, U3.

**Files:**
- `generator/src/main/java/bijnagte/recordbuf/plugin/writer/CodecSourceMapping.java` (decode arms, narrow and wide paths)
- `runtime/src/main/java/bijnagte/recordbuf/runtime/Decoder.java` and `runtime/src/main/java/bijnagte/recordbuf/runtime/Wire.java` (wrong-wire-type signalling, if needed)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/validation/WireViolationTest.java` (new)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/validation/ProtocolErrorTest.java` (new)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/validation/WireTypeMismatchTest.java` (new)
- `docs/known-findings.md` (record the wire-type misread until this unit lands)

**Approach:** A parse failure in a format field arm (the registry `parse` call) is caught and added to the collector instead of propagating. A known field number with an unexpected wire type goes to the unknown-field carrier, as protobuf-java does; today the decoder switches on field number alone and misreads it, so this is also a parity fix. After the loop, a non-empty collector throws; the not-null check reads presence before defaulting (KTD5). The collector is allocated lazily so the valid path adds no allocation. Both the narrow local-variable path and the wide builder-carrier path share one helper; do not add try/catch inside a hot arm that is not already throwing-capable, and keep generated methods under the HotSpot size limits (see the huge-methods note) by sharing helpers.

**Execution note:** Add the violating-input and valid-input cases to the benchmark first (U8's harness) so each change here is measured against the bar.

**Patterns to follow:** `formatParse` in `CodecSourceMapping`; the chunking rules in `docs/solutions/performance-issues/hotspot-huge-methods-in-generated-codecs.md` and `docs/solutions/design-patterns/builder-carrier-chunked-decode-for-wide-messages.md`.

**Test scenarios:**
- Covers AE1. A wire message omitting a not-null WKT field reports a violation; omitting an unconstrained one keeps the default.
- Covers AE2. An absent not-null plain proto3 scalar and an absent not-null repeated field report no violation.
- Error: an unparseable UUID in a format field reports a violation naming the field and the bad value.
- Edge: a known field number with an unexpected wire type is kept as an unknown field, re-emits on encode, and matches protobuf-java's parse of the same bytes.
- Edge: a message with three bad fields reports all three; a nested message's violation reports a nested path only if U8 shipped, otherwise a field-level one.
- Covers AE4. A truncated message throws the existing protocol error, not a violation; a limit breach likewise.
- Covers AE6. Bounded: many bad fields stop at the maximum with the truncated flag.
- Integration: wide-message decode of valid input still round-trips against the corpus goldens.

**Verification:** `./gradlew :recordbuf-fixtures:test` green, no golden changes, JaCoCo gate unchanged. The gate measures runtime classes through fixtures tests only, so the collector's truncation and path branches must be exercised from fixtures, not just from U1's runtime unit tests.

### U6. JSON decode violations

**Goal:** Jackson 3 decode reports mapping failures and not-null nulls as the same collected exception with JSON paths.

**Requirements:** R6, R7, R8, R11, R13, R16.

**Dependencies:** U1, U2, U5.

**Files:**
- `json/src/main/java/bijnagte/recordbuf/json/RecordbufJsonModule.java`
- `json/src/main/java/bijnagte/recordbuf/json/` (new `ViolationTranslator` or a `DeserializationProblemHandler`)
- `json/src/test/java/bijnagte/recordbuf/json/ViolationTranslationTest.java` (new)
- `fixtures/src/test/java/bijnagte/recordbuf/fixture/validation/JsonViolationTest.java` (new)

**Approach:** Translate Jackson's mapping exceptions (with their path references) into collector entries, and unwrap a violation thrown from the constructor. An explicit JSON null on a not-null constrained field becomes a violation; on any other field it stays the default (KTD6, R11). Files with `jackson = false` do not use this unit (R13). Collect across fields where Jackson allows continuing after a failure; where it cannot, report the first and say so in the message.

**Patterns to follow:** the existing format deserializer pair (`json/src/main/java/bijnagte/recordbuf/json/FormatDeserializer.java`) and `docs/solutions/design-patterns/recordbuf-jackson-json-surface.md`.

**Test scenarios:**
- Covers AE3. An unparseable UUID in JSON yields a violation naming `id`.
- Covers AE1. `"name": null` leaves `name` empty; `"addedAt": null` on a not-null field yields a violation.
- Error: a string where a number is expected yields a type-mismatch violation with the property path.
- Edge: nested object failure reports a dotted path; a list element failure reports an indexed path.
- Integration: the proto3 JSON conformance suite (`fixtures/src/test/java/bijnagte/recordbuf/fixture/conformance/JsonCoreConformanceTest.java`, `JsonWktConformanceTest.java`) still passes unchanged.

**Verification:** `./gradlew :recordbuf-json:test :recordbuf-fixtures:test` green with all conformance cases passing.

### U7. Petstore demonstration and documentation

**Goal:** Show the feature end to end in the sample and document it.

**Requirements:** R1, R3, R6, R16.

**Dependencies:** U4, U6.

**Files:**
- `samples/petstore/src/main/proto/petstore/v1/petstore.proto` (a few constraints)
- `samples/petstore/src/main/java/io/github/bijnagte/petstore/rest/RestExceptionHandler.java` (one handler for `ConstraintViolationException` from both decode and `Validator`)
- `samples/petstore/src/main/java/io/github/bijnagte/petstore/rest/PetController.java` (`@Valid` on the request body)
- `samples/petstore/src/main/java/io/github/bijnagte/petstore/grpc/` (new server interceptor or Spring gRPC exception handler mapping `ConstraintViolationException` to `INVALID_ARGUMENT`)
- `samples/petstore/src/test/java/` (a web test posting a bad body)
- `README.md` (options table and bindings section), `CONCEPTS.md` (violation, constraint vocabulary), `docs/known-findings.md` (JSON null and WKT presence notes)

**Approach:** `Pet.id` stays unconstrained because of the create case; that interaction is the deferred follow-on, so no constraint is placed on it. The sample's gRPC path is shown calling a `Validator` itself (recordbuf does not). grpc-java does not map a runtime exception from request parsing to `INVALID_ARGUMENT`, so the sample adds an interceptor or Spring gRPC exception handler that does, carrying the violations in the status details.

**Test scenarios:**
- Happy path: a valid pet posts and returns 200.
- Error: a bad pet returns a 400 problem detail listing every violation with field names.
- Error: a gRPC request with a bad field returns `INVALID_ARGUMENT` with the violations in the status details, through the new interceptor.

**Verification:** `./gradlew build` for the whole workspace, including the sample's tests.

### U8. Wire field paths and the violating-input benchmark (optional, benchmark-gated)

**Goal:** Add paths to wire violations only if they stay within the performance bar, and set the collection maximum from measurement.

**Requirements:** R14, R15.

**Dependencies:** U5.

**Files:**
- `benchmarks/src/jmh/java/bijnagte/recordbuf/benchmarks/` (new `ViolationBenchmark.java`; valid-input cases in `ConformanceBenchmark.java` and `SmallMessageBenchmark.java`)
- `generator/src/main/java/bijnagte/recordbuf/plugin/writer/CodecSourceMapping.java`
- `benchmarks/results/` (recorded runs)

**Approach:** Measure the valid-input decode before and after U5, then with paths. Build paths lazily from the field number and nesting only when a violation is added; if the valid path regresses, ship paths as an opt-in or not at all. Set the maximum from the violating-input run so memory stays flat. Record the decision in `docs/solutions/`.

**Test scenarios:**
- Benchmark: valid-input decode throughput and bytes per operation within the bar.
- Benchmark: violating-input decode bounded in time and allocation as violations grow.
- Happy path (if shipped): a nested wire violation reports a nested path matching the JSON form.

**Verification:** `./gradlew :recordbuf-benchmarks:profile -Pbench=ConformanceBenchmark.decode` and the new violation benchmark within range; results saved under `benchmarks/results/`.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Build, tests, checkstyle, spotless, coverage | `./gradlew build` | every unit |
| Format | `./gradlew spotlessApply` before commit, `./gradlew spotlessCheck` | every unit |
| Generator and options | `./gradlew :recordbuf-generator:test` | U2, U3 |
| Compatibility and conformance | `./gradlew :recordbuf-fixtures:test` | U2, U4, U5, U6 |
| Coverage gate | `./gradlew :recordbuf-fixtures:jacocoTestCoverageVerification` | U2 to U6 (LINE 0.8, BRANCH 0.7, do not lower) |
| Regenerate and round-trip a sample | `./gradlew :recordbuf-generator:installDist`, then generate a sample `.proto` | any codegen change |
| Performance | `./gradlew :recordbuf-benchmarks:profile -Pbench=ConformanceBenchmark.decode` and the violation benchmark | U5, U8 |
| Docs | `./gradlew javadoc` (doclint) | U1 and public API in other units |

## Definition of Done

**Global**
- `./gradlew build` is green.
- No existing golden file's content changed; any seeded golden is new.
- The JaCoCo minimums are unchanged.
- Valid-input decode is within the performance bar; violating input is bounded.
- Every proto3 JSON conformance case that passed before still passes.
- README, CONCEPTS.md and the petstore sample reflect the feature.

**Per unit**
- U1: violation, path, collector and exception exist, tested, doclint-clean.
- U2: builder and constructor reject null, with `jackson = false` covered.
- U3: constraint options load, validate and fail loudly on misuse.
- U4: annotations appear on records; files without constraints carry none.
- U5: wire violations collected, protocol errors untouched.
- U6: JSON violations collected with paths; conformance unchanged.
- U7: the petstore returns field-level errors from one handler.
- U8: the path decision and the collection maximum are recorded with benchmark evidence.

