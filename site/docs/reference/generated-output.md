---
icon: material/file-code-outline
---
#:material-file-code-outline: What gets generated

Given:

```proto
syntax = "proto3";
package example;
option java_package = "com.example";

message Sub {
  string text = 1;
}
```

recordbuf emits `com/example/Sub.java` (one file per top-level type, plus a `@NullMarked`
`package-info.java` per package):

```java
Sub s = Sub.builder().text("hi").build();

byte[] wire = s.toByteArray();            // protobuf wire format (codec: Sub.SubCodec)
Sub back = Sub.fromBytes(wire);           // unknown fields kept in back.unknownFields()

String json = JsonMapper.builder().build().writeValueAsString(s); // Jackson surface (default on)
SubAvro avro = SubAvro.of(s);                             // Avro bridge (default on): a wrapper
Sub fromAvro = avro.record();
```

A `service` in the file adds a `<Service>Grpc` class with the gRPC server base class and client
stubs over the records; see [gRPC stubs](grpc.md).

| Proto shape | Generated Java |
|---|---|
| message | `record` implementing `bijnagte.recordbuf.runtime.ProtobufMessage`, with a compact constructor that normalizes defaults and rejects a null for a non-`@Nullable` component, a nested `Builder`, and a nested `<Name>Codec` |
| `optional` / message-typed field | `@Nullable` component (JSpecify) |
| `repeated` / `map` | `List` / `Map`, never null; a map value may be a scalar, `bytes`, a message or an enum |
| `oneof` | nested `sealed interface`, one subtype per case: a `<Member>Value` record named in UpperCamelCase (`oneof_uint32` → `OneofUint32Value`), or the case type itself. See [Oneofs](#oneofs) |
| field name | lowerCamelCase record component; a name that camel-cases to an upper-case start lowers only its first letter (`FIELD_NAME11` → `fIELDNAME11`), while its JSON name stays protoc's |
| enum field | the enum, never null: unset, it is the constant numbered 0, as in protobuf-java, and JSON writes it. An `optional` enum is `@Nullable` |
| enum | Java `enum` with `getNumber()` / `forNumber(int)` / `forNumberOrNull(int)`; a number no constant has is kept in the unknown-field carrier, reported by the field's `Unrecognized` accessor and re-emitted, until [the field is set](../features/evolution.md#enum-values-the-reader-does-not-know) |
| `deprecated = true` | `@Deprecated` on the message, enum or enum value; for a field, on its accessor and builder setter, also the flat ones of a [view](#views). Generated code that uses it does not warn |
| `bytes` | `bijnagte.recordbuf.runtime.Bytes` (immutable, content-equal) |
| `Timestamp` / `Duration` | `java.time.Instant` / `java.time.Duration` |
| scalar wrappers | boxed primitives (`BytesValue` → `Bytes`) |
| `FieldMask` / `Empty` | `runtime.FieldMask` / `runtime.Empty` |
| `Struct` / `Value` / `ListValue` / `Any` | Jackson nodes (`ObjectNode` / `JsonNode` / `ArrayNode`). Requires the Jackson surface; generation fails loudly without it. |

## Oneofs

A case is either its own generated type, which then implements the oneof's sealed interface, or a wrapper record:

```mermaid
{{ flow_style }}
flowchart LR
  a["A message or enum<br/>this run generates"] -->|and| b["In the same Java package<br/>as the oneof"] -->|and| c["The only case of its type,<br/>not the declaring message"] -->|all three| i["<b>Identity subtype</b><br/>the type itself"]
  a & b & c -->|otherwise| w["<b>Wrapper</b><br/>a MemberValue record"]

  class a,b,c plain
  class i,w java
{{ flow_classes }}
```

```proto
message Payment {
  oneof method {
    Card card = 1;      // identity: a message of this package, used once
    string iban = 2;    // wrapper: a scalar
    Money cash = 3;     // wrapper: two cases of one type,
    Money voucher = 4;  // which the value alone could not tell apart
  }
}
```

```java
public sealed interface Method
    permits Card, Method.IbanValue, Method.CashValue, Method.VoucherValue {

  record IbanValue(String value) implements Method, Unwrapable<String> {}
  record CashValue(Money value) implements Method, Unwrapable<Money> {}
  record VoucherValue(Money value) implements Method, Unwrapable<Money> {}
}

public record Card(String number, ...) implements Method, ... {}
```

So a `switch` matches the case type itself or its wrapper:

```java
switch (payment.method()) {
  case Card card -> charge(card);
  case Payment.Method.IbanValue iban -> transfer(iban.value());
  case Payment.Method.CashValue cash -> take(cash.value());
  case Payment.Method.VoucherValue voucher -> redeem(voucher.value());
  case null -> reject();
}
```

- **"This run generates"** means the files of the case type and of the oneof are both among the files to generate
  (`file_to_generate`), not only imported.
- **Reading any case.** The sealed interface itself is a bare marker. A wrapper implements
  `bijnagte.recordbuf.runtime.Unwrapable<T>` for the member's concrete type: read one with
  `instanceof Unwrapable<?>` and call `value()`; read an identity member as it is.
- **Name clash.** The sealed interface is nested in the record, so generation fails when its Java name is that of
  the record or an enclosing record, of a nested message or enum, or `Builder` (`message Choice` with
  `oneof choice`). Rename the oneof.

## Sealed messages

A message with `(recordbuf.sealed)` gives several files: the sealed interface, which has the codec, `Interop`, the oneof's
interface, `builder()` and `fromBytes`, and one record for each member and for no known member. See
[Sealed messages](../features/sealed.md).

## The generated file

Every generated Java file opens with a comment that says `Generated by recordbuf -- DO NOT EDIT.` and
names its `.proto`, so change that instead of the output. Its top-level type is annotated
`@javax.annotation.processing.Generated("protoc-gen-recordbuf")`, which IDEs and tools such as Error
Prone recognize. The annotation is in the source only, not in the class file. It is part of the JDK's
`java.compiler` module, so a project with a `module-info.java` needs `requires static java.compiler;`. The output is Google-Java-Format clean and NullAway clean.

## Generator and runtime versions

Use a runtime at least as new as the generator. A newer runtime runs code that an older generator wrote, so
a library with generated records keeps working when an app upgrades recordbuf. The other way round, a
generated codec checks the runtime when it is first used, and fails with a message that says to upgrade
`recordbuf-runtime`.

## Schemas that fail generation

Some schemas have no working Java form, or none recordbuf supports yet. Generation then stops with an error
that names the file and the type:

- **A file of an [edition recordbuf does not know](proto-syntax.md).**
- **A message with too many fields.** A Java method takes 255 parameters, of which a `long` or `double`
  counts twice, so a record has room for about 250 fields, or half that if they are all `int64`. Every
  member of a oneof counts. Move some fields to a message of their own.
- **An enum with more than 1,770 values.** Use an integer field.
- **Two top-level types whose names differ only in case**, in one Java package.
- **A message called `Builder`**, an enum called `Builder` inside a message, or a top-level type named like
  one of the `java.lang` types generated code uses, such as `String` or `Integer`. Nested in a message,
  those are fine.

## Names a component cannot have

A field or oneof keeps its proto name even when Java does not allow it as a record component. The component, its
accessor and its builder setter get a trailing underscore. Only the Java name changes: the wire, JSON, GraphQL and
Avro names stay the proto's. A violation path uses the Java name.

| In the `.proto` | In Java | Because |
|---|---|---|
| `string default = 1;` | `default_()` | It is a reserved word of Java |
| `int32 hash_code = 2;` | `hashCode_()` | A record already has a method of that name |

The second kind is `builder`, `clone`, `finalize`, `getClass`, `hashCode`, `jsonExtras`, `notify`, `notifyAll`,
`requireNoUnknowns`, `toBuilder`, `toByteArray`, `toString`, `unknownFields`, `unknowns`, `wait` and
`withoutUnrecognizedNames`.

Three names still need your help, because another library uses them:

- A field with the JSON name `jsonExtras` (such as `json_extras`) fails generation with the Jackson
  surface on, because Jackson would leave it out of the JSON. Rename it there with
  `(recordbuf.json_name)`.
- With `avro_mode=native`, `unknown_fields` and `class_schema` fail generation: Avro's own class already
  has those accessors.
- With Avro on, a field spelled `unknownFields` in the proto fails generation, because the Avro schema
  has a field of that name. `unknown_fields` is fine.

The plugin speaks the standard protoc plugin protocol: it reads a `CodeGeneratorRequest` from
stdin and writes a `CodeGeneratorResponse` to stdout. Generation errors go in the response's
`error` field. Only fatal plugin failures, such as a malformed request, log to stderr (SLF4J)
and exit non-zero. Supported features: `FEATURE_PROTO3_OPTIONAL` and
`FEATURE_SUPPORTS_EDITIONS`; [Syntax and editions](proto-syntax.md) lists the editions.

## Views

A [view](options.md#views) gets a view interface, and a composite that flattens views gets a flat
surface over them. [Views and composition](../features/views.md) walks through the pet store's `Pet`
with its generated code; this section is the exact shape.

| Generated | Shape |
|---|---|
| view interface (`PetIdView`) | an accessor for each of the view's own fields and oneofs, typed as on the record, and `to<View>()` returning the view record (`PetId toPetId()`). It extends the interfaces of the views it requires, and declares the fields of its nullable views as nullable accessors. A top-level view's interface is its own file in the view's Java package; a nested view's is a nested interface beside the nested record |
| view record (`PetId`) | implements its view interface; `toPetId()` returns `this`; `toKey()` (below) |
| composite record (`Pet`) | one component per view (`petId`, `data`, `metadata`); a flat accessor in the record body for every field of every view it flattens, transitively; `to<View>()` for each required view; `implements` the interfaces of its required views |
| composite builder | whole-view setters (`petId(PetId)`) and a flat setter per view field (`id(UUID)`) |

- **Flat accessors** are ordinary record-style methods (`name()`, not `getName()`) that delegate to the
  view component. They are not interface default methods, so a framework that reflects on the record
  class sees them. A field of a nullable view is `@Nullable`, boxed when it is a primitive, and null when
  the view is absent. A view's `field_java_annotation` values are on the view interface's method and on
  every composite's flat accessor too.
- **The record stays nested.** The canonical constructor, `equals`, `hashCode` and `toString` are over
  the components, so each view keeps its own presence and unknown fields.
- **`to<View>()`** is on every view interface, so any value of a view converts to the typed view record:
  a view returns itself and a composite returns its component.
- **`toKey()`** is on every view record. It returns the same value with no unknown fields and no JSON
  extras, in the view and in every view it flattens, or `this` when there is nothing to drop. Use it
  before using a view as a map key or a batch loader key: an id decoded with unknown data then still
  equals the one you stored. The [GraphQL wiring](graphql.md#id-views) calls it on every id it loads.
- **The builder** keeps one sub-builder per view and creates it on the first flat setter, from the view
  already set, if any. A whole-view setter replaces it. `build()` builds the sub-builders, and a view
  no setter touched stays null, so a required view that was never set still fails construction.
- **Formats.** The codec, the `Interop` converter, the Avro wrapper and the gRPC marshallers treat a view field as
  the nested message it is on the wire. The Jackson surface is flat: every field of the tree is a property of the
  composite's JSON object, and only the composite's `jsonExtras` keeps unknown JSON properties.
  `micronaut_serde=on` generates the same shape.
- **Reading views from JSON.** The composite's JSON creator builds each view from the flat properties:

    | The JSON object | A required view | A nullable view |
    |---|---|---|
    | has any of the view's properties | is built from them | is built from them |
    | has none of them | is built empty, because flat JSON cannot tell an absent view from an empty one. Its own `not_null` fields report a missing value | is null |

    So a nullable view that is present but writes no property (all its fields unset, and all with presence) reads
    back as null.
- **A view field that is not flattened is nested everywhere.** A `repeated PetId pet_ids` is
  `"petIds": [{"id": "..."}]` in JSON.
