# GraphQL bridge

The GraphQL bridge is opt-in, because its generated wiring references graphql-java. Turn it on for every file with the plugin parameter `graphql=on`, or for one file with `option (recordbuf.graphql) = true;`. The file option wins over the parameter, so `option (recordbuf.graphql) = false;` opts one file out. GraphQL needs the Jackson surface: a file with the bridge on and `recordbuf.jackson = false` fails generation, and the error names both options.

For each enabled file, `pet.proto` gives two outputs:

- `graphql/<java package path>/pet.graphqls`, under the plugin's output directory: the schema. It holds an object type for each message (except one declared as input only), an input type for each message that an input root reaches (see [Input types](#input-types)), the enums, the unions and the map entry types. The `Query`, `Mutation` and `Subscription` roots are written by the app.
- `PetGraphQlWiring`, next to the records: a `GraphQlFileWiring` with the data fetchers, the union type resolvers and the edge and entity lookups. It never builds or embeds the schema.

Two enabled files of one request that would write the same outputs (the same file name in the same Java package, such as `a/pet.proto` and `b/pet.proto`) fail generation instead of one silently replacing the other.

The schema renders the proto the way the Jackson surface does:

- A oneof becomes a union. A scalar or enum case is wrapped in a small object type, because union members must be objects.
- A `map<K, V>` field becomes a list of key/value entry objects.
- `int64` is the `Long` scalar, serialized as a JSON number. A [format field](options.md#format-fields) of a known JDK type gets a precise scalar, and is still serialized as the string its format renders: `LocalDate` is `Date`, `LocalTime` is `LocalTime`, `LocalDateTime` is `LocalDateTime`, `Instant` and `OffsetDateTime` are `DateTime`, `Duration` is `Duration`, `BigDecimal` is `DecimalString` and `BigInteger` is `IntegerString`. `Date`, `DateTime` and `LocalTime` follow the same formats as graphql-java extended-scalars and carry `@specifiedBy` links. The two string scalars are named apart on purpose: extended-scalars' `BigDecimal` and `BigInteger` serialize as JSON numbers, while these keep scale and size in a string. Every other format type, such as `UUID` or `ZoneId`, stays `String`. The scalars also parse input, so your own queries can take them as arguments: see below. Other leaves render as Jackson renders them, and `json_name` applies.
- A oneof's union field takes the name `json_oneof` gives it when that is set, else the oneof's own name. So `oneof choice { option (recordbuf.json_oneof) = "pick"; ... }` is the field `pick` in GraphQL, the same as the Jackson discriminator property. The oneof's field in an input type takes the same name.
- A type named `Int`, `Float`, `String`, `Boolean`, `ID`, `Long`, `DateTime`, `Duration`, `Bytes`, `JSON`, `Query`, `Mutation` or `Subscription` (or starting with `_`) would clash with a built-in or shared GraphQL name, so generation fails and asks you to rename the message or enum. A generated name that another type already holds fails the same way: a message named `PetInput` next to a `Pet` with an input type clashes (see [Input types](#input-types)).

The app depends on `io.github.bijnagte.recordbuf:recordbuf-graphql`, which brings graphql-java. It loads the generated `.graphqls` files and `RecordbufGraphQl.scalarsSchemaUrl()`, the declarations of the `Long`, `DateTime`, `Duration`, `Bytes`, `JSON`, `Date`, `LocalTime`, `LocalDateTime`, `DecimalString` and `IntegerString` scalars that every generated file shares. If your app declares a scalar with one of those names itself, drop your declaration and use these, or the merged schema rejects the redefinition. The runtime keeps that file (and the federation one) under `recordbuf/graphql/`, outside the `graphql/` directory Spring for GraphQL scans by default, so you add them by URL. With the [Gradle plugin](../setup/gradle.md) the `.graphqls` files are in the generated resources and so on the classpath, with no copy step; other builds copy them into classpath resources. `RecordbufGraphQl.configure(wiring, ...)` registers the scalars and the generated wirings on a `RuntimeWiring.Builder`.

Relationships are declared on the id field with `(recordbuf.ref)`. Each one adds an edge next to the raw id:

```proto
message Order {
  repeated string pet_ids = 2 [
    (recordbuf.java_type) = "java.util.UUID",
    (recordbuf.ref) = {type: "Pet", edge: "pets"}
  ];
}
```

`Order.pets` is then a list of `Pet`, beside `petIds`. A singular id gives a to-one edge. `type` names the target message, `edge` names the new field, and `key` (optional) names the target's key field. The key defaults to the target's `(recordbuf.entity)` key, or to `id`. The id and the key must have the same Java type, so `Pet.id` carries the same `java_type`. The id field can also be an id view, typed as the view the target's key flattens: see [Id views](#id-views).

An edge resolves through a DataLoader that the app registers once per referenced type, under the referenced record's class name (`Class#getName()`). With Spring for GraphQL, `BatchLoaderRegistry.forTypePair(UUID.class, Pet.class)` registers it under that name by default (an [id view](#id-views) key registers the view class, `forTypePair(PetId.class, Pet.class)`). With plain graphql-java, `DataLoaders.register` does. All the edges of one request batch into a single loader call. An id the loader does not return resolves to `null`, with a GraphQL error that names the record type and the id.

An edge that names a `key` other than the target's default key (its entity key, else `id`) matches ids against that field, so it reads a separate loader named `<class name>#<key field>` (`DataLoaders.name(Pet.class, "sku")`). Register it with `DataLoaders.register(registry, Pet.class, "sku", loader)`, or in Spring with `BatchLoaderRegistry.forName(...)`. A missing loader fails with a message that names the exact loader name it expected.

A singular id without presence (a plain `string`, integer or `bool` field, not `optional`) cannot tell unset from set, so the proto default (`""`, `0`, `false`) means no edge: the edge is `null`, with no loader call and no error. `optional` ids and `java_type` ids are `null` when unset; an `optional` `""` is a real id. Repeated ids are looked up as they are.

`(recordbuf.entity) = {key: "id"}` makes a message a Federation v2 entity. Its schema type carries `@key(fields: "id")`, and `_entities` lookups read through the same DataLoader as edges. The key is a singular string, integer or bool field that is always present: a oneof member, a `bytes`, `float` or `double` field fails generation. It can also be a flattened [id view](#id-views), whose fields are then the key. A relationship's `key` may not be a oneof member. Relationships work without an entity key, and an entity key does not need a relationship.

`resolvable: false` declares a stub for an entity owned by another subgraph. The stub is a proto message with the same name as the entity, in this service's own proto package, that holds only its key field. The generator never synthesizes one. Its schema type carries `@key(..., resolvable: false)`, no loader is asked for it, and an edge to it resolves to a key-only record built from the id.

`RecordbufGraphQl.federated` builds the federated schema. It needs `com.apollographql.federation:federation-graphql-java-support` on the app's classpath; recordbuf-graphql only compiles against it. An app with no entities leaves it out and skips `federationSchemaUrl()`.

A framework that runs the federation transform itself, such as Netflix DGS, cannot call `federated`. It takes the two pieces `federated` installs instead: `RecordbufGraphQl.entitiesFetcher(wiring...)` is the `_entities` data fetcher and `RecordbufGraphQl.entityTypeResolver(wiring...)` is the `_Entity` type resolver, merged with the same rules (a type wired twice throws `IllegalArgumentException`). Neither touches the federation library, which the framework brings. In DGS they are the two overrides of a `DgsFederationResolver`.

```mermaid
flowchart TB
  proto["pet.proto<br/>(recordbuf.graphql, ref and entity options)"] -->|"generator, graphql on"| sdl["pet.graphqls<br/>(object and input types, unions, edges, @key)"]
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

The [pet store sample](https://github.com/Bijnagte/recordbuf/blob/main/samples/petstore/README.md#how-the-graphql-side-works) runs all of this: edges, federation entities keyed by id views and a `watchOrder` subscription.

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

## Input types

A message gets an input type when an input root reaches it. An input type is named `<Name>Input`: the input of `Pet` is `PetInput`. A mutation takes it as an argument, and the app reads the argument into the same `Pet` record, so there are no separate input classes.

An input root is a message declared as one, or the request type of an rpc in a `service` of a generated file. Declare the message's use with `(recordbuf.graphql_usage)`:

| Declaration | Object type | Input type |
|---|---|---|
| none, or `RECORDBUF_GRAPHQL_DEFAULT` | yes | only when an input root reaches it |
| `RECORDBUF_GRAPHQL_OUTPUT` | yes | no; an input root that reaches it fails generation |
| `RECORDBUF_GRAPHQL_INPUT` | no | yes |
| `RECORDBUF_GRAPHQL_BOTH` | yes | yes |

```proto
message PlaceOrderRequest {
  option (recordbuf.graphql_usage) = RECORDBUF_GRAPHQL_INPUT;
  repeated PetId pet_ids = 1 [(recordbuf.constraints) = {not_empty: true}];
  map<string, string> attributes = 2;
}
```

Every request type of an rpc is an input root without any declaration. `CreatePet(PetData)` makes `PetData` an input root, and `PetDataInput` is generated next to `PetData`. A well-known request type such as `google.protobuf.Empty` is skipped, since it maps to a scalar. A request type declared `RECORDBUF_GRAPHQL_OUTPUT` fails generation. The GraphQL bridge reads the `service` declaration for its request types only and writes no GraphQL resolvers for it; the [gRPC stubs](grpc.md), on by default, are generated from the same declaration.

```proto
service PetService {
  rpc CreatePet(PetData) returns (Pet);
  rpc ListPets(ListPetsRequest) returns (ListPetsResponse);
}
```

The rules:

- **Reach.** An input root gives an input type to every message it reaches through message fields, map values and oneof members. A reached message keeps its object type unless it is declared `RECORDBUF_GRAPHQL_INPUT`. The walk does not follow well-known types.
- **Breaking.** Declaring a message `RECORDBUF_GRAPHQL_INPUT` removes its object type. A regular type that names it then fails generation, so an existing schema changes wherever such a declaration applies.
- **Same run.** Everything an input root reaches must be generated in the same protoc run, with the GraphQL bridge on. Otherwise generation fails, naming the message and its file, so a schema never refers to an input type it does not define. Every such conflict is reported in one error.
- **Names.** A nested message joins its outer names, as on the object type (`Order.Line` is `OrderLineInput`). A oneof's input is `<Owner><Oneof>Input` and a map's entry input is `<Owner><Field>EntryInput`. Object and input types share one name space.
- **Nullability.** Every field is nullable, so a client can omit it. A field with `(recordbuf.constraints) = {not_null: true}` is `!`. A repeated field is `[T!]`. A map is a list of entry inputs, each with a non-null `key`; the `value` is non-null for a scalar or enum and nullable for a message.
- **Oneofs.** A oneof is one field of type `<Owner><Oneof>Input`, an input object marked `@oneOf` with one nullable field per member. The client sets exactly one member.
- **Omitted.** An input has no `ref` edge fields (the raw ids stay) and no federation `@key`. A message with no input fields gets a `_: Boolean` placeholder, which the argument reader drops.

The pet store generates these inputs (abridged):

```graphql
input PetDataInput {
  name: String
  status: PetStatus
  tags: [String!]
  priceCents: Long
  kind: PetDataKindInput
}

input PetDataKindInput @oneOf {
  dog: DogInput
  cat: CatInput
  bird: BirdInput
}

input PetIdInput {
  id: String!
}

input PlaceOrderRequestInput {
  petIds: [PetIdInput!]
  attributes: [PlaceOrderRequestAttributesEntryInput!]
}

input PlaceOrderRequestAttributesEntryInput @recordbufMapEntry {
  key: String!
  value: String!
}
```

The `@recordbufMapEntry` directive comes from the shared runtime schema, so load it with the scalars.

### Reading an argument

The app writes the `Mutation` root. The pet store's `createPet` takes the `PetDataInput` from the list above:

```graphql
type Mutation {
  createPet(input: PetDataInput!): Pet!
}
```

```java
@Controller
class PetGraphQlController {

  private final PetService pets;
  private final Validator validator;

  @MutationMapping
  Pet createPet(DataFetchingEnvironment env) {
    PetData data = Inputs.argument(env, "input", PetData.class);
    return pets.create(GraphQlValidation.validated(validator, data));
  }
}
```

`Inputs.argument` reads the argument into the record that the input type was generated from. It returns `null` only when a nullable argument is omitted or `null`. It walks the value along its GraphQL type and rewrites the two places where the GraphQL shape differs from the Jackson shape, then reads the record through its own Jackson surface:

- a `@oneOf` input becomes its one set member, placed beside the other fields;
- a list of `@recordbufMapEntry` inputs becomes a map keyed by `key`;
- a scalar is rendered as the text its format reads, so a `Date` becomes `2020-02-29`, and an enum goes by name.

A `DateTime` read into an `Instant` keeps the instant, and the offset it was sent with is dropped.

A value the record cannot hold fails with a `GraphqlErrorException`. It is never defaulted. Its message names the input path, such as `input.id`, and its `inputPaths` extension lists the paths. The path follows the record's JSON shape: a oneof member appears directly under its parent, without the oneof field's own segment (`input.phone.number`, not `input.contact.phone.number`), and a map value appears by key (`input.labels[k].street`), not by entry index.

Only what Jackson enforces is checked there: `not_null`, and values that cannot be read, such as a `java_type` UUID that does not parse. Constraints such as `not_empty` or `not_blank` are not run. Validate the record with the app's `Validator`, as the REST and gRPC services do. The pet store's `GraphQlValidation.validated` runs it and throws a `ConstraintViolationException` on any violation.

With Spring for GraphQL, an exception that no handler maps becomes an internal error. Map `GraphqlErrorException` in a `@GraphQlExceptionHandler`, as the pet store's `GraphQlErrorAdvice` does:

```java
@GraphQlExceptionHandler
GraphQLError unreadableInput(GraphqlErrorException e, DataFetchingEnvironment environment) {
  return GraphqlErrorBuilder.newError(environment)
      .errorType(ErrorType.BAD_REQUEST)
      .message(e.getMessage())
      .extensions(e.getExtensions())
      .build();
}
```

Match the outer exception, not its cause. The cause is the underlying violation, and a handler for it answers without the input path. Plain graphql-java reports the exception as a field error with the field's path, so it needs no mapping.

## Views

A composite, a message that flattens [views](options.md#views), is flat in GraphQL as it is in Jackson JSON, and each view becomes an interface:

- **Interfaces.** A view that has an object type and at least one field gets an SDL `interface`, named like its Java view interface (`PetIdView`), in its own file's schema only. Its fields are the view's fields and oneof unions, without edges. A view declared `RECORDBUF_GRAPHQL_INPUT` has no object type and gets no interface.
- **Views without a schema.** When a view's file has the GraphQL bridge off (in this run, or `option (recordbuf.graphql) = false` on an imported file), no schema declares its interface. A composite in another file then implements no interface for it and declares the view's union and map entry types itself, named after the composite, as for an input-only view. A view of an imported file without that option keeps its interface, so the view's module must generate its GraphQL schema.
- **Flat object types.** A composite's object type has every field of its view tree as its own field, and the views' edges too. A field reached through a nullable view is nullable, though an unset enum of a present view still resolves to its zero value, as on the view's own type. The type implements the interface of each view it requires through required flattened fields (no `nullable`), and the interfaces those views require in turn, as GraphQL wants them all listed. A view's own object type implements its interface.
- **Flat input types.** A composite's input type is flat as well (`UpdatePetRequestInput` has `id`, `name`, `kind` and the rest), with no interfaces, since GraphQL input types have none. `Inputs.argument` reads it into the composite record through its flat JSON.
- **Breaking.** Flattening an existing field keeps its protobuf wire, proto3 JSON and Avro shape, but changes its Jackson JSON, JSON Schema and GraphQL to the flat shape. Jackson input in the old nested shape is ignored, not rejected: a nullable view reads back null (a required one empty).

From the pet store's schema (abridged):

```graphql
interface PetIdView {
  id: String
}

type PetId implements PetIdView {
  id: String
}

type Pet implements PetIdView & PetDataView & PetMetadataView @key(fields: "id") {
  id: String
  name: String!
  kind: PetDataKind
  addedAt: DateTime
}
```

**Interface type resolvers.** An interface is open: the types that implement it can be declared in other files, which no single file's wiring can see. Each generated wiring lists the interfaces it declares and the record class of each of its object types that implements one. `RecordbufGraphQl.configure(wiring, fileWirings...)` merges them and gives each interface one type resolver, which maps a record to its object type by class. Pass the wirings of every file of the schema to one `configure` call: a record whose file wiring was not passed fails to resolve, with an error that names the interface and the class.

### Id views

An *id view* is a view that identifies an entity. It may have more than one field, which makes a composite key. Every view record has a `toKey()` (see [Generated output](generated-output.md#views)), so any view can be one.

- **Entity key.** `(recordbuf.entity) = {key: "pet_id"}` can name a flattened view field, which must be required (not `nullable`): an entity always has its key. The key is then every field of the view, transitively, and `@key(fields:)` lists them flat: `@key(fields: "id")` for `PetId`, `@key(fields: "tenantId id")` for a two-field view. Each of those fields must be a singular string, integer or bool field, and not a oneof member.
- **Refs.** `(recordbuf.ref)` can sit on a field typed as the id view, singular or repeated. The ref field itself is not flattened. It matches a target whose entity key is a flattened field of the same view, and a ref and a key that hold different views, or a view and a scalar, fail generation. A singular id view that is null has no edge.
- **Stubs.** An entity declared `resolvable: false` can be keyed by an id view too. Its stub record is built from the view, without a loader.
- **Loaders.** Edges and `_entities` lookups read the target's loader under its default name, `DataLoaders.name(Pet.class)`, and the loader is keyed by the id view record. The generated wiring passes every id through `toKey()` first. `_entities` converts the representation's key fields into the view record with Jackson, then calls `toKey()`. So a loader's map keys are view records without unknown fields or JSON extras: the ones `toKey()` returns, or records built with the builder. With Spring for GraphQL, register `BatchLoaderRegistry.forTypePair(PetId.class, Pet.class)`.
- **The id field nests.** A ref field is a view field that is not flattened, so a repeated id view is a list of objects: `petIds: [PetId!]!` on the object type, `[PetIdInput!]` on input types, and `"petIds": [{"id": "..."}]` in JSON.

A two-field id view, as in the fixtures' `graphql_views.proto` (abridged):

```proto
message TenantAnimalId {
  option (recordbuf.view) = {};
  string tenant_id = 1;
  string id = 2;
}

message Animal {
  option (recordbuf.entity) = {key: "animal_id"};
  TenantAnimalId animal_id = 1 [(recordbuf.flatten) = {}];
  string name = 2;
}

message Visit {
  repeated TenantAnimalId animal_ids = 1 [(recordbuf.ref) = {type: "Animal", edge: "animals"}];
}
```

```graphql
type Animal implements TenantAnimalIdView @key(fields: "tenantId id") {
  tenantId: String!
  id: String!
  name: String!
}

type Visit {
  animalIds: [TenantAnimalId!]!
  animals: [Animal]!
}
```

All the edges of a request still batch into one loader call per target type.
