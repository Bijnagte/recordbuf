# GraphQL bridge

The GraphQL bridge is opt-in, because its generated wiring references graphql-java. Turn it on for every file with the plugin parameter `graphql=on`, or for one file with `option (recordbuf.graphql) = true;`. The file option wins over the parameter, so `option (recordbuf.graphql) = false;` opts one file out. GraphQL needs the Jackson surface: a file with the bridge on and `recordbuf.jackson = false` fails generation, and the error names both options.

For each enabled file, `pet.proto` gives two outputs:

- `graphql/<java package path>/pet.graphqls`, under the plugin's output directory: the schema. It holds an object type per message, the enums, the unions and the map entry types. Only output types are generated, so input types and mutations are not. The `Query` and `Subscription` roots are written by the app.
- `PetGraphQlWiring`, next to the records: a `GraphQlFileWiring` with the data fetchers, the union type resolvers and the edge and entity lookups. It never builds or embeds the schema.

Two enabled files of one request that would write the same outputs (the same file name in the same Java package, such as `a/pet.proto` and `b/pet.proto`) fail generation instead of one silently replacing the other.

The schema renders the proto the way the Jackson surface does:

- A oneof becomes a union. A scalar or enum case is wrapped in a small object type, because union members must be objects.
- A `map<K, V>` field becomes a list of key/value entry objects.
- `int64` is the `Long` scalar, serialized as a JSON number. A [format field](options.md#format-fields) of a known JDK type gets a precise scalar, and is still serialized as the string its format renders: `LocalDate` is `Date`, `LocalTime` is `LocalTime`, `LocalDateTime` is `LocalDateTime`, `Instant` and `OffsetDateTime` are `DateTime`, `Duration` is `Duration`, `BigDecimal` is `DecimalString` and `BigInteger` is `IntegerString`. `Date`, `DateTime` and `LocalTime` follow the same formats as graphql-java extended-scalars and carry `@specifiedBy` links. The two string scalars are named apart on purpose: extended-scalars' `BigDecimal` and `BigInteger` serialize as JSON numbers, while these keep scale and size in a string. Every other format type, such as `UUID` or `ZoneId`, stays `String`. The scalars also parse input, so your own queries can take them as arguments: see below. Other leaves render as Jackson renders them, and `json_name` and `json_ignored` apply.
- A oneof's union field takes the name `json_oneof` gives it when that is set, else the oneof's own name. So `oneof choice { option (recordbuf.json_oneof) = "pick"; ... }` is the field `pick` in GraphQL, the same as the Jackson discriminator property.
- A type named `Int`, `Float`, `String`, `Boolean`, `ID`, `Long`, `DateTime`, `Duration`, `Bytes`, `JSON`, `Query`, `Mutation` or `Subscription` (or starting with `_`) would clash with a built-in or shared GraphQL name, so generation fails and asks you to rename the message or enum.

The app depends on `io.github.bijnagte.recordbuf:recordbuf-graphql`, which brings graphql-java. It loads the generated `.graphqls` files and `RecordbufGraphQl.scalarsSchemaUrl()`, the declarations of the `Long`, `DateTime`, `Duration`, `Bytes`, `JSON`, `Date`, `LocalTime`, `LocalDateTime`, `DecimalString` and `IntegerString` scalars that every generated file shares. If your app declares a scalar with one of those names itself, drop your declaration and use these, or the merged schema rejects the redefinition. The runtime keeps that file (and the federation one) under `recordbuf/graphql/`, outside the `graphql/` directory Spring for GraphQL scans by default, so you add them by URL. A build copies the `.graphqls` files into classpath resources, as [fixtures/build.gradle](https://github.com/Bijnagte/recordbuf/blob/main/fixtures/build.gradle) does. `RecordbufGraphQl.configure(wiring, ...)` registers the scalars and the generated wirings on a `RuntimeWiring.Builder`.

Relationships are declared on the id field with `(recordbuf.ref)`. Each one adds an edge next to the raw id:

```proto
message Order {
  repeated string pet_ids = 2 [
    (recordbuf.java_type) = "java.util.UUID",
    (recordbuf.ref) = {type: "Pet", edge: "pets"}
  ];
}
```

`Order.pets` is then a list of `Pet`, beside `petIds`. A singular id gives a to-one edge. `type` names the target message, `edge` names the new field, and `key` (optional) names the target's key field. The key defaults to the target's `(recordbuf.entity)` key, or to `id`. The id and the key must have the same Java type, so `Pet.id` carries the same `java_type`.

An edge resolves through a DataLoader that the app registers once per referenced type, under the referenced record's class name (`Class#getName()`). With Spring for GraphQL, `BatchLoaderRegistry.forTypePair(UUID.class, Pet.class)` registers it under that name by default. With plain graphql-java, `DataLoaders.register` does. All the edges of one request batch into a single loader call. An id the loader does not return resolves to `null`, with a GraphQL error that names the record type and the id.

An edge that names a `key` other than the target's default key (its entity key, else `id`) matches ids against that field, so it reads a separate loader named `<class name>#<key field>` (`DataLoaders.name(Pet.class, "sku")`). Register it with `DataLoaders.register(registry, Pet.class, "sku", loader)`, or in Spring with `BatchLoaderRegistry.forName(...)`. A missing loader fails with a message that names the exact loader name it expected.

A singular id without presence (a plain `string`, integer or `bool` field, not `optional`) cannot tell unset from set, so the proto default (`""`, `0`, `false`) means no edge: the edge is `null`, with no loader call and no error. `optional` ids and `java_type` ids are `null` when unset; an `optional` `""` is a real id. Repeated ids are looked up as they are.

`(recordbuf.entity) = {key: "id"}` makes a message a Federation v2 entity. Its schema type carries `@key(fields: "id")`, and `_entities` lookups read through the same DataLoader as edges. The key is a singular string, integer or bool field that is always present: a oneof member, a `bytes`, `float` or `double` field fails generation. A relationship's `key` may not be a oneof member or `json_ignored` either. Relationships work without an entity key, and an entity key does not need a relationship.

`resolvable: false` declares a stub for an entity owned by another subgraph. The stub is a proto message with the same name as the entity, in this service's own proto package, that holds only its key field. The generator never synthesizes one. Its schema type carries `@key(..., resolvable: false)`, no loader is asked for it, and an edge to it resolves to a key-only record built from the id.

`RecordbufGraphQl.federated` builds the federated schema. It needs `com.apollographql.federation:federation-graphql-java-support` on the app's classpath; recordbuf-graphql only compiles against it. An app with no entities leaves it out and skips `federationSchemaUrl()`.

```mermaid
flowchart TB
  proto["pet.proto<br/>(recordbuf.graphql, ref and entity options)"] -->|"generator, graphql on"| sdl["pet.graphqls<br/>(output types, unions, edges, @key)"]
  proto --> wiring["PetGraphQlWiring<br/>(fetchers, type resolvers, edge and entity lookups)"]
  wiring --> rt["recordbuf-graphql runtime<br/>(RecordbufGraphQl, shared scalars, edge and entity helpers)"]
  app["App<br/>Query and Subscription SDL, one batch loader per referenced type"] --> rt
  app --> engine
  sdl --> engine["graphql-java<br/>(+ Apollo federation when entities exist)"]
  rt --> engine

  classDef external fill:#ffffff,stroke:#333333,color:#000000
  classDef internal fill:#eeeeff,stroke:#6666aa,color:#000000
  class proto,app,engine external
  class sdl,wiring,rt internal
```

The [pet store sample](https://github.com/Bijnagte/recordbuf/blob/main/samples/petstore/README.md#how-the-graphql-side-works) runs all of this: edges, federation entities and a `watchOrder` subscription.

## Scalars as arguments

The shared scalars parse variables and literals as well as serialize, so an app can use them as argument and input-field types. Text scalars parse through the same strict formats as the rest of recordbuf, so malformed input is a GraphQL error, never a default value.

| Scalar | Accepts | Parses to |
|---|---|---|
| `Date`, `LocalTime`, `LocalDateTime` | an ISO-8601 string (`10:15` is accepted for `LocalTime`) | `LocalDate`, `LocalTime`, `LocalDateTime` |
| `DateTime` | an RFC 3339 string with an offset or `Z` | `OffsetDateTime`, keeping the offset sent |
| `Duration` | an ISO-8601 duration string | `Duration` |
| `DecimalString`, `IntegerString` | a string, or a number | `BigDecimal`, `BigInteger` |
| `Long` | an integer, or an integral string | `Long` |
| `Bytes` | a standard base64 string | `Bytes` |
| `JSON` | any JSON value or GraphQL literal | maps, lists and primitives |

## Opting out of a scalar

A format field of a known JDK type gets its scalar by default. To keep some types as `String`, list them in the `graphql_plain_types` plugin parameter, joined with `+` (a comma separates plugin parameters):

```
--recordbuf_out=graphql=on,graphql_plain_types=java.time.LocalDate+java.math.BigDecimal:src/main/java
```

Only the types that have a scalar can be named: `java.time.LocalDate`, `LocalTime`, `LocalDateTime`, `Instant`, `OffsetDateTime`, `Duration`, `java.math.BigDecimal` and `BigInteger`. Any other name fails generation, so a typo is not silently ignored. The wiring is unchanged, because the value was already the string its format renders.
