---
icon: simple/apacheavro
---
#:simple-apacheavro: Avro

Write the same records to Avro — a file, a Kafka topic, a schema registry — without a second set of
classes to map to. For each message recordbuf generates an `.avsc` schema and an Avro **wrapper**: a
specific record that writes your record straight to Avro's encoder and reads straight into its
builder.

## How it works

- **The record stays the record.** Your code holds `OrderEvent`. To hand it to Avro, wrap it:
  `OrderEventAvro.of(event)`. To get it back, unwrap: `wrapper.record()`. The record itself gains
  nothing Avro-specific.
- **The wrapper is a real specific record.** It extends Avro's `SpecificRecordBase`, so it works
  anywhere Avro takes one: `SpecificDatumWriter`/`Reader`, data files, single-object encoding, and the
  Confluent and Apicurio serdes.
- **The mapping is structural.** Nested messages are nested records, oneofs are unions, maps and
  enums map to Avro's own, and the unknown-field carrier travels as an `unknownFields` array, so
  fields a reader does not know survive an Avro round trip.

Avro is on by default. Turn it off for every file with the plugin parameter `avro=off` (`avro = false`
in the Gradle plugin's `recordbuf` block), or for one file with
`option (recordbuf.avro) = RECORDBUF_AVRO_OFF;`. The wrappers and schemas are generated into the
**proto package** (`petstore.v1`), which is also the Avro namespace.

## The `.proto`

The pet store appends an event to an Avro log each time an order is placed:

``` proto title="petstore.proto"
--8<-- "snippets/avro/petstore.proto:event"
```
{ .annotate }

1. A flattened view is flat in Java and JSON, but Avro keeps it a nested record, like the protobuf
   wire does.
2. A `Timestamp` is an `Instant` in the record and a `timestamp-micros` long in Avro.
3. The whole order, nested: its pets, status and attributes travel inside the event.

## The generated schema

``` json title="OrderEventAvroSchema.avsc (the event record)"
{
  --8<-- "snippets/avro/OrderEventAvroSchema.avsc:event"
}
```

Every field a proto3 reader could see as absent is a `["null", …]` union; an enum is its constant
name. Each field has its proto default as the Avro `default`, so a message can gain fields: a reader with
the new schema still reads older data, and a schema registry accepts the change as backward compatible. A
field that is `not_null` (a required flattened view too) has no default, because adding one does break
older data. Each `.avsc` is
an Avro protocol holding every record its message reaches (here `OrderIdAvro`, `OrderAvro`, the pets
and the unknown-field record), so one file is enough to read the event.

## The generated wrapper

``` java title="OrderEventAvro.java"
--8<-- "snippets/avro/OrderEventAvro.java:class"
  --8<-- "snippets/avro/OrderEventAvro.java:of"
```
{ .annotate }

1. `RecordWrapper` (in `recordbuf-avro`) extends Avro's `SpecificRecordBase`.

The wrapper's coder writes the record field by field. A nested message writes through its own
wrapper's static `write`, so there is no intermediate copy at any depth:

``` java title="OrderEventAvro.java"
--8<-- "snippets/avro/OrderEventAvro.java:write"
```
{ .annotate }

1. The flattened `OrderId` view, written as its own nested record.
2. The `Instant` as microseconds since the epoch.
3. Fields this reader did not know, carried through.

Reading resolves the writer's schema the way Avro always does, so data from before a field was added, or
with the fields in another order, still reads:

``` java title="OrderEventAvro.java"
--8<-- "snippets/avro/OrderEventAvro.java:readinto"
```
{ .annotate }

1. Null when the writer's field order matches; otherwise each field is read at its writer position.

## Using it in an app

The pet store's event log is all the Avro code the app has:

``` java title="AvroEventLog.java (written by the app)"
--8<-- "snippets/avro/AvroEventLog.java:append"

--8<-- "snippets/avro/AvroEventLog.java:decode"
```
{ .annotate }

1. Wrap and write the single-object encoding (a header with the schema fingerprint, then the body).
2. Read it back and unwrap to the record.

Avro refuses to instantiate classes it was not told to trust, so the app trusts the proto package:

``` java title="AvroEventLog.java (written by the app)"
--8<-- "snippets/avro/AvroEventLog.java:trust"
```
{ .annotate }

1. The wrappers' package, not the records' `java_package`. Add `bijnagte.recordbuf.avro.wkt` too if
   you use `Duration` or `Empty`. `-Dorg.apache.avro.SERIALIZABLE_PACKAGES` works as well.

The app depends on `recordbuf-avro`, which brings Apache Avro.

## Well-known types

| Proto | Record | Avro |
|---|---|---|
| `google.protobuf.Timestamp` | `Instant` | `long`, `timestamp-micros` |
| `google.protobuf.Duration` | `java.time.Duration` | the record `bijnagte.recordbuf.avro.wkt.Duration`: `seconds` (long) and non-negative `nanos` (int) |
| a [format field](../reference/options.md#avro-logical-types) (`UUID`, `LocalDate`, …) | the Java type | its Avro logical type, such as `string`/`uuid` |

The pet store has no `Duration` field. Avro's `nanos` is never negative: a duration splits into the
floor `seconds` and the remaining `nanos`, so −1.5 s is `{seconds: -2, nanos: 500000000}`. (Protobuf's
own `Duration` keeps both parts the same sign instead; the conversion handles the difference.) Round
trips of whole, sub-second and very large durations are pinned by the fixtures'
[`AvroInteropTest`]({{ repo_url }}/blob/main/fixtures/src/test/java/bijnagte/recordbuf/fixture/avro/AvroInteropTest.java)
and the Avro golden files.

## The failure shape

- **Bytes that are not this schema's single-object encoding** fail `fromByteBuffer` with Avro's own
  unchecked exceptions: `MissingSchemaException` when the fingerprint is unknown, `BadHeaderException`
  when there is no header.
- **An untrusted package** makes Avro refuse to instantiate the wrapper, with an error naming the
  class: trust the proto package as shown above.
- **A value that breaks a `not_null` constraint** fails when the record is built from the decoded
  fields, as a `ConstraintViolationException`, like every other way of building a record (see
  [Validation](validation.md)).
- **A message graph Avro cannot map** fails generation, naming the file and the message, rather than
  silently producing no Avro output.

## See it for yourself

Run the Spring sample (`./gradlew bootRun` in `samples/petstore`, JDK 25), place an order, then read
the event log, which is decoded from the Avro bytes:

```bash
curl -X POST localhost:8080/orders -H 'content-type: application/json' \
  -d '{"petIds":[{"id":"<a pet id from curl localhost:8080/pets>"}]}'
curl localhost:8080/events
```

Or in your own code, with the generated records on the classpath:

```java
ByteBuffer bytes = OrderEventAvro.of(event).toByteBuffer();
OrderEvent back = OrderEventAvro.fromByteBuffer(bytes).record();
assert back.equals(event);
```

## What it does not do

- **No schema registry client.** The wrapper works with the Confluent and Apicurio serdes, but you
  configure them.
- **No Avro IDL or `.avsc` input.** The `.proto` is the source; the schema is generated from it.
- **Flattened views are not flat in Avro.** They stay nested records, matching the protobuf wire.
- **One mode per run.** `avro_mode=native` generates Avro's own `SpecificCompiler` classes with
  converters instead of wrappers. The bytes are identical, but a run is one mode or the other.

## Next steps

- [Avro wrappers](../reference/bindings.md#avro-wrappers) in the reference: the fast path, carriers,
  cross-package graphs and native mode.
- [Avro logical types](../reference/options.md#avro-logical-types) for format fields.
- [Evolution and compatibility](evolution.md), for how unknown fields survive across versions.
