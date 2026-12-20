---
title: "Native well-known-type generation for protoc-gen-recordbuf"
date: "2026-11-07"
category: "docs/solutions/design-patterns"
module: "bijnagte.recordbuf.plugin + bijnagte.recordbuf.runtime"
problem_type: "design_pattern"
component: "tooling"
severity: "medium"
last_refreshed: 2026-12-01
applies_when:
  - "Generating records from a .proto that uses google.protobuf.* well-known types (Timestamp/Duration/FieldMask/Empty/wrappers)"
  - "Deciding how a well-known type maps to a generated Java type"
  - "Extending the generator to recognise another WKT or another mapping"
tags:
  - "protobuf"
  - "well-known-type"
  - "protoc-gen-plugin"
  - "code-generation"
  - "java-time"
  - "interop"
  - "recordbuf"
---

# Native well-known-type generation for `protoc-gen-recordbuf`

## Context

`protoc-gen-recordbuf` (the `:recordbuf-generator` plugin) turns a `.proto` into
immutable Java records + codecs, and for interop it also emits `Interop` converters to and from
protobuf-java that round-trip byte-for-byte against a protoc-generated class (see
`docs/solutions/design-patterns/proto-codegen-wire-compat-interop-harness.md`).

Before this change, every `google.protobuf.*` well-known type (WKT) in a proto
would be generated as an **opaque nested record** (a message that happens to be a
WKT is just another message). That is *correct* but *ugly* for the user: a
`google.protobuf.Timestamp` field becomes an opaque nested record instead of a
`java.time.Instant`. The goal: **generate native Java types for WKTs** without
breaking wire-compat or interop. This is a design decision, not a bug fix.

## Guidance

The pattern is **three coordinated layers**:

### 1. A generator-side WKT registry (the single source of truth)

Each constant of the `WellKnownType` enum is one registry row: its FQN, `Kind`, native Java type, wire scalar (wrappers), Jackson node type (dynamic WKTs) and runtime method stem (structured WKTs). The four `Kind`s are:

| WKT | Kind | Native Java type | singular field when absent |
|-----|------|------------------|----------------------------|
| `Timestamp` | STRUCTURED | `java.time.Instant` | `null` |
| `Duration` | STRUCTURED | `java.time.Duration` | `null` |
| `FieldMask` | STRUCTURED | `bijnagte.recordbuf.runtime.FieldMask` | `null` |
| `Empty` | STRUCTURED | `bijnagte.recordbuf.runtime.Empty` | `null` |
| `BoolValue` / `FloatValue` / `DoubleValue` / `Int32Value` / `UInt32Value` / `Int64Value` / `UInt64Value` / `StringValue` | WRAPPER | native `Boolean`/`Float`/`Double`/`Integer`/`Long`/`String` (the 32-bit int wrappers are `Integer`, the 64-bit ones `Long`) | `@Nullable` (proto3 presence) |
| `BytesValue` | BYTES_WRAPPER | `bijnagte.recordbuf.runtime.Bytes` | `null` |
| `Struct` / `Value` / `ListValue` / `Any` / `NullValue` | DYNAMIC_UNSUPPORTED | Jackson node on a `recordbuf.jackson` file (`ObjectNode` / `JsonNode` / `ArrayNode`); fails loud with `recordbuf.jackson = false`; `NullValue` is unsupported | _(none)_ |

- **STRUCTURED** WKTs are written through their own `Wkt` method family. A singular field is `@Nullable` presence, like a wrapper: null when absent, and written whenever set, so a present zero value (`Instant.EPOCH`, `Duration.ZERO`, an empty `FieldMask`, `Empty`) survives a round trip as protobuf-java keeps it. A present field with no inner fields decodes to that zero value. (Until the `singular-wkt-default-present` gap was closed, an absent field held the zero value and a present zero was dropped on encode.)
- **WRAPPER / BYTES_WRAPPER** fields are `@Nullable` presence — proto3 singular-wrapper semantics: null when the wrapper is absent on the wire.
- **DYNAMIC_UNSUPPORTED** WKTs have no canonical native encoding and no native Java type. On a `recordbuf.jackson` file (the default) a field of one holds its Jackson node type; with `recordbuf.jackson = false` a reference **fails loud at generation** (rule R11), and `NullValue` always does, since it is unsupported.

The rows are the constants of `generator/.../plugin/types/WellKnownType.java`; `WellKnownTypes` looks them up by type URL. Field resolution reads the lookup so a field *of* a recognised WKT type is declared with the native type above, and the codec's WKT arms live in `core/WktCodec`. The format writers switch over the constants with no `default` arm, so a new constant fails to compile until each switch handles it. `WellKnownTypeFormatMatrixTest` has one row per constant and format, and `WellKnownTypeLiteralGuardTest` fails on a registry FQN literal outside `types/`. Living in one place is what keeps the design coherent.

### 2. A runtime helper surface that bridges native ⇋ the WKT wire shape

Each WKT needs a helper that translates between **the native Java type** and the
protobuf WKT's **wire representation** (`Timestamp` is an `int64 seconds +
int32 nanos` pair, `Duration` likewise). The runtime carries these in
`bijnagte.recordbuf.runtime.wkt` (`.../wkt/Wkt.java` + a per-package `package-info.java`). The
helpers take **content bytes**, not a live stream — the codec frames one WKT's
payload as length-delimited bytes:

```java
// runtime/.../wkt/Wkt.java  (content-style helpers; IOException only on the encode path)
public static byte[]   timestamp(Instant v)         throws IOException;   // -> int64 seconds + int32 nanos
public static Instant  parseTimestamp(byte[] content);
public static byte[]   duration(Duration v)         throws IOException;
public static Duration parseDuration(byte[] content);
public static byte[]   fieldMask(FieldMask v)      throws IOException;
public static FieldMask parseFieldMask(byte[] content);
public static byte[]   empty(Empty v);
public static Empty    parseEmpty(byte[] content);

// scalar wrappers + the bytes wrapper handled generically via a WireScalar-tagged `Wrap`:
public static byte[]   wrap(Wrap wire, Object value)   throws IOException;   // e.g. Wrap.DOUBLE -> native Double
public static Object   parse(Wrap wire, byte[] content);
```

The same surface covers each wrapper and `FieldMask`/`Empty`. The generated codec
**calls** `Wkt.*` (registered as imports — see
`docs/solutions/tooling-decisions/enable-unnecessarily-fully-qualified-codegen-short-names.md`
for why the imports are clean, not FQN) so native Java types round-trip on the
WKT wire shape. This is the core trick: **the record is typed natively, but the
codec speaks WKT bytes** — so the native record stays byte-compatible with the
protobuf reference runtime.

### 3. Interop converters and a protoc reference lock interop

For interop the generator emits `Interop` converters (`InteropSourceMapping`), which call
`runtime.wkt.ProtobufJavaWkt` to convert each WKT between its native type and the protobuf-java
message (`com.google.protobuf.Timestamp`, `com.google.protobuf.Duration`, …); the protobuf-java
classes come from protoc. The native record's bytes must equal the protoc-generated message's
bytes, which is the `WktInteropTest` invariant. The generated record + its native codec + the
protoc reference form a closed loop: encode a record → encode a reference → assert
byte equality; and encode a reference → decode a record → assert semantic
equality. This is how the pattern proves native-typed records are
**wire-interoperable** without depending on the WKT messages' Java types in the
record's API.

In the fixtures this is realised by `fixtures/src/main/proto/wellknown.proto`
+ `interop_wkt.proto`, generated with `package_suffix=.rec` into `.rec` records plus `Interop`
converters, with protoc's protobuf-java output as the reference.

## Why This Matters

- **Usability.** A `google.protobuf.Timestamp` field becomes a
  `java.time.Instant`; a `google.protobuf.Int32Value` becomes an `Integer`. This
  matters: WKTs are the most commonly-used protobuf types; generating native
  types makes the generated API pleasant for Java consumers rather than leaking
  the WKT messages through.
- **Wire-compat preserved.** Because the codec arms call `Wkt.*` to bridge
  native ⇋ wire, the **bytes** a native-typed record produces are identical to
  the bytes a protobuf-generated class produces. Byte-equality against the
  reference is a tested invariant (`WktInteropTest`), not just an assertion.
- **Extension is a one-constant change.** Adding a new WKT is a constant in
  `WellKnownType` + a pair of `Wkt.*` helpers (encode/decode) + a `ProtobufJavaWkt`
  conversion for `Interop`. The registry pattern keeps the three layers (generator
  registry, runtime helpers, Interop conversion) in lock-step.
- **No protobuf dependency in the record's API.** The `Wkt.*` helpers isolate
  the wire shape inside the runtime; a record of `Timestamp → Instant` carries no
  `com.google.protobuf` type in its fields — it's a clean Java record.

## When to Apply

- Any generated-code emitter that supports a **well-known type catalogue**
  (Protobuf WKTs, gRPC canonical structs, or an internal domain catalogue of
  "canonical" types) and wants to generate **domain-native** Java types.
- Any design where a generated record must be **API-clean and dependency-light**
  at the type level, but **wire-compatible** with a reference runtime.
- Any time the generator adds a WKT — the registry + Wkt helper + ProtobufJavaWkt conversion
  loop is the three-part checklist.

## When NOT to Apply

- When the consumer wants **the WKT message as a nested record** (a WKT outside
  the registry). Then the mapping stays an opaque nested record and the registry's miss path
  falls through to the normal "unresolved message" resolution. The registered dynamic WKTs,
  `Any` included, are not this case: they are Jackson nodes (see the table). Add the WKT to the
  registry only when the native mapping is a **good** native type, not just any.
- When the project's interop contract explicitly wants **protobuf messages
  through the record's API** (e.g. because the record needs to hand the WKT
  message to a protobuf consumer). Then native would leak a dependency the
  caller did not expect.

## Examples

Native-typed WKT fields in the generated output — **illustrative** shape
(verbatim `.rec.java` files are regenerated by the build; the registry above is
the source of truth):

```java
// A message that references well-known types ends up holding native Java types:
public record Widget(
    java.time.Instant                created,    // google.protobuf.Timestamp
    java.time.Duration               timeout,    // google.protobuf.Duration
    @Nullable java.lang.Double        ratio,      // google.protobuf.DoubleValue (nullable presence)
    bijnagte.recordbuf.runtime.Bytes  payload,    // google.protobuf.BytesValue
    bijnagte.recordbuf.runtime.FieldMask fields   // google.protobuf.FieldMask
) { /* ... codec arms call Wkt.* to bridge native <-> WKT wire shape ... */ }
```

Generator registry constants (abbreviated):

```java
// generator/.../types/WellKnownType.java
TIMESTAMP("google.protobuf.Timestamp", TypeRefs.INSTANT, "timestamp"),
DURATION("google.protobuf.Duration", TypeRefs.DURATION, "duration"),
DOUBLE_VALUE("google.protobuf.DoubleValue", Kind.WRAPPER, TypeRef.DOUBLE, WireScalar.DOUBLE),
// ... one constant per WKT; Struct/Value/ListValue/Any/NullValue are dynamic (no native type).
```

Runtime helper (verbatim shape, abbreviated):

```java
// runtime/.../wkt/Wkt.java
public static byte[]  timestamp(Instant v) throws IOException { /* int64 seconds + int32 nanos */ }
public static Instant parseTimestamp(byte[] content) { /* ... */ }
```

The dynamic family (`Struct`/`Value`/`ListValue`/`Any`/`NullValue`) has no native Java type.
A reference resolves to its Jackson node type on a `recordbuf.jackson` file; with
`recordbuf.jackson = false` it **fails loud at generation** (rule R11), and `NullValue` always
fails, since it is unsupported.

## Related

- `docs/solutions/design-patterns/proto-codegen-wire-compat-interop-harness.md`
  — the Interop converters and protoc reference that lock the native record's interop
  to protoc.
- `docs/solutions/tooling-decisions/enable-unnecessarily-fully-qualified-codegen-short-names.md`
  — companion tooling decision: the generator emits the `Wkt` import cleanly
  rather than FQN.
- `docs/solutions/tooling-decisions/enable-nullaway-null-checks.md` — NullAway
  enforcement on the same codebase.
- Commit `86c6bce` (`feat: native well-known-type generation + enable
  UnnecessarilyFullyQualified`): the landing commit; `WktTest` (9/9) and
  `WktInteropTest` (9/9) are the interop invariants that lock the design.
- `bijnagte.recordbuf.runtime.wkt.ProtobufJavaWkt` — the Interop-side counterpart of `Wkt`. `Wkt`
  frames a native WKT on the wire for the generated codec; `ProtobufJavaWkt` converts the same
  native types to and from the protobuf-java messages, so a generated `Interop` calls one method
  per WKT value. It follows protobuf's sign rule for `Duration` (seconds and nanos share a sign),
  which differs from the floor pair the Avro bridge uses.
