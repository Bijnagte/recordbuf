---
icon: material/update
---
#:material-update: Evolution and compatibility

Add fields without upgrading every service at once. A service built against an older schema reads a
newer message, keeps what it does not understand, and writes it back out unchanged, so a message can
pass through old code without losing data. And the bytes recordbuf writes are checked against
protobuf-java's on every build.

## How it works

A pet from a new service goes through an old one, whose schema has only the id and the name:

```mermaid
sequenceDiagram
  participant A as New service<br/>current schema
  participant B as Old service<br/>older schema
  participant C as New service<br/>current schema
  A->>B: Pet: id, name, kind, status, tags, price, metadata
  Note over B: fromBytes<br/>components: id, name<br/>unknownFields: everything else
  Note over B: toByteArray<br/>known fields, then unknownFields
  B->>C: Pet: id, name, kind, status, tags, price, metadata
  Note over C: equals the pet that was sent
```

- **Every record carries what it did not recognize.** Each generated record has an
  `unknownFields` component. Wire decode puts every field it has no slot for there, and encode writes
  them back after the known fields.
- **JSON has its own carrier.** `jsonExtras` holds the JSON properties a record does not know, and
  Jackson writes them back out (see [JSON](json.md)).
- **Avro carries the wire's unknowns.** The Avro wrapper writes `unknownFields` as an array in the
  record, so wire fields survive a trip through Avro (see [Avro](avro.md)).
- **Avro schemas can gain fields.** Every field that is not `not_null` has its proto default in the
  schema, so new readers accept Avro data from before the field existed.
- **The wire is protobuf's.** The codec writes the same bytes as protobuf-java {{ protobuf_version }}, so recordbuf
  and protobuf-java services can talk to each other, in either direction.

## The `.proto`, then and now

The pet store's test sources keep an older schema: a pet as an older service knew it, before kind,
status, tags, price and the metadata were added.

``` proto title="legacy_pet.proto (the older schema)"
--8<-- "snippets/evolution/legacy_pet.proto:legacy"

--8<-- "snippets/evolution/legacy_pet.proto:legacydata"
```
{ .annotate }

1. The same field number as `Pet.data`, so the bytes line up.
2. All the older `PetData` knew: the name.

The current schema has grown on two levels:

``` proto title="petstore.proto (the current schema)"
--8<-- "snippets/evolution/petstore.proto:petdata"

--8<-- "snippets/evolution/petstore.proto:pet"
```
{ .annotate }

1. Fields 2 to 7 are new to the older `PetData`: they land in its carrier.
2. The rules are protobuf's: new fields get new numbers, and a number is never reused.
3. A whole new field on the outer message: the older `Pet` keeps it as one unknown field.

## The generated Java

Every record has the two carriers as components:

``` java title="LegacyPet.java (generated from the older schema)"
--8<-- "snippets/evolution/LegacyPet.java:record"
```
{ .annotate }

1. Unknown JSON properties. JSON-only: never written to the wire.
2. Unknown wire fields. Not part of the record's JSON.

Decode keeps what it does not know, and encode writes it back:

``` java title="LegacyPet.java"
--8<-- "snippets/evolution/LegacyPet.java:decode"

--8<-- "snippets/evolution/LegacyPet.java:encode"
```
{ .annotate }

1. Any field number the schema does not declare (and a known number with an unexpected wire type,
   as protobuf-java does) is kept, raw.
2. Written back after the known fields.

## The proof

The pet store's evolution test sends a current `Pet` through the older code:

``` java title="UnknownFieldsTest.java (in the sample's tests)"
--8<-- "snippets/evolution/UnknownFieldsTest.java:test"
```
{ .annotate }

1. The older service reads the newer bytes. It sees the name and the id.
2. It writes the message back out, as a relay or a cache would.
3. The newer service reads exactly the pet it sent: kind, status, tags, price and timestamps
   included. The forwarded bytes are the same length as the original.

Beyond the sample, the fixture modules check compatibility as a **golden matrix**: each
case is one record, and each of five formats — protobuf binary, proto3 JSON, Jackson JSON, Avro
binary and Avro JSON — has a committed golden file for it. A golden is seeded once from the library
that produces that format (protobuf-java for the protobuf bytes and proto3 JSON, Avro's encoders for
Avro) and never rewritten by the suite; the Jackson goldens are recordbuf's own output, reviewed by
hand. Every build checks each case against its goldens in both directions, and constructs not
supported yet are listed, one row each, in a gap ledger. Protobuf compatibility is also measured
against the official conformance suite. The
[compatibility suite](https://github.com/Bijnagte/recordbuf/blob/main/docs/compatibility-suite.md) document has the details.

## Enum values the reader does not know

A newer schema may add an enum constant. An older reader sees the field as its zero constant (null when
it is `optional`, no member for a oneof), and keeps the number in the unknown fields, so writing the
record back passes the new value on. A map keeps the key, with the zero constant as its value.

Every enum field has an accessor for the numbers it did not understand, so code can tell a real zero
constant from a value it is too old for:

```java
if (order.statusUnrecognized() != null) {
  // The sender has a newer schema; status() is the zero constant here.
}
```

| Field | `status()` when the number is unknown | `statusUnrecognized()` |
|---|---|---|
| singular, `optional`, oneof member | zero constant; null for the other two | the value, or null when it was understood |
| `repeated` | leaves it out | the unknown values |
| map value | the key with the zero constant | the unknown values by key |

A value is an `UnrecognizedEnum`: its path, what was received, and the enum. The accessor ends in an
underscore when a field has its name.

Setting the field replaces the number: after `order.toBuilder().status(SHIPPED).build()` every reader sees
`SHIPPED`. The same goes for setting a oneof that had an unknown enum member, and for giving a map key
another value or removing it. Two cases keep the number:

- A map key set to the zero constant, because that looks the same as not touching it. To send
  the zero constant, build the record once without the key, then set it.
- A `repeated` enum: a Java list has no place for unknown numbers, so they are written after the known
  ones (`[NEW, RED]` is passed on as `[RED, NEW]`), also when the list is set. If the order matters, or
  readers edit the list, put the enum in a message.

## Oneof members the reader does not know

On the protobuf wire a new member is an unknown field: the oneof is not set, and the member is passed on. In JSON
the discriminator names it, and the read fails, as it does for an unknown enum name. A service that passes
messages on can [keep both](#passing-them-on-in-json).

With [inline members](json.md#inline-oneof-members), adding a field to one member is safe too: an older reader keeps it
as an unknown property.

## Rejecting unknowns in the service that owns the schema

Passing on what it does not know is right for a service in the middle. The service that owns the schema has no
newer version to wait for, so anything unknown is invalid input there. One call checks the whole record, nested
messages included:

```java
Order order = Order.fromBytes(bytes).requireNoUnknowns();
```

It throws the `RecordViolationException` that a missing `not_null` field throws, with one violation for each:

| Unknown | Violation |
|---|---|
| enum value | `items[2].status: unknown value 99, expected one of …` |
| oneof member in JSON | `kind: unknown member "fish", expected one of dog, cat, bird` |
| JSON property | `colour: unknown property` |
| protobuf field | `items[0].unknownFields[12]: unknown field 12` |

`order.unknowns()` returns the same as a list, without throwing. For gRPC, one interceptor from `recordbuf-grpc`
checks every request and answers `INVALID_ARGUMENT` before your service sees it:

```java
ServerBuilder.forPort(port).intercept(new RejectUnknowns()).addService(orders);
```

A plain `JsonMapper` already rejects unknown enum values and oneof members. It keeps unknown properties, so that a
client does not break when a server adds one: call `requireNoUnknowns()` on a request to reject those too.

- **Deploy the owner first.** It rejects what a newer sender adds.
- **Proto2 extensions count as unknown**, because recordbuf has no Java API for them.
- **Not covered:** unknown fields inside a map entry or a well-known type such as `Timestamp`. They are dropped when
  the message is read, so there is nothing left to report.

## Passing them on in JSON

A service in the middle can choose to pass unknown enum values and oneof members on. The choice is made on its own
`JsonMapper`, so it works with records from a jar someone else published:

```java
JsonMapper mapper =
    JsonMapper.builder()
        .addModule(
            RecordbufJsonModule.keepUnknowns(u -> log.warn("{}: {}", u.path(), u.message())))
        .build();
```

The handler is called with each such value and its path, so that you notice when a sender is ahead of you. What it
throws fails the read. The same mapper writes the values back; a mapper without the module leaves them out.

- **An enum field** has its default, and `statusUnrecognized()` has the value, as for a number from protobuf. In a
  list, unknown values are written last.
- **A oneof** is not set, and `kindUnrecognized()` has the name and the member's JSON. Setting the oneof drops them.
  With inline members, the member's properties are in `jsonExtras` instead, and so are the fields of a member when the
  discriminator is missing.
- **A required enum field** cannot have an unknown value: the read fails, as it does for protobuf.

```java
// {"name": "Nemo", "kind": "fish", "fish": {"fins": 2}}
PetData pet = mapper.readValue(json, PetData.class);
pet.kind();                     // null
pet.kindUnrecognized().value(); // "fish"
pet.kindUnrecognized().json();  // {"fins":2}
```

**A name cannot go into protobuf or Avro**, because the schema does not say what its number is. Writing such a
record there throws an `IllegalStateException` that names the field. Set the field, or drop the names and send the
defaults: `order.withoutUnrecognizedNames().toByteArray()`.

## The failure shape

Evolution does not fail by itself: unknown data is kept, not rejected. What can fail is what any
reader would reject:

- **A field that became required.** Adding `not_null` (or a required flattened view) to an existing
  field makes older messages that leave it out a violation on decode. Add it as optional, or with
  `{nullable: true}` for a view.
- **A changed field type or a reused number.** As in protobuf, the bytes then mean something else.
  recordbuf keeps a known number with an unexpected wire type as an unknown field, as protobuf-java
  does, rather than failing.
- **Malformed bytes** stay an `IOException` (`InvalidProtocolBufferException`).

## See it for yourself

The evolution test runs in the Spring sample's build:

```bash
cd samples/petstore
./gradlew test --tests '*UnknownFieldsTest'
```

Or with any two versions of your own schema: encode with the newer record, decode with the older,
re-encode, and compare.

```java
byte[] wire = newer.toByteArray();
byte[] forwarded = OlderRecord.fromBytes(wire).toByteArray();
NewerRecord.fromBytes(forwarded).equals(newer); // true
```

## What it does not do

- **Carriers do not cross formats.** Wire unknowns are not written to Jackson JSON, and `jsonExtras`
  is not written to the wire. A message read from the wire and written as JSON loses what its schema
  did not know.
- **No schema registry or compatibility checker.** recordbuf keeps unknown data at runtime; checking
  that a schema change is safe (no reused numbers, no type changes) is up to your review or a tool
  such as `buf breaking`.
- **No automatic migration.** An older record does not gain accessors for the new fields; it only
  carries them.

## Next steps

- [JSON](json.md) for `jsonExtras`, and [Avro](avro.md) for the `unknownFields` array.
- [Validation](validation.md), for what `not_null` means to older messages.
- [Coming from protobuf-java](../guides/protobuf-java.md), for interop with protobuf-java services.
