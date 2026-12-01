---
title: "Java-type format fields: a string field whose record component is a richer Java type"
date: "2026-11-27"
category: docs/solutions/design-patterns
module: "bijnagte.recordbuf.runtime.format + bijnagte.recordbuf.plugin + bijnagte.recordbuf.json"
problem_type: design_pattern
component: tooling
severity: high
applies_when:
  - "Extending the recordbuf.java_type option, its validation, or any surface's handling of a format field"
  - "Adding a new format type (built-in or user-supplied) that generated code must parse and render"
  - "Debugging a generated format field: absent vs empty, registry misses, Jackson contextualization"
related_components:
  - "bijnagte.recordbuf.runtime"
  - "bijnagte.recordbuf.avro"
  - "bijnagte.recordbuf.fixtures"
tags:
  - format-fields
  - java-type
  - registry
  - serviceloader
  - codegen
  - generator
  - jackson
  - avro
  - recordbuf
last_refreshed: 2026-12-01
---

# Java-type format fields: a string field whose record component is a richer Java type

## The pattern

A `string` proto field tagged `option (recordbuf.java_type) = "<FQCN>"` keeps its
**string shape on every surface** — binary wire, proto3 JSON (Interop), Jackson, Avro —
while its **record component becomes the Java type the option names**. The generated
code never hardcodes the conversion: it names the type as a class literal and asks the
runtime registry for the `Format<T>` that renders and parses it.

The durable invariants, in order:

1. **The wire is string.** The option changes only the record's component type and the
   conversion the surfaces apply to/from it. Encoding writes
   `FormatRegistry.format(X.class).format(component)` as a string; decoding parses.
   A new field needs zero codec changes for its value space to grow.
2. **A format field is presentable.** The model makes a `javaType`-bearing scalar
   `Field` report `isNullable()` true — the same clause as `proto3Optional`. Every
   writer already branches on `isNullable()` for the `@Nullable` component, the
   builder null-guards, and the absent-mapping arms, so no writer gains new machinery:
   only the *type* and the *conversion* change per surface. Caveat: the clause also
   fires on oneof-member `Field`s; presence for a oneof member must keep coming from
   the oneof component, and the wrapper's `value` component stays non-null.
3. **Conversion resolves through one registry, per type, at runtime.**
   `bijnagte.recordbuf.runtime.format.FormatRegistry` is a static `ConcurrentHashMap`
   seeded once at class init from `BuiltInFormats.all()` and then
   `ServiceLoader.load(Format.class)` (a provider overrides a built-in), keyed by each format's
   `type()`. `UuidFormat` and `UriFormat` ship as `META-INF/services` providers; the other JDK
   types are `BuiltInFormats` entries. `format(Class<T>)` fails
   loud naming the type on a miss; `register(Class<T>, Format<T>)` is the programmatic
   override (last-write-wins). Generated code references the registry's FQCN and the
   consumer's class literal — no FQCN string constants in generated code.
4. **`Format<T>` is conversion only.** `type()`, `format(T)`, `parse(String)`
   (unparseable — including `""` — throws; absent is `null`, never an unparseable
   value), and `int wireBytes(T)` with a render-and-measure default. Fixed-size text
   forms (UUID's 36 chars, a ULID's 26) override `wireBytes` with a constant so the
   wire codec's size-before-write pass never renders the value. A format owns no wire
   encoding, no JSON shape, no Avro schema.
5. **Surfaces contain no format logic** — the surface arm is the plain-string arm with
   a registry call inserted:
   - *Wire codec / Interop:* null component → absent (skip); present →
     `format(...)` written as string; decode absent → null, present → `parse`
     (a present `""` on a field with a presence bit fails like the wire; a
     non-optional Interop field has no presence bit, so `""` elides to null — the
     only representable mapping, mirroring plain-string Interop).
   - *Jackson:* one shared, contextualized pair — the top-level public classes
     `FormatSerializer` / `FormatDeserializer` (json module, on the
     `tools.jackson.databind.ValueSerializer`/`ValueDeserializer` bases), with the shared
     resolve/render/parse helpers in the package-private `JsonFormatField`. The pair is a
     constant annotation on every format component. Unlike the closed-set temporal
     pairs, format types are open, so the pair learns the field's type from Jackson's
     contextualization contract: `createContextual` captures the `BeanProperty`'s
     declared type (and the element type of a `List<T>`); serialize/deserialize call
     `FormatRegistry.format(type)` on it. A context without a `BeanProperty` fails loud
     (a format field is always a bean property on the generated surface).
   - *Avro:* the schema is the plain string-kind mapping (`["null", "string"]`) —
     **no envelope**. The dynamic-WKT envelope exists because a dynamic WKT's payload
     is a Jackson node with no canonical wire shape; a format field's surface value
     *is* a plain string, so the envelope would carry nothing. The converter converts.
     The Avro surface is independent of the jackson toggle.
6. **Validation is load-time and minimal.** Field kind `SCALAR`, wire token `string`,
   singular or repeated label (R3 rejects only non-string and map fields), non-empty
   value; a oneof member passes (singular by definition). A repeated field is a
   non-null `List<T>`; absent means `List.of()`, pinned per surface by the
   `javatype/repeated_absent` goldens: wire empty, proto3 JSON omitted, Jackson `[]`,
   Avro empty array.
   No syntactic check of the FQCN — the consumer classpath is the authority; a bad
   name fails at the consumer's compile/runtime, loud. A type with no registered
   format is a *runtime* failure when generated code first asks the registry, not a
   codegen failure.

## Fixture family (the executable spec)

`fixtures/src/main/proto/format.proto` (package
`bijnagte.recordbuf.fixture.javatype`, `.rec` suffix) holds the matrix in `FormatFields`
(plus `RepeatedFormatFields` for `List<T>` components), whose singular half is: UUID, URI, ULID (a third-party type via the `f4b6a3:ulid-creator`
dependency (fixtures' `implementation` scope, since the generated record holds a `Ulid`), a
plain-string control, an `optional` formatted UUID, an
unregistered `java.time.Duration` (registry-miss branch), and a oneof with two
formatted members. The ULID's `UlidFormat` is declared through
`fixtures/src/test/resources/META-INF/services/…` — the fixture demonstrates the
declarative `ServiceLoader` path, not explicit `register`.

## The dynamic-WKT doc correction that rode along

The pre-envelope docs claimed dynamic WKTs (Struct/Value/ListValue/Any) "fail loud —
they cannot be bridged" under Avro. Current behavior: on a jackson-enabled file they
ride the shared `RecordbufDynamicWkt` envelope; the `WktAvroBridge` dynamic-WKT set
and the registry's fail-loud throw for one are **defensive paths** (jackson-disabled
files are rejected by the loader first; jackson-enabled files are enveloped before
the registry walks them). Javadoc for `AvroRegistry`/`WktAvroBridge` and the
registry error string were rewritten to state that; treat any doc still claiming
"dynamic WKTs are not generatable" as stale.

## Map keys and values (`key_java_type` / `value_java_type`)

A map's key and value are synthetic entry fields with nowhere to carry an option, so `java_type` is
rejected on a map field. The map twins are two options on the map field itself: `key_java_type`
(tag 50011) and `value_java_type` (tag 50012), valid only for a `string` key / value.

- **Model.** `Field` carries `mapKeyJavaType` / `mapValueJavaType`; `buildMapField` substitutes the
  named types into the map's generics. The wire tokens `mapKey` / `mapValue` stay `"string"`, so every
  wire-scalar lookup still selects the string arm and the new components alone say "convert". The
  entry record and the entry codec take their types from `mapKeyType()` / `mapValueType()` unchanged.
- **Surfaces convert at the existing string-map seams.** The entry codec formats on encode and
  parses when the decoded entry is built (the decode locals keep the plain string); Interop leaves the
  direct `HashMap` copy for the per-entry loop when either side is typed; the Avro converter swaps
  `toString()` / pass-through for parse / format. Absent entry key or value is the proto default
  `""`, parsed like any string; duplicate-after-parse keys collapse last-wins in the map.
- **Jackson uses `keyUsing` / `contentUsing`, not the whole-property pair.** A map value may be a
  message, so a whole-property serializer cannot cover a typed key on a message-valued map. A typed
  value reuses `FormatSerializer` / `FormatDeserializer` as `contentUsing` (`JsonFormatField`
  resolves the map's value type when the property is a `Map`); a typed key adds
  `FormatKeySerializer` / `FormatKeyDeserializer` (the latter a `ContextualKeyDeserializer`), which
  read the key type off the property's `Map<K, V>`. One annotation pair per map field, constant
  across fields, no generated classes.
- **Fixtures.** `MapFormatFields` in `fixtures/src/main/proto/format.proto` (key-only, value-only,
  both, message value with typed key, untyped control) with `javatype/map_*` goldens; collision and
  parse-failure branches live in `FormatFieldTest`.

## Built-in JDK formats and the enum fallback (2026-11-29)

Plan: `docs/plans/2026-11-29-003-feat-jdk-type-formats-plan.md`.

- **Seeding order.** `FormatRegistry` seeds `BuiltInFormats.all()` first, then `ServiceLoader`, so a
  provider (or `register`) overrides a built-in. The built-ins are built with `Format.of(type, parse,
  render)` rather than one public class and services line per type. `UuidFormat` and `UriFormat`
  stay as service providers.
- **Enums.** A registry miss for an `enum` type creates and caches an `EnumFormat` (`name()` out,
  `Enum.valueOf` in), so `DayOfWeek`, `Month` and application enums need nothing. Generated code is
  unchanged because every surface already keys by the declared `Class`.
- **Strictness findings to remember.** `Locale.forLanguageTag` never throws and the strict
  `Locale.Builder` accepts `""` as the root locale; `TimeZone.getTimeZone(String)` turns unknown ids
  into GMT; the JDK number constructors accept non-ASCII digits and `+`; `LocalTime.toString()` drops
  zero seconds, so temporal formats render through the ISO `DateTimeFormatter` constants; and
  `Pattern.compile` can throw `StackOverflowError`, which no surface's `RuntimeException` handling
  sees. `BigInteger`, `BigDecimal` and `Pattern` cap input at 4096 characters.
- **`Duration` is no longer the registry-miss case.** Fixtures and `FormatSerdeTest` use an
  `AtomicInteger` as the type with no format. Pick something that is neither built in nor an enum.
- **`Pattern` cannot ride the golden matrix**: it has identity equality, so a decoded record never
  equals the built one. `JdkFormatFieldTest` round-trips it structurally.
- **JSON Schema hints are the one place the plugin knows a Java type by name** (`JsonSchemaFormatHints`),
  and only where the keyword is valid for every rendered value: `LocalTime`, `LocalDateTime` and
  `ZonedDateTime` get none.
- **String-only constraints were already rejected on format fields** (`plainStringValue` in
  `ModelLoader.requireApplicableConstraints`); `ConstraintOptionLoadTest` now pins it.

## GraphQL scalars and Avro logical types for format fields (2026-11-29)

- **GraphQL.** `GraphQlNames.scalarOfJavaType` maps `LocalDate` to `Date`, `LocalTime`, `LocalDateTime`,
  `Instant` and `OffsetDateTime` to `DateTime`, `Duration`, `BigDecimal` to `DecimalString` and `BigInteger` to `IntegerString`; everything
  else stays `String`. Only the leaf's declared type changes: the wiring still renders the value
  through the format registry, so the new scalars (`recordbuf/graphql/scalars.graphqls`, `Scalars`)
  pass an already-rendered string through and also render a typed value. They also parse input: text
  scalars delegate to `FormatRegistry` (so malformed input is an error, as everywhere), `DateTime` parses to
  `OffsetDateTime`, and `DecimalString` / `IntegerString` also accept a number. The `graphql_plain_types`
  parameter (types joined with `+`, validated against `GraphQlNames.SCALAR_JAVA_TYPES`) keeps listed types
  as `String`.
  `Date`, `DateTime` and `LocalTime` match graphql-java extended-scalars' formats (and carry
  `@specifiedBy`), so a declaration of the same name in an app should be dropped in favor of ours.
  The decimal and integer scalars are named `DecimalString` / `IntegerString` because extended-scalars'
  `BigDecimal` / `BigInteger` serialize as JSON numbers and ours are strings.
- **Avro.** On by default; opt out per file (`recordbuf.avro_logical_types = false`, tag 50018) or with the
  `avro_logical_types=off` plugin parameter. It started opt-in and was flipped to opt-out: `format.proto`
  now opts out so its frozen Avro goldens keep the string form, and the logical cases live in
  `format_logical.proto`, which takes the default. `AvroRegistry.logicalOf` is the
  single predicate (schema and both converter arms): singular format fields only, of the five types in
  `AvroLogicalTypes`. SpecificCompiler then generates `LocalDate`, `LocalTime`, `LocalDateTime`, `Instant`
  and `UUID` getters, so `toRecord` is a pass-through and `fromRecord` only adds the `ExactMicros` guard
  (runtime, `:recordbuf-avro`), which throws on sub-microsecond digits rather than rounding. The
  registry's setting is the root file's, because one `.avsc` document spans files.
