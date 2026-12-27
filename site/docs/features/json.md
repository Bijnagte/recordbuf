---
icon: simple/json
---
#:simple-json: JSON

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
  written back out, so a JSON client that is ahead of the server does not lose data on a round trip. The service that owns the schema can
  [reject them](evolution.md#rejecting-unknowns-in-the-service-that-owns-the-schema).

Jackson output is on by default (`option (recordbuf.jackson) = false;` turns it off for a file). It
needs `recordbuf-json` on the classpath.

!!! warning "Use Jackson 3's mapper"
    Use `tools.jackson.databind.json.JsonMapper`, not Jackson 2's `com.fasterxml.jackson.databind.ObjectMapper`.
    Jackson 2 does not see the generated serializers, and can write wrong JSON without an error: a `bytes`
    field becomes `{"empty":false}` and its data is lost. Avro brings Jackson 2 with it, so both can be on
    your classpath.

This is the app-facing JSON. The [proto3 JSON mapping](../guides/protobuf-java.md#the-interop-converter) (the canonical
format protobuf tools speak) is available separately through the protobuf-java interop.

## The `.proto`

``` proto title="petstore.proto"
--8<-- "snippets/json/petstore.proto:petdata"

--8<-- "snippets/json/petstore.proto:petmetadata"
```
{ .annotate }

1. In JSON, the oneof is a `"kind"` discriminator plus a `"dog"`, `"cat"` or `"bird"` property.
2. An `int64` is a JSON number (not the string proto3 JSON uses).
3. A `Timestamp` is an ISO-8601 string, and so is a `Duration`: `"PT1.5S"`, not the `"1.5s"` of proto3 JSON.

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
  "addedAt" : "2026-12-01T10:15:30Z"
}
```

The three views a `Pet` flattens (`PetId`, `PetData`, `PetMetadata`) are one flat object. The UUID
and the timestamp are strings, the enum is its constant name, and the oneof is the `"kind"`
discriminator next to the member it names. The unset `updatedAt` is left out: a well-known type is
a message field, so it is absent, not its zero value. Plain scalars and enums are
always written, defaults included: a `Pet` with no status has `"status" : "PET_STATUS_UNSPECIFIED"`.
Mark the field `optional` to tell unset from the default.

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

## Publishing the shape: JSON Schema and OpenAPI

The `.proto` decides the JSON, so it can also describe it. With `jsonSchema = true` in the build plugin,
recordbuf writes a [JSON Schema](../reference/json-schema.md) with two definitions for a message that clients
both send and receive. `PetData` is what the record writes:

``` json title="petstore.schema.json (generated)"
--8<-- "snippets/json/petstore.schema.json:output"
```

Every property is always there, so all are required, and a `kind` of `"dog"` comes with a `dog`. `PetDataInput` is
what a client sends. It has the same properties and limits, but only `name` is required, and `kind` may be left out:

``` json title="petstore.schema.json (generated)"
--8<-- "snippets/json/petstore.schema.json:input"
```

A message is an input when an rpc takes it or its `.proto` says so; see
[Output and input](../reference/json-schema.md#output-and-input).

**Use it for your OpenAPI document.** OpenAPI libraries infer schemas from Java classes, and that is not
enough for these records. springdoc and SmallRye get the property names right but miss the required
fields and constraints of `Pet`, the values of `kind`, and the rule that only one member is set.
Micronaut's describes a set `status` in a way no value matches. OpenAPI 3.1 uses the same JSON Schema
dialect recordbuf generates (2020-12), so the generated definitions can take the place of the inferred
ones. In Spring, with springdoc:

``` java title="OpenApiConfig.java (written by the app)"
--8<-- "snippets/json/OpenApiConfig.java:schemas"
```
{ .annotate }

1. springdoc still builds the paths and operations from the controllers. A request body refers to its input
   definition, and responses keep the output one.
2. Only the `$ref` paths change, from `#/$defs/` to `#/components/schemas/`.
3. The generated definition replaces the inferred one of the same name. The definitions it refers to come along;
   messages no endpoint uses stay out.

The [pet store samples](../guides/petstore.md) do this in three frameworks, and one shared test checks
that each serves exactly the generated schemas and that real responses match them:

| Framework | OpenAPI library | Where the schemas go in |
|---|---|---|
| Spring Boot | springdoc | an `OpenApiCustomizer` (above) |
| Quarkus | SmallRye OpenAPI | an `OASFilter` that runs at build time (`openapi/RecordbufSchemaFilter`) |
| Micronaut | Micronaut OpenAPI | a controller that serves the compiled document (`openapi/OpenApiController`) |

Serve OpenAPI 3.1, not 3.0, which has no `const` or `"type": "null"`. Front ends can generate
[TypeScript types](../reference/json-schema.md#typescript-types) from the document.

## The failure shape

An enum is written as its constant's name. A read also accepts its number, as proto3 JSON does, and rejects
a name or number the enum does not have, unless the mapper is told to
[keep them](evolution.md#passing-them-on-in-json). The same goes for a `kind` that names no member of the oneof.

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

## Inline oneof members

By default a set member is a property of its own. Many hand-written JSON APIs have the member's fields beside the
discriminator instead, and so do TypeScript unions. One option on the oneof gives that shape:

``` proto title="pet.proto"
--8<-- "snippets/json/inline.proto:pet"
```

=== "Inline"

    ``` json
    --8<-- "snippets/json/pet-inline.json"
    ```

=== "Default"

    ``` json
    --8<-- "snippets/json/pet-default.json"
    ```

A scalar, enum or well-known-type member has no fields to put there, so it keeps its property:
`{"kind": "sku", "sku": "A-1"}`. Only Jackson JSON and [JSON Schema](../reference/json-schema.md) change. The Java
types, the protobuf wire, Avro and GraphQL are the same in both styles.

**Which one?** Choose inline to match an API that has this shape, or for the clients that expect it. The default works the
same for every member, and does not need the discriminator to be read. Choose before you have clients: switching the
style breaks them, and so does renaming a member, whose name is the value of the discriminator.

**Reading.** The discriminator says which member is set, so a client has to send it:

| JSON | Result |
|---|---|
| `{"kind": "dog"}` | a dog with its defaults |
| `{"kind": "dog", "breed": "Lab", "indoor": true}` | a dog. `indoor` is a cat's, so here it is an unknown property |
| `{"breed": "Lab"}` | fails: `"kind" is missing, but "breed" is a property of its member "dog"` |
| `{"kind": "fish", "scales": true}` | fails: `unknown member "fish"` |

A mapper that [keeps unknown values](evolution.md#passing-them-on-in-json) reads the last two as well, with no member
set.

**In Java** nothing changes, with one thing to know: a member that was read from JSON on its own can hold unknown
properties. They are left out when it is written inline, as those of a flattened view are.

**Names.** Two members may have a field of the same name, even with another type. A member's field may not have the name of
another property of the message, such as `name` or `kind`: that fails generation. `json_name` renames a field.

**As Java types.** A [sealed message](sealed.md) has this JSON too, and a record for each member.

**Where it does not work.** With `micronaut_serde`, or a member whose file has Jackson off, everything generates, but
reading or writing the message as JSON fails and says why. SmallRye GraphQL builds an input type from the
record's JSON creator, so it cannot use such a message as an input: give it a request message in the default style.

## Fitting an existing API

Records can take over JSON that other code wrote, such as stored documents:

``` proto
message Pet {
  Status status = 1 [(recordbuf.json_omit_default) = true];
  repeated string tags = 2 [(recordbuf.json_omit_default) = true];
  string name = 3 [(recordbuf.json_alias) = "petName"];
  oneof kind {
    option (recordbuf.json_oneof_style) = RECORDBUF_JSON_ONEOF_STYLE_INLINE;
    Dog dog = 4 [(recordbuf.json_alias) = "hound"];
  }
}
```

- **`json_alias`** adds a name to read by, and can be there more than once. On a oneof member the discriminator may have
  it too: `{"kind": "hound", "breed": "Lab"}` is a dog. A record always writes the property's own name, so
  reading and writing a document replaces the alias. When a document has a property under two of its names, the last wins.
- **`json_omit_default`** leaves the property out when the field has its default: zero, `false`, an empty string, list or
  map, or the enum's zero constant. Reading gives the default back, so nothing is lost. That is why generation fails on a
  field that has presence, which is left out when it is not set, or that is `not_null`. A field of a flattened view that
  can be null is always written, because it says that the view is there.
- **A value that needs its own reading**, such as a number where a string belongs, can have a deserializer of yours:
  put Jackson's `@JsonDeserialize` on the field with
  [`field_java_annotation`](../reference/options.md#adding-your-own-annotations).

With `micronaut_serde`, defaults are written all the same, and the discriminator is read by the members' own names only.

## What it does not do

- **Not proto3 JSON.** Numbers stay numbers, oneofs are flat, durations are ISO-8601 and
  views are flattened. Use the protobuf-java interop when you need the canonical mapping.
- **One error at a time.** Jackson stops at the first failure; wire decode collects them all.
- **No Jackson 2.** The generated serializer annotations and `recordbuf-json` are Jackson 3
  (`tools.jackson`), and a Jackson 2 mapper [can lose data](#how-it-works).

## Next steps

- [Bindings](../reference/bindings.md#json) for the JSON rules and the module.
- [JSON Schema bridge](../reference/json-schema.md) for what each proto type and constraint becomes.
- [Options](../reference/options.md) for `json_name`, `json_alias`, `json_omit_default`, `json_oneof` and `json_oneof_style`.
- [Evolution and compatibility](evolution.md), for what `jsonExtras` does across versions.
