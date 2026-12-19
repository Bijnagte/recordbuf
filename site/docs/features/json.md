# JSON

Read and write your records as JSON with a plain Jackson 3 `JsonMapper`: no module to register, no
DTOs, no mixins. Every generated record carries its own Jackson annotations, so the JSON shape is
decided by the `.proto` and is the same in every app that uses the records.

## How it works

- **Annotations on the record.** Each component gets `@JsonProperty` with its JSON name (lowerCamel
  by default, `json_name` to rename), and each field that needs a custom format carries its own
  serializer and deserializer. Nothing is configured on the mapper.
- **A generated creator.** Each record reads JSON through a static `@JsonCreator`, `fromJson`, which
  applies the proto3 defaults and binds the oneofs.
- **Flat where Java is flat.** A oneof is a discriminator property plus one property per member,
  and a flattened view's fields are the record's own properties.
- **Unknown properties are kept.** A property the record does not know lands in `jsonExtras` and is
  written back out, so a JSON client that is ahead of the server does not lose data on a round trip.

Jackson output is on by default (`option (recordbuf.jackson) = false;` turns it off for a file). It
needs `recordbuf-json` on the classpath.

This is the app-facing JSON. The [proto3 JSON mapping](../reference/bindings.md) (the canonical
format protobuf tools speak) is available separately through the protobuf-java interop.

## The `.proto`

``` proto title="petstore.proto"
--8<-- "snippets/json/petstore.proto:petdata"

--8<-- "snippets/json/petstore.proto:petmetadata"
```
{ .annotate }

1. In JSON, the oneof is a `"kind"` discriminator plus a `"dog"`, `"cat"` or `"bird"` property.
2. An `int64` is a JSON number (not the string proto3 JSON uses).
3. A `Timestamp` is an ISO-8601 string. `jackson_format = "canonical"` switches a field to the proto3
   JSON form.

## The JSON

A `Pet`, written by a plain `JsonMapper`:

```json
{
  "id" : "3f2b8c1e-9a4d-4e7b-8c21-5d6f0a1b2c3d",
  "name" : "Rex",
  "status" : "PET_STATUS_AVAILABLE",
  "tags" : [ "friendly" ],
  "priceCents" : 12000,
  "kind" : "dog",
  "dog" : {
    "breed" : "Beagle",
    "goodBoy" : true
  },
  "addedAt" : "2026-12-01T10:15:30Z",
  "updatedAt" : "1970-01-01T00:00:00Z"
}
```

The three views a `Pet` flattens (`PetId`, `PetData`, `PetMetadata`) are one flat object. The UUID
and the timestamps are strings, the enum is its constant name, and the oneof is the `"kind"`
discriminator next to the member it names. An unset `Timestamp` is its zero value, the epoch, so
`updatedAt` is written rather than left out.

## The generated Java

``` java title="PetData.java"
--8<-- "snippets/json/PetData.java:record"
```
{ .annotate }

1. The JSON name. The Jakarta constraints sit beside it (see [Validation](validation.md)).
2. A JSON `null` reads as the proto3 default, `0`.
3. The oneof's Java value is a sealed interface, hidden from JSON; the flat properties below stand
   in for it.
4. Unknown JSON properties, kept and written back out. They are JSON-only: never written to the
   protobuf wire.

The oneof's JSON surface is a discriminator getter and one getter per member:

``` java title="PetData.java"
--8<-- "snippets/json/PetData.java:oneof"
--8<-- "snippets/json/PetData.java:dog"
```
{ .annotate }

1. The JSON name of the member that is set, or null. `json_oneof` renames the property.

Reading goes through the generated creator:

``` java title="PetData.java"
--8<-- "snippets/json/PetData.java:creator"
```
{ .annotate }

1. Picks the member from the discriminator and the member properties, and rejects two members at
   once.
2. Through the canonical constructor, so every check of [Validation](validation.md) applies.

A format field carries its own serializer, so no module is needed:

``` java title="Pet.java"
--8<-- "snippets/json/Pet.java:addedat"
```
{ .annotate }

1. ISO-8601 for an `Instant`, on this accessor only.
2. The flat accessor of the flattened `PetMetadata` view.

## Using it in an app

The Spring sample's REST controllers take and return the records directly:

``` java title="PetController.java (written by the app)"
--8<-- "snippets/json/PetController.java:create"
```
{ .annotate }

1. Spring's Jackson reads the body into `PetData` and runs the `Validator` (`@Valid`); the response
   is the `Pet` record.

Your own classes that hold `Bytes`, `FieldMask` or `Empty` need the module:
`JsonMapper.builder().findAndAddModules()` or `addModule(new RecordbufJsonModule())`. Generated records
never do.

## The failure shape

Jackson stops at the first error. `JsonViolations` (in `recordbuf-json`) turns a field-level failure
into the same `ConstraintViolationException` that wire decode and the constructor throw, with the
JSON property path:

```text
{"name":"Rex","priceCents":"lots"}  read as PetData
  1 constraint violation on PetData: priceCents: type mismatch: Cannot deserialize value of
  type `long` from String "lots": not a valid `long` value

{"id":"not-a-uuid","name":"Rex"}  read as Pet
  1 constraint violation on Pet: id: type mismatch: Cannot deserialize value of type
  `java.util.UUID` from String "not-a-uuid": Invalid UUID string: not-a-uuid
```

Two members of one oneof (`{"name":"Rex","dog":{…},"cat":{…}}`) is not a field-level failure:
`JsonViolations.from` returns `null`, and Jackson's own message reads `oneof kind has more than one
member set: [dog, cat]`.

A syntax error (truncated or malformed JSON) is not translated either. The sample turns both into
an HTTP 400:

``` java title="RestExceptionHandler.java (written by the app)"
--8<-- "snippets/json/RestExceptionHandler.java:unreadable"
```
{ .annotate }

1. A field-level failure becomes the same 400 "Invalid request" problem as a `Validator` violation.
2. Anything else is a plain malformed body.

## See it for yourself

```java
JsonMapper mapper = JsonMapper.builder().build();

PetData data = mapper.readValue(
    "{\"name\":\"Rex\",\"dog\":{\"breed\":\"Beagle\"},\"color\":\"brown\"}", PetData.class);
data.jsonExtras();               // {color="brown"}: kept, not rejected
mapper.writeValueAsString(data); // ... "dog":{"breed":"Beagle","goodBoy":false},"color":"brown"}

Pet back = mapper.readValue(mapper.writeValueAsString(pet), Pet.class);
back.equals(pet);                // true
```

Or run the Spring sample (`./gradlew bootRun` in `samples/petstore`) and `curl localhost:8080/pets`.

## What it does not do

- **Not proto3 JSON.** Numbers stay numbers, oneofs are flat, timestamps are ISO-8601 by default and
  views are flattened. Use the protobuf-java interop when you need the canonical mapping.
- **One error at a time.** Jackson stops at the first failure; wire decode collects them all.
- **No Jackson 2.** The generated annotations and `recordbuf-json` are Jackson 3 (`tools.jackson`).
- **No absent timestamps.** An unset `Timestamp` is written as its zero value, the epoch.

## Next steps

- [Bindings](../reference/bindings.md) for the full JSON rules and the module.
- [Options](../reference/options.md) for `json_name`, `json_oneof` and `jackson_format`.
- [Evolution and compatibility](evolution.md), for what `jsonExtras` does across versions.
