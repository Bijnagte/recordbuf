---
icon: simple/graphql
---
#:simple-graphql: GraphQL bridge

The bridge writes a GraphQL schema and its graphql-java wiring from your `.proto`. This page is the full set of rules; [GraphQL](../features/graphql.md) walks through one app.

```mermaid
{{ flow_style }}
flowchart LR
  proto(["pet.proto"]) -->|generator| sdl["pet.graphqls<br/>types, inputs, unions, edges"]
  proto -->|generator| wiring["PetGraphQlWiring<br/>fetchers, resolvers, lookups"]
  app["Your app<br/>root types, batch loaders"] --> engine
  sdl --> engine["graphql-java"]
  wiring --> rt["recordbuf-graphql<br/>shared scalars, edges"] --> engine

  class proto hub
  class sdl,wiring,rt gql
  class app,engine plain
{{ flow_classes }}
```

## Turning it on

The bridge is opt-in, because its generated wiring references graphql-java.

| For | Set |
|---|---|
| every file | the plugin parameter `graphql=on` (`graphql = true` in the Gradle plugin) |
| one file | `option (recordbuf.graphql) = true;` |
| every file but one | the parameter, and `option (recordbuf.graphql) = false;` in that file: the file option wins |

GraphQL needs the Jackson surface: a file with the bridge on and `recordbuf.jackson = false` fails generation, and the error names both options.

## What is written

For each enabled file, `pet.proto` gives two outputs:

| Output | Holds |
|---|---|
| `graphql/<java package path>/pet.graphqls`, under the plugin's output directory | an object type for each message (except one declared as input only), an [input type](#input-types) for each message that an input root reaches, the enums, the unions and the map entry types |
| `PetGraphQlWiring`, next to the records | a `GraphQlFileWiring` with the data fetchers, the union type resolvers and the edge and entity lookups. It never builds or embeds the schema |

You write the `Query`, `Mutation` and `Subscription` roots.

Two enabled files of one request that would write the same outputs (the same file name in the same Java package, such as `a/pet.proto` and `b/pet.proto`) fail generation instead of one silently replacing the other.

## Connecting it to your app

The app depends on `io.github.bijnagte.recordbuf:recordbuf-graphql`, which brings graphql-java. It needs these pieces:

| Piece | Where it comes from |
|---|---|
| The generated `.graphqls` files | The [Gradle](../setup/gradle.md) and [Maven](../setup/maven.md) plugins put them in the generated resources, so they are on the classpath. Other builds copy them into classpath resources |
| The shared scalars and directives | `RecordbufGraphQl.scalarsSchemaUrl()` |
| The scalar implementations and the generated wirings | `RecordbufGraphQl.configure(wiring, ...)`, on a `RuntimeWiring.Builder`. Pass the wirings of every file of the schema to [one call](#interface-type-resolvers) |
| Your root types and [batch loaders](#batch-loaders) | your app |
| Federation, if you have [entities](#entities) | `RecordbufGraphQl.federationSchemaUrl()` and `RecordbufGraphQl.federated` |

- **Load the two shared files by URL.** The runtime keeps them under `recordbuf/graphql/`, outside the `graphql/` directory that Spring for GraphQL scans by default.
- **Do not declare the shared scalars yourself.** If your app has a scalar with one of [their names](#scalars), drop your declaration and use these, or the merged schema rejects the redefinition.

[GraphQL](../features/graphql.md#wiring-it-into-an-app) shows the whole wiring for Spring, and the [pet store samples](../guides/petstore.md) for DGS and Micronaut.

## How a message maps

The schema renders the proto the way the Jackson surface does:

``` proto title="payment.proto"
message Payment {
  oneof method {
    option (recordbuf.json_oneof) = "paidWith";
    Card card = 1;
    string iban = 2;
  }
  map<string, int64> fees = 3;
  int64 amount = 4;
  string day = 5 [(recordbuf.java_type) = "java.time.LocalDate"];
}
```

``` graphql title="payment.graphqls (generated)"
type Payment {
  fees: [PaymentFeesEntry!]!
  amount: Long!
  day: Date
  paidWith: PaymentMethod
}

union PaymentMethod = Card | PaymentMethodIban

type PaymentMethodIban {
  value: String!
}

type PaymentFeesEntry {
  key: String!
  value: Long!
}
```

- **Oneofs** become a union. A scalar or enum case is wrapped in a small object type, because union members must be objects. The field has the name `json_oneof` gives it, the same as the Jackson discriminator property, else the oneof's own name. The oneof's field in an input type takes the same name.
- **Maps** become a list of key and value entry objects.
- **`json_name`** applies to the field's name.
- **Views** make a message flat, and become interfaces: see [Views](#views).
- **`deprecated = true`** on a field or an enum value becomes `@deprecated`, on the field's input too and on an edge
  declared on it. GraphQL has no place for it on a type, on a member of a union or on a required input field, so
  there it is left out. Deprecating a flattened view does not deprecate its fields: mark those.

### Nullability

An output field is non-null when the record always has a value for it:

| Field | Output type |
|---|---|
| plain scalar or enum | `T!` |
| with `(recordbuf.constraints) = {not_null: true}`, or a proto2 or editions `required` field | `T!` |
| other message, well-known type, format field, `optional` or wrapper | `T` |
| `repeated`, `map` | `[T!]!` |
| oneof, to-one edge | `T` |
| to-many edge | `[T]!`, because a loader may not find an id |
| any of these through a [nullable view](options.md#flattening-a-field) | nullable |

Adding `not_null` to a field therefore makes its type stricter, and removing it is a breaking change for clients.
[Input types](#input-types) have their own rules.

### Scalars

| Proto or Java type | GraphQL type | Written as | Accepted as input | Parsed to |
|---|---|---|---|---|
| 64-bit integers | `Long` | a JSON number | an integer, or an integral string | `Long` |
| `Timestamp`, `Instant`, `OffsetDateTime` | `DateTime` | an ISO-8601 string | an RFC 3339 string with an offset or `Z` | `OffsetDateTime`, keeping the offset sent |
| `Duration`, protobuf's and Java's | `Duration` | an ISO-8601 string | an ISO-8601 duration string | `Duration` |
| `LocalDate` | `Date` | an ISO-8601 string | an ISO-8601 string | `LocalDate` |
| `LocalTime`, `LocalDateTime` | `LocalTime`, `LocalDateTime` | an ISO-8601 string | an ISO-8601 string (`10:15` is accepted for `LocalTime`) | the same Java type |
| `BigDecimal`, `BigInteger` | `DecimalString`, `IntegerString` | a string | a string, or a number | `BigDecimal`, `BigInteger` |
| `bytes` | `Bytes` | a base64 string | a standard base64 string | `Bytes` |
| `Struct`, `Value`, `ListValue`, `Any`, `Empty` | `JSON` | any JSON | any JSON value or GraphQL literal | maps, lists and primitives |
| `FieldMask` | `[String!]` | a list of paths | | |
| Every other [format type](options.md#format-fields), such as `UUID` or `ZoneId` | `String` | the string its format renders | | |

- **Java types** in the first column are [format fields](options.md#format-fields): a `string` with that `java_type`.
- **Wrappers** such as `Int64Value` are the nullable scalar they wrap.
- **As your own arguments.** The shared scalars parse variables and literals, so an app can use them as argument and input-field types. Text scalars parse through the same strict formats as the rest of recordbuf, so malformed input is a GraphQL error, never a default value.
- **Next to extended-scalars.** `Date`, `DateTime` and `LocalTime` follow the same formats as graphql-java extended-scalars and carry `@specifiedBy` links. The two string scalars are named apart on purpose: extended-scalars' `BigDecimal` and `BigInteger` serialize as JSON numbers, while these keep scale and size in a string.

### Opting out of a scalar

To keep a format field of some types as `String`, list the types in the `graphql_plain_types` plugin parameter, joined with `+` (a comma separates plugin parameters):

```
--recordbuf_out=graphql=on,graphql_plain_types=java.time.LocalDate+java.math.BigDecimal:src/main/java
```

Only the types that have a scalar can be named: `java.time.LocalDate`, `LocalTime`, `LocalDateTime`, `Instant`, `OffsetDateTime`, `Duration`, `java.math.BigDecimal` and `BigInteger`. Any other name fails generation, so a typo is not silently ignored. The wiring is unchanged, because the value was already the string its format renders.

### Names that clash

Generation fails, and asks you to rename the message or enum, when a type:

- is named `Int`, `Float`, `String`, `Boolean`, `ID`, `Long`, `DateTime`, `Duration`, `Bytes`, `JSON`, `Query`, `Mutation` or `Subscription`, or starts with `_`: these are built-in or shared GraphQL names;
- has the name of a generated type, such as a message `PetInput` next to a `Pet` with an [input type](#input-types).

## Relationships

`(recordbuf.ref)` on an id field adds an edge to another message, next to the raw id:

``` proto title="order.proto"
message Pet {
  option (recordbuf.entity) = {key: "id"};
  string id = 1 [
    (recordbuf.java_type) = "java.util.UUID",
    (recordbuf.constraints) = {not_null: true}
  ];
  string name = 2;
  string sku = 3;
}

message Order {
  repeated string pet_ids = 1 [
    (recordbuf.java_type) = "java.util.UUID",
    (recordbuf.ref) = {type: "Pet", edge: "pets"}
  ];
  string sku = 2 [(recordbuf.ref) = {type: "Pet", edge: "petBySku", key: "sku"}];
}
```

``` graphql title="order.graphqls (generated)"
type Pet @key(fields: "id") {
  id: String!
  name: String!
  sku: String!
}

type Order {
  petIds: [String!]!
  pets: [Pet]!
  sku: String!
  petBySku: Pet
}
```

| Member | Meaning |
|---|---|
| `type` | The target message |
| `edge` | The name of the new field |
| `key` (optional) | The target's key field. Defaults to the target's `(recordbuf.entity)` key, or to `id`. It may not be a oneof member |

- **To-one and to-many.** A singular id gives one target, a repeated id a list.
- **Types match.** The id and the key must have the same Java type, so `Pet.id` carries the same `java_type` as `pet_ids`.
- **Id views.** The id field can also be a view, typed as the view the target's key flattens: see [Id views](#id-views).
- **An unset id** has no edge. The table shows when a singular id counts as unset; repeated ids are looked up as they are.

| Singular id | Unset when |
|---|---|
| plain `string`, integer or `bool` | it is the proto default (`""`, `0`, `false`), which cannot be told from unset. The edge is `null`, with no loader call and no error |
| `optional`, or with a `java_type` | it is `null`. An `optional` `""` is a real id |

### Batch loaders

Edges and entity lookups read records through DataLoaders that your app registers. All the edges of one request to one target batch into a single call:

```mermaid
sequenceDiagram
  participant E as graphql-java
  participant W as Generated wiring
  participant D as DataLoader for Pet
  participant A as Your batch loader
  E->>W: Order 1: pets
  W->>D: ids 1, 2
  E->>W: Order 2: pets
  W->>D: ids 2, 3
  D->>A: load(1, 2, 3)
  A-->>D: Pet 1, Pet 2
  D-->>E: Order 1: Pet 1, Pet 2
  D-->>E: Order 2: Pet 2, null + error for id 3
```

An id the loader does not return resolves to `null`, with a GraphQL error that names the record type and the id. Register one loader per referenced type and key:

| Edge | Loader name | Spring for GraphQL (`BatchLoaderRegistry`) | Plain graphql-java |
|---|---|---|---|
| by the default key | the record's class name, `DataLoaders.name(Pet.class)` | `forTypePair(UUID.class, Pet.class)`, which uses that name by default | `DataLoaders.register(registry, Pet.class, loader)` |
| by an [id view](#id-views) | the same | `forTypePair(PetId.class, Pet.class)` | the same |
| by another key (`key: "sku"`) | `<class name>#<key field>`, `DataLoaders.name(Pet.class, "sku")` | `forName(DataLoaders.name(Pet.class, "sku"))` | `DataLoaders.register(registry, Pet.class, "sku", loader)` |

A missing loader fails with a message that names the exact loader name it expected.

## Entities

`(recordbuf.entity)` makes a message a Federation v2 entity. `_entities` lookups read through the same DataLoader as edges.

=== "An entity this service owns"

    ```proto
    message Pet {
      option (recordbuf.entity) = {key: "id"};
      string id = 1 [(recordbuf.java_type) = "java.util.UUID", (recordbuf.constraints) = {not_null: true}];
      string name = 2;
    }
    ```

    ```graphql
    type Pet @key(fields: "id") {
      id: String!
      name: String!
    }
    ```

=== "A stub for another subgraph's entity"

    ```proto
    message Owner {
      option (recordbuf.entity) = {key: "id", resolvable: false};
      string id = 1;
    }
    ```

    ```graphql
    type Owner @key(fields: "id", resolvable: false) {
      id: String!
    }
    ```

- **The key** is a singular string, integer or bool field that is always present. A oneof member, or a `bytes`, `float` or `double` field, fails generation. It can also be a flattened [id view](#id-views), whose fields are then the key.
- **A stub** is a proto message with the same name as the entity, in this service's own proto package, that holds only its key field. The generator never makes one for you. No loader is asked for it: an edge to it resolves to a key-only record built from the id.
- **Independent of relationships.** Relationships work without an entity key, and an entity key does not need a relationship.

### Building the federated schema

| Your framework | Use |
|---|---|
| lets you build the schema (Spring for GraphQL, Micronaut, plain graphql-java) | `RecordbufGraphQl.federated(registry, wiring, fileWirings...)` |
| runs the federation transform itself (Netflix DGS) | the two pieces `federated` installs: `RecordbufGraphQl.entitiesFetcher(fileWirings...)` for `_entities` and `RecordbufGraphQl.entityTypeResolver(fileWirings...)` for `_Entity`. In DGS they are the two overrides of a `DgsFederationResolver` |
| has no entities | neither, and skip `federationSchemaUrl()` |

`federated` needs `com.apollographql.federation:federation-graphql-java-support` on the app's classpath; recordbuf-graphql only compiles against it. `entitiesFetcher` and `entityTypeResolver` do not touch the federation library, which the framework brings. They merge the wirings with the same rules: a type wired twice throws `IllegalArgumentException`.

## Input types

A message gets an input type when an input root reaches it. An input type is named `<Name>Input`: the input of `Pet` is `PetInput`. A mutation takes it as an argument, and the app reads the argument into the same `Pet` record, so there are no separate input classes.

An input root is a message declared as one, or the request type of an rpc in a `service` of a generated file. Declare the message's use with `(recordbuf.usage)`, which also decides its [JSON Schema definitions](json-schema.md#output-and-input):

| Declaration | Object type | Input type |
|---|---|---|
| none, or `RECORDBUF_USAGE_DEFAULT` | yes | only when an input root reaches it |
| `RECORDBUF_USAGE_OUTPUT` | yes | no; an input root that reaches it fails generation |
| `RECORDBUF_USAGE_INPUT` | no | yes |
| `RECORDBUF_USAGE_BOTH` | yes | yes |

```proto
--8<-- "snippets/reference-graphql/petstore.proto:placeorder"
```

**Request types.** Every request type of an rpc is an input root without any declaration:

- `CreatePet(PetData)` makes `PetData` an input root, and `PetDataInput` is generated next to `PetData`.
- A well-known request type such as `google.protobuf.Empty` is skipped, since it maps to a scalar.
- A request type declared `RECORDBUF_USAGE_OUTPUT` fails generation.
- The bridge reads the `service` for its request types only and writes no GraphQL resolvers for it. The [gRPC stubs](grpc.md), on by default, are generated from the same declaration.

**Rules:**

- **Reach.** An input root gives an input type to every message it reaches through message fields, map values and oneof members. A reached message keeps its object type unless it is declared `RECORDBUF_USAGE_INPUT`. The walk does not follow well-known types.
- **Breaking.** Declaring a message `RECORDBUF_USAGE_INPUT` removes its object type. A regular type that names it then fails generation, so an existing schema changes wherever such a declaration applies.
- **Same run.** Everything an input root reaches must be generated in the same protoc run, with the GraphQL bridge on. Otherwise generation fails, naming the message and its file, so a schema never refers to an input type it does not define. Every such conflict is reported in one error.
- **Names.** A nested message joins its outer names, as on the object type (`Order.Line` is `OrderLineInput`). A oneof's input is `<Owner><Oneof>Input` and a map's entry input is `<Owner><Field>EntryInput`. Object and input types share one name space.
- **Oneofs.** A oneof is one field of type `<Owner><Oneof>Input`, an input object marked `@oneOf` with one nullable field per member. The client sets exactly one member. The JSON style of the oneof makes no difference.
- **Omitted.** An input has no `ref` edge fields (the raw ids stay) and no federation `@key`. A message with no input fields gets a `_: Boolean` placeholder, which the argument reader drops.

**Nullability.** A client can omit any field that is not required:

| Field | Input type |
|---|---|
| any field | `T`, nullable |
| with `(recordbuf.constraints) = {not_null: true}` | `T!` |
| `repeated` | `[T!]` |
| `map` | a list of entry inputs, each with a non-null `key`. The `value` is non-null for a scalar or enum and nullable for a message |

A map field's entry input, from the pet store's `PlaceOrderRequest` above (its other inputs are on
the [GraphQL](../features/graphql.md) page):

```graphql
--8<-- "snippets/reference-graphql/petstore.graphqls:placeorderinput"

--8<-- "snippets/reference-graphql/petstore.graphqls:entryinput"
```

The `@recordbufMapEntry` directive comes from the shared runtime schema, so load it with the scalars.

### Reading an argument

The app writes the `Mutation` root and reads each argument into a record with `Inputs.argument`;
[GraphQL](../features/graphql.md#wiring-it-into-an-app) shows the pet store's root schema and
controller.

`Inputs.argument` reads the argument into the record that the input type was generated from. It returns `null` only when a nullable argument is omitted or `null`. It walks the value along its GraphQL type and rewrites the places where the GraphQL shape differs from the Jackson shape, then reads the record through its own Jackson surface:

- a `@oneOf` input becomes its one set member, placed beside the other fields;
- a list of `@recordbufMapEntry` inputs becomes a map keyed by `key`;
- a scalar is rendered as the text its format reads, so a `Date` becomes `2020-02-29`, and an enum goes by name.

A `DateTime` read into an `Instant` keeps the instant, and the offset it was sent with is dropped.

#### When the input is not valid

| Problem | Who finds it | Result |
|---|---|---|
| A value the record cannot hold: a missing `not_null` field, a `java_type` UUID that does not parse | `Inputs.argument` | a `GraphqlErrorException`. The value is never defaulted |
| A broken constraint such as `not_empty` or `not_blank` | your `Validator`, which you run on the record as the REST and gRPC services do | what you throw. The pet store's `GraphQlValidation.validated` throws a `ConstraintViolationException` |

The message of a `GraphqlErrorException` names the input path, and its `inputPaths` extension lists the paths. A path follows the record's JSON shape:

| Input | Path |
|---|---|
| a field | `input.id` |
| a oneof member: directly under its parent, without the oneof field's own segment | `input.phone.number`, not `input.contact.phone.number` |
| a map value: by key, not by entry index | `input.labels[k].street` |

With Spring for GraphQL, an exception that no handler maps becomes an internal error. Map `GraphqlErrorException` in a `@GraphQlExceptionHandler`, as the pet store's `GraphQlErrorAdvice` does:

```java
--8<-- "snippets/reference-graphql/GraphQlErrorAdvice.java:unreadable"
```

Match the outer exception, not its cause. The cause is the underlying violation, and a handler for it answers without the input path. Plain graphql-java reports the exception as a field error with the field's path, so it needs no mapping.

## Views

A composite, a message that flattens [views](options.md#views), is flat in GraphQL as it is in Jackson JSON, and each view becomes an interface:

- **Interfaces.** A view that has an object type and at least one field gets an SDL `interface`, named like its Java view interface (`PetIdView`), in its own file's schema only. Its fields are the view's fields and oneof unions, without edges. A view declared `RECORDBUF_USAGE_INPUT` has no object type and gets no interface.
- **Views without a schema.** When a view's file has the GraphQL bridge off (in this run, or `option (recordbuf.graphql) = false` on an imported file), no schema declares its interface. A composite in another file then implements no interface for it and declares the view's union and map entry types itself, named after the composite, as for an input-only view. A view of an imported file without that option keeps its interface, so the view's module must generate its GraphQL schema.
- **Flat object types.** A composite's object type has every field of its view tree as its own field, and the views' edges too. A field reached through a nullable view is nullable, though an unset enum of a present view still resolves to its zero value, as on the view's own type. The type implements the interface of each view it requires through required flattened fields (no `nullable`), and the interfaces those views require in turn, as GraphQL wants them all listed. A view's own object type implements its interface.
- **Flat input types.** A composite's input type is flat as well (`UpdatePetRequestInput` has `id`, `name`, `kind` and the rest), with no interfaces, since GraphQL input types have none. `Inputs.argument` reads it into the composite record through its flat JSON.
- **Breaking.** Flattening an existing field changes its GraphQL type to the flat shape; see
  [Flattening a field](options.md#flattening-a-field).

[GraphQL](../features/graphql.md) and [Views and composition](../features/views.md) show the pet
store's view interfaces and flat types.

### Interface type resolvers

An interface is open: the types that implement it can be declared in other files, which no single file's wiring can see. Each generated wiring lists the interfaces it declares and the record class of each of its object types that implements one. `RecordbufGraphQl.configure(wiring, fileWirings...)` merges them and gives each interface one type resolver, which maps a record to its object type by class. Pass the wirings of every file of the schema to one `configure` call: a record whose file wiring was not passed fails to resolve, with an error that names the interface and the class.

### Id views

An *id view* is a view that identifies an entity. It may have more than one field, which makes a composite key. Every view record has a `toKey()` (see [Generated output](generated-output.md#views)), so any view can be one.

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

- **Entity key.** `(recordbuf.entity) = {key: "pet_id"}` can name a flattened view field, which must be required (not `nullable`): an entity always has its key. The key is then every field of the view, transitively, and `@key(fields:)` lists them flat: `@key(fields: "id")` for `PetId`, `@key(fields: "tenantId id")` for a two-field view. Each of those fields must be a singular string, integer or bool field, and not a oneof member.
- **Refs.** `(recordbuf.ref)` can sit on a field typed as the id view, singular or repeated. The ref field itself is not flattened. It matches a target whose entity key is a flattened field of the same view, and a ref and a key that hold different views, or a view and a scalar, fail generation. A singular id view that is null has no edge.
- **Stubs.** An entity declared `resolvable: false` can be keyed by an id view too. Its stub record is built from the view, without a loader.
- **Loaders.** Edges and `_entities` lookups read the target's loader under its default name, `DataLoaders.name(Pet.class)`, and the loader is keyed by the id view record. The generated wiring passes every id through `toKey()` first. `_entities` converts the representation's key fields into the view record with Jackson, then calls `toKey()`. So a loader's map keys are view records without unknown fields or JSON extras: the ones `toKey()` returns, or records built with the builder. With Spring for GraphQL, register `BatchLoaderRegistry.forTypePair(PetId.class, Pet.class)`.
- **The id field nests.** A ref field is a view field that is not flattened, so a repeated id view is a list of objects: `petIds: [PetId!]!` on the object type, `[PetIdInput!]` on input types, and `"petIds": [{"id": "..."}]` in JSON.

All the edges of a request still batch into one loader call per target type.
