---
title: JDK Type Formats - Plan
type: feat
date: 2026-11-29
topic: jdk-type-formats
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-plan-bootstrap
execution: code
---

# JDK Type Formats - Plan

## Goal Capsule

- **Objective:** Make `(recordbuf.java_type) = "<JDK class>"` work out of the box for the JDK data types APIs commonly carry, with no registration code, by shipping built-in formats and a generic enum fallback in the runtime.
- **Product authority:** This Product Contract, confirmed at the scoping checkpoint. `STRATEGY.md` (domain-model ergonomics track) bounds scope: models and codecs only.
- **Open blockers:** None.
- **Done when:** `./gradlew build` is green with the coverage gate unchanged; every built-in format and the enum fallback round-trips on all five golden adapters; the JSON Schema bridge emits hints for the known types; the docs list the supported types.

---

## Product Contract

### Summary

Add built-in `Format<T>` implementations to `recordbuf-runtime` for common JDK types, plus a registry fallback that formats any enum by constant name. The existing `java_type` mechanism is unchanged: the wire stays a proto3 string, every surface carries the string form, and only the record component is typed. The JSON Schema bridge gains a small hint table so these fields get `format` / `pattern` / `enum` keywords instead of a bare `string`.

### Problem Frame

`java_type` shipped with only `UUID` and `URI`. Every other JDK type an API commonly carries (money amounts, dates, zones, locales, enums such as weekdays) is still a bare `String` in the record, or needs the user to hand-write and register a `Format`. Those hand-written formats are where the JDK's lenient parsers bite: `Locale.forLanguageTag` turns garbage into the root locale, `TimeZone.getTimeZone` turns unknown ids into GMT, `InetAddress.getByName` does DNS lookups. A built-in, strict, tested format per type removes that repeated work and that class of silent corruption.

### Requirements

**Built-in formats**

- R1. These types resolve with no registration: `java.math.BigDecimal`, `java.math.BigInteger`, `java.util.Locale`, `java.util.Currency`, `java.nio.charset.Charset`, `java.util.regex.Pattern`, `java.time.ZoneId`, `java.time.ZoneOffset`, `java.util.TimeZone`, `java.time.LocalDate`, `java.time.LocalTime`, `java.time.LocalDateTime`, `java.time.OffsetDateTime`, `java.time.ZonedDateTime`, `java.time.Instant`, `java.time.Duration`, `java.time.Period`, `java.time.Year`, `java.time.YearMonth`, `java.time.MonthDay`.
- R2. Any `enum` type resolves with no registration: the string form is the constant's `name()`, parsed case-sensitively. This covers `java.time.DayOfWeek` and `java.time.Month`.
- R3. Parsing is strict. Garbage input throws; it never falls back to a default value (root locale, GMT, zero). The empty string is a present, unparseable value for every type, as today.
- R4. Each format's string form round-trips its value exactly (value-equal), including `BigDecimal` scale. Temporal forms are ISO-8601 and always carry seconds, so they stay valid for strict ISO and RFC 3339 consumers.
- R5. Parse hardening: `BigInteger`, `BigDecimal` and `Pattern` reject input over a documented length cap; `Pattern` converts a `StackOverflowError` from a deeply nested expression into a parse failure.
- R6. `Pattern` carries only the regular expression; flags are not represented. This is documented, not an error.

**JSON Schema hints**

- R7. For known types the JSON Schema bridge emits extra keywords next to `type: string`: `format` for `UUID` (`uuid`), `URI` (`uri`), `LocalDate` (`date`), `Instant` and `OffsetDateTime` (`date-time`), `Duration` and `Period` (`duration`), `Pattern` (`regex`); a digits `pattern` for `BigInteger` and `BigDecimal`; an `enum` list for `DayOfWeek` and `Month`. Types with no valid keyword (for example `LocalDateTime`, `LocalTime`, which have no offset) stay a plain string. An unknown or user type is unchanged.

**Custom formats**

- R8. `Format` gains a factory that builds a format from a type, a parser and a renderer, so a custom format is one line. Existing `Format` implementations and `ServiceLoader` providers keep working, and an explicit `register` or a provider overrides a built-in.

### Scope Boundaries

**In scope:** the runtime formats and registry changes (R1 to R6, R8); the generator's JSON Schema hints (R7); fixtures and goldens; a check that string-only constraints cannot land on a non-`String` format field; docs.

**Out of scope**

- GraphQL: format fields stay `String`. Custom scalars (`Date`, `BigDecimal`) would touch the whole GraphQL runtime.
- Avro logical types (`date`, `decimal`, `time-millis`): format fields stay plain nullable strings, so the schema does not change.
- Native `google.type.Date`, `Money`, `TimeOfDay`, `DayOfWeek` messages: they need new wire shapes. A separate decision.
- A numeric or bytes wire shape for any of these types: the wire stays a string.
- `InetAddress` (hostname parsing does DNS lookups), `URL` (`equals` does network resolution), `Path` and `File` (platform-dependent), legacy `Date`, `Calendar` and `java.sql.*` (`Instant` replaces them).
- Generator-side validation of the named type: the consumer classpath stays the authority.

**Deferred to Follow-Up Work**

- GraphQL scalars for the temporal and decimal types.
- Avro logical-type mapping, opt-in.
- Native `google.type.*` mapping.

### Dependencies / Assumptions

- The registry seeds from `ServiceLoader` at class init; built-ins must be visible before that loop so a provider can override them.
- The fixtures module is the execution data for the JaCoCo gate over runtime classes, so every built-in must be exercised there, not only in runtime unit tests.
- Jackson, wire and Avro surfaces already convert through `FormatRegistry` by declared `Class`, and the validation layer already catches `RuntimeException` from `parse` (`ViolationCollector`, `FormatDeserializer`). New formats need no surface changes.

### Sources / Research

- `runtime/src/main/java/bijnagte/recordbuf/runtime/format/{Format,FormatRegistry,UuidFormat,UriFormat}.java`: the contract, the `ServiceLoader` seeding, the two existing built-ins.
- `docs/plans/2026-11-27-004-feat-java-type-format-fields-plan.md` and `docs/solutions/design-patterns/recordbuf-java-type-format-fields.md`: the mechanism this plan extends. Note the solutions note says the fixture is `fixtures/src/main/proto/format.proto` (package `...fixture.javatype`), not the test path the older plan gives.
- `fixtures/src/main/proto/format.proto`, `fixtures/src/test/java/bijnagte/recordbuf/fixture/javatype/{FormatCases,FormatFieldTest,UlidFormat}.java`, `fixtures/src/test/resources/golden/javatype/`: the fixture family and golden layout to copy.
- `generator/src/main/java/bijnagte/recordbuf/plugin/writer/JsonSchemaGenerator.java` (`scalar(...)` treats every format field as plain `string`), `JsonSchemaConstraints.java`, `bridge/JsonSchemaVersion.java` (2020-12 only, so `format: "duration"` is valid).
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java` (`java_type` validation; string-only constraint checks near the `constraintMisuse` calls).
- `site/docs/reference/options.md` (Format fields), `site/docs/reference/json-schema.md`, `CONCEPTS.md` (Format, Format registry).
- External research was not run: the mechanism is settled and strong locally, and the JDK parse behaviors below are documented JDK API contracts.

---

## Planning Contract

### Key Technical Decisions

- **KTD1. Built-ins register directly in the registry, not through 20 service entries.** `ServiceLoader` needs one public class and one services line per type, so 20 types would mean 20 classes. Instead a `BuiltInFormats` holder builds each format with `Format.of(...)` and the registry seeds from it first, then from `ServiceLoader`, so a provider overrides a built-in. `UuidFormat` and `UriFormat` keep their classes and services entries (public, already documented) and stay as they are. Rejected alternative: a second multi-format SPI, which widens the public contract for no user gain.
- **KTD2. Enum fallback lives in `FormatRegistry.format(Class)`.** On a miss, if `type.isEnum()`, build an `EnumFormat` (`name()` out, `Enum.valueOf` in), cache it, return it. Generated code and the Jackson/Avro/Interop surfaces already key by `Class`, so nothing else changes. A non-enum miss still fails loud with today's message. Names are case-sensitive and exact, so the string form matches the Java constant and the proto3 JSON convention.
- **KTD3. Temporal formats render through the ISO `DateTimeFormatter` constants, not `toString()`.** `LocalTime.toString()` drops zero seconds (`10:15`), which is valid ISO-8601 but not RFC 3339, and would make the schema `format` hints lie. The ISO formatters always print seconds and print nanos only when non-zero. Parse uses the same formatter, which also accepts the shorter forms on input. `Duration`, `Period`, `Year`, `YearMonth`, `MonthDay` use `toString()` and `parse`, whose output is already canonical.
- **KTD4. Strictness rules per type (the planning-time findings to honor).**
  - `Locale`: BCP 47 language tag through the strict `Locale.Builder.setLanguageTag` path, which throws on ill-formed input. `forLanguageTag` is not used because it never throws. The empty string must be rejected explicitly, since the builder would accept it and return the root locale. `und` is valid and is the root locale.
  - `TimeZone`: parsed through `ZoneId.of` (strict) then `TimeZone.getTimeZone(ZoneId)`, never `TimeZone.getTimeZone(String)`. Rendered as `toZoneId().getId()`, so legacy short ids normalize; documented. `ZoneId` is the recommended type.
  - `BigDecimal` and `BigInteger`: the JDK constructors accept non-ASCII digits and a leading `+`; the format requires ASCII digits and an optional `-`, plus the length cap (R5). `BigDecimal` renders with `toString()` (scientific form allowed) so scale round-trips and a huge exponent cannot force a giant `toPlainString()` allocation. The cap value is an implementation decision, recorded in the javadoc.
  - `Pattern`: render `pattern()`, parse `Pattern.compile`; apply the length cap and catch `StackOverflowError` (an `Error`, so the surfaces' `RuntimeException` handling would miss it).
  - `Currency` renders `getCurrencyCode()`; `Charset` renders `name()` and parses aliases through `Charset.forName`, whose exceptions are `IllegalArgumentException` subtypes.
- **KTD5. JSON Schema hints come from a small generator-side table keyed by FQCN.** This reverses the earlier "no type catalog in the plugin" stance, deliberately and only for schema output; codecs and records still carry no type knowledge. The table is `FQCN → keyword set` (`format`, `pattern`, or `enum`). Hints exist only where valid: `LocalTime` and `LocalDateTime` have no offset, so `time` and `date-time` would be wrong, and `ZonedDateTime` renders a bracketed zone id that is not RFC 3339, so all three stay plain strings. `DayOfWeek` and `Month` get an `enum` list the generator knows statically. The hint merges with any applicable string constraints already applied by `JsonSchemaConstraints`.
- **KTD6. String-only constraints must not land on a non-`String` format field.** `@Pattern`, `@Size`, `@NotBlank`, `@Email` on a record component of type `LocalDate` would fail at Jakarta validation time. The loader's `string` checks look at the proto kind, which stays `string`. Verify at implementation whether `ModelLoader` already excludes format fields; if not, reject the combination at load with the same `constraintMisuse` message style. `not_null` stays valid.
- **KTD7. The fixture's unregistered-type case moves off `Duration`.** `FormatFields.dur` uses `java.time.Duration` as the "no format registered" case; R1 registers it. Change that field's named type to a JDK class that is neither registered nor an enum (for example `java.util.concurrent.atomic.AtomicInteger`). The golden cases leave the field absent, so no golden content changes; `FormatFieldTest.unregistered_type_fails_loud_before_any_parsing` updates its asserted name. This is an edit to a `.proto` and a test, not to a golden, and the message text still names the type.

### Sequencing

U1 first (the `Format.of` factory, seeding order, enum fallback); U2 and U3 depend on it and are independent of each other. U4 (schema hints) is independent of the runtime. U5 (constraint check) is independent. U6 (fixtures) needs U1 to U3 and benefits from U4 landing first so the schema goldens, if any, include hints. U7 (docs) lands last.

---

## Implementation Units

| Unit | Title | Primary files | Depends on |
|---|---|---|---|
| U1 | Factory, seeding order, enum fallback | `runtime/.../format/{Format,FormatRegistry,EnumFormat,BuiltInFormats}.java` | none |
| U2 | Numeric, text and locale formats | `runtime/.../format/BuiltInFormats.java` (or a sibling holder) | U1 |
| U3 | Temporal and zone formats | `runtime/.../format/BuiltInFormats.java` (or a sibling holder) | U1 |
| U4 | JSON Schema hints | `generator/.../writer/JsonSchemaGenerator.java`, a new hint table | none |
| U5 | Constraint misuse on format fields | `generator/.../model/ModelLoader.java` | none |
| U6 | Fixtures and goldens | `fixtures/src/main/proto/format.proto`, `fixtures/src/test/.../javatype/*`, `fixtures/src/test/resources/golden/` | U1 to U3 |
| U7 | Docs | `site/docs/reference/options.md`, `site/docs/reference/json-schema.md`, `README.md`, `CONCEPTS.md`, solutions note | U1 to U6 |

### U1. Factory, seeding order, enum fallback

- **Goal:** `Format.of(type, parse, render)` exists; the registry seeds built-ins, then `ServiceLoader`, then serves enums on a miss.
- **Requirements:** R2, R8.
- **Files:** `runtime/src/main/java/bijnagte/recordbuf/runtime/format/Format.java`, `FormatRegistry.java`, new `EnumFormat.java` and `BuiltInFormats.java`; `runtime/src/test/java/bijnagte/recordbuf/runtime/format/FormatRegistryTest.java`.
- **Approach:** KTD1 and KTD2. `Format.of` returns a small package-private implementation; keep `wireBytes` overridable by an `of` overload or leave the default. The enum format is created lazily per type and cached in the same map, so `register` can still override it. Keep `@NullMarked` and the scoped `@SuppressWarnings("unchecked")` pattern the registry already uses.
- **Patterns to follow:** `UuidFormat`, and the existing registry test for discovery and override.
- **Test scenarios:**
  - An enum type (`DayOfWeek`) resolves with no registration; `format(MONDAY)` is `"MONDAY"`; `parse("MONDAY")` returns it.
  - `parse("monday")`, `parse("")` and `parse("FUNDAY")` throw; the empty string is not treated as absent.
  - A user-defined enum resolves and round-trips; an enum with constant-specific bodies resolves by its declared type.
  - A non-enum, non-registered type still fails with the existing message naming the type.
  - `register` for an enum type overrides the fallback; a `ServiceLoader` provider for a built-in type overrides the built-in.
  - `Format.of` builds a working format, and `type()` returns the given class.
- **Verification:** `./gradlew :recordbuf-runtime:test`.

### U2. Numeric, text and locale formats

- **Goal:** `BigDecimal`, `BigInteger`, `Locale`, `Currency`, `Charset` and `Pattern` resolve strictly.
- **Requirements:** R1, R3 to R6.
- **Files:** `runtime/src/main/java/bijnagte/recordbuf/runtime/format/BuiltInFormats.java` (or a numeric/text holder it delegates to); runtime tests alongside the registry test.
- **Approach:** KTD4. Ascii-digit validation precedes the JDK constructor for `BigInteger` and `BigDecimal`. `Pattern` parse wraps `PatternSyntaxException` (already an `IllegalArgumentException`) and converts `StackOverflowError`.
- **Test scenarios:**
  - `BigDecimal`: `"1.50"` keeps scale 2; `"1E+3"` round-trips; `"-0.0"`, a 40-digit value round-trip; `"+1"`, `"1,5"`, `"١٢٣"` (Arabic-Indic digits), `"NaN"`, `""` and an over-cap string throw.
  - `BigInteger`: a value beyond `long` round-trips; `"+5"`, `"0x1f"`, `"1.0"`, `""`, an over-cap digit string throw.
  - `Locale`: `"nl-NL"`, `"zh-Hant-TW"`, `"und"` round-trip; `"not_a_locale"`, `"nl_NL"` (underscore), `"x"` and `""` throw rather than returning the root locale.
  - `Currency`: `"EUR"` round-trips; `"XXY"` and `"eur"` throw.
  - `Charset`: `"UTF-8"` round-trips; the alias `"utf8"` parses to UTF-8 and renders as `"UTF-8"`; `"no-such-charset"` throws.
  - `Pattern`: a regex round-trips by `pattern()`; flags are dropped (assert it); `""` is rejected even though it compiles, to keep R3's empty-string rule uniform; an invalid expression, an over-cap pattern and a deeply nested `(((...` pattern throw `IllegalArgumentException`, not `StackOverflowError`.
- **Verification:** `./gradlew :recordbuf-runtime:test`.

### U3. Temporal and zone formats

- **Goal:** the `java.time` types, `ZoneId`, `ZoneOffset` and `TimeZone` resolve strictly with canonical ISO forms.
- **Requirements:** R1, R3, R4.
- **Files:** `runtime/src/main/java/bijnagte/recordbuf/runtime/format/BuiltInFormats.java` (or a temporal holder); runtime tests.
- **Approach:** KTD3 and KTD4. One shared `DateTimeException` to `IllegalArgumentException` translation is not required (both are `RuntimeException`), but keep messages naming the input.
- **Test scenarios:**
  - `LocalTime` `10:15` renders `"10:15:00"` and parses `"10:15"` back to an equal value; nanos render only when non-zero.
  - `LocalDate` round-trips including year 10000 (`+10000-01-01`) and negative years; `"2020-02-30"`, `"2020-1-1"`, `""` throw.
  - `Instant`, `OffsetDateTime`, `LocalDateTime`, `ZonedDateTime` (with a region id and a DST-gap value) round-trip value-equal; `OffsetDateTime` without an offset throws.
  - `Duration` (`PT1H30M`, negative, nanos), `Period`, `Year`, `YearMonth`, `MonthDay` round-trip; malformed text throws.
  - `ZoneId`: `"Europe/Amsterdam"`, `"UTC"`, `"+01:00"` round-trip; `"Mars/Base"` and `""` throw. `ZoneOffset`: `"+05:30"`, `"Z"` round-trip.
  - `TimeZone`: `"Europe/Amsterdam"` round-trips; an unknown id throws instead of becoming GMT; `"GMT+1"` parses.
- **Verification:** `./gradlew :recordbuf-runtime:test`.

### U4. JSON Schema hints

- **Goal:** known format types get `format` / `pattern` / `enum` keywords; everything else is unchanged.
- **Requirements:** R7.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/writer/JsonSchemaGenerator.java`, a new hint table class in the same package (for example `JsonSchemaFormatHints.java`); generator tests next to the existing JSON Schema tests.
- **Approach:** KTD5. `scalar(...)` currently receives a `boolean format`; pass the FQCN instead and look it up. The same hint applies to repeated elements and map sides that use `*_java_type`, since they go through the same element schema; confirm the map path at implementation.
- **Patterns to follow:** `JsonSchemaConstraints` for adding keywords to an `ObjectNode`.
- **Test scenarios:**
  - `UUID` yields `format: uuid`; `LocalDate` yields `format: date`; `Instant` yields `format: date-time`; `Duration` yields `format: duration`; `Pattern` yields `format: regex`.
  - `BigInteger` and `BigDecimal` yield a `pattern` that accepts their rendered forms and rejects `"1,5"`.
  - `DayOfWeek` yields an `enum` of seven names and `Month` of twelve.
  - `LocalTime`, `LocalDateTime`, `ZonedDateTime`, a user type and an unregistered FQCN stay plain `type: string`.
  - A repeated format field puts the hint on `items`; a `not_null` constraint still applies next to a hint.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U5. Constraint misuse on format fields

- **Goal:** string-only constraints cannot be applied to a format field whose component is not a `String`.
- **Requirements:** serves R3's intent (no silent invalid output); KTD6.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`; the existing loader tests.
- **Approach:** First write a failing loader test for `size`, `pattern`, `not_blank`, `not_empty`, `email` on a `java_type` field and see whether the loader already rejects it. If it does, keep the test and stop. If not, add the rejection using the existing `constraintMisuse` style, naming the field and the type.
- **Test scenarios:** each of the five string-only constraints on a `java_type = "java.time.LocalDate"` field fails generation naming the field; `not_null` on the same field succeeds; a plain `string` field keeps all five.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U6. Fixtures and goldens

- **Goal:** every built-in and the enum fallback round-trip across wire, proto3 JSON, Jackson, Avro binary and canonical Avro JSON; coverage gate stays green.
- **Requirements:** R1 to R4, KTD7.
- **Files:** `fixtures/src/main/proto/format.proto`; `fixtures/src/test/java/bijnagte/recordbuf/fixture/javatype/{FormatCases,FormatFieldTest}.java` (and a new case source if cleaner); `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/GoldenCaseRegistry.java`; new goldens under `fixtures/src/test/resources/golden/javatype/`.
- **Approach:** Add two messages so neither crosses the wide-message threshold of 16 fields by accident: one for numeric, text and zone types, one for the `java.time` types plus `DayOfWeek` and `Month`. Both carry `option (recordbuf.protobuf_java)` and `optional` format fields, as the existing message does. Cases: all set, all absent, and a `Locale` and `Pattern` case chosen to expose the lossy edges. Apply KTD7 to `FormatFields.dur`. Seed with `./gradlew :recordbuf-fixtures:seedGoldens`, which writes only missing goldens; review the new Jackson goldens by hand. Existing goldens are frozen; a content change to one is a stop condition.
- **Execution note:** write the failing round-trip cases before the formats are complete, so the matrix drives U2 and U3.
- **Test scenarios:**
  - Forward and reverse golden matrix for each new message in all five formats.
  - A wire string that does not parse fails the decode with a violation naming the field, for at least one type per format family (numeric, locale, temporal, zone, enum).
  - A `DayOfWeek` oneof member and a repeated `Month` list round-trip on all surfaces.
  - An unknown enum constant name fails the decode.
  - The unregistered-type test still fails loud, now naming the replacement type.
  - `Pattern` round-trips its expression and the test asserts flags are not preserved.
- **Verification:** `./gradlew :recordbuf-fixtures:test :recordbuf-fixtures:jacocoTestCoverageVerification`.

### U7. Docs

- **Goal:** adopters can find the supported types, the strictness rules and the limits.
- **Requirements:** all.
- **Files:** `site/docs/reference/options.md` (a supported-types table in Format fields), `site/docs/reference/json-schema.md` (hint table), `README.md` (one line), `CONCEPTS.md` (Format registry: built-ins and enum fallback), `docs/solutions/design-patterns/recordbuf-java-type-format-fields.md` (built-in seeding order, enum fallback, strictness findings, the schema-hint exception to "no catalog").
- **Approach:** the options table lists each type with its string form and any caveat (`Pattern` flags, `TimeZone` normalization, `BigDecimal` scientific form, length caps). Say plainly that `InetAddress`, `URL` and `Path` are not built in and why, and that a custom format covers them via `Format.of`. Do not hard-code a version in a site page.
- **Test expectation:** none, prose. Cross-check each documented string form against the U2 and U3 tests.
- **Verification:** `./gradlew build`; `mkdocs` build if the site is touched, using the project's existing docs workflow.

---

## Risks

- **Hostile strings on decode.** Decode limits cap a message's bytes but not one string's cost. `Pattern.compile` can recurse deeply, and `BigInteger` parsing is quadratic in digits. R5 caps lengths and handles `StackOverflowError`. A decoded `Pattern` is also a regex-denial-of-service vector when the application later runs it; the docs say so.
- **`Format.wireBytes` cost.** Variable-width formats render twice on encode (size pass, write pass). Acceptable as for URI today; no fixed-size override is worth adding here.
- **Reversing the "no catalog" stance** for schema hints can drift if the JDK types change. The table is small and covered by tests; the codecs stay catalog-free.
- **Case-sensitive enum names** may surprise callers sending `"monday"`. Fail-loud is the stated rule; the docs show the exact forms.

## Verification Contract

- `./gradlew build`: compiles everything and runs tests, Error Prone with NullAway, `-Werror`, Spotless, Checkstyle and the JaCoCo gate (LINE 0.8, BRANCH 0.7, not to be lowered).
- `./gradlew :recordbuf-fixtures:seedGoldens`: writes missing goldens only; review new Jackson goldens by hand.
- Stop conditions: a change to an existing golden's content; lowering the coverage gate.

## Definition of Done

- `./gradlew build` is green with the gate unchanged.
- Every type in R1 and the enum fallback has runtime unit tests and a fixture round-trip on all five golden adapters; no pre-existing golden changed.
- The JSON Schema bridge emits the R7 hints, and types without a valid keyword stay plain strings.
- Parse of bad input fails loud for every type, with no default-value fallback, and the hardening in R5 is tested.
- The docs list the supported types, forms and caveats; the solutions note and `CONCEPTS.md` are updated.
- No new dependency in any published module.
