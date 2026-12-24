---
icon: simple/graphql
---
#:simple-graphql: GraphQL

Serve a GraphQL endpoint over the same records you use for protobuf and JSON. recordbuf generates
the schema's types and inputs from the `.proto`, and the wiring that reads them from your records,
so the only schema you write is the `Query`, `Mutation` and `Subscription` roots.

## How it works

- **One `.graphqls` per `.proto`.** Each message becomes an object type, a oneof a union, an enum an
  enum, and each view an interface. A message a client sends gets an **input type** too.
- **One wiring class per `.proto`.** `<FileStem>GraphQlWiring` registers a data fetcher per field
  (reading the record's accessor), a type resolver per union, and the federation entities. You add it
  to graphql-java's `RuntimeWiring` with one call.
- **You write the roots and the resolvers.** Your controllers take and return the generated records:
  an input argument is read straight into a record, and a returned record is rendered through the
  generated fetchers. There are no DTOs in between.

GraphQL is opt-in. Turn it on for every file with the plugin parameter `graphql=on` (`graphql = true`
in the Gradle plugin's `recordbuf` block), or for one file with `option (recordbuf.graphql) = true;`.

## The `.proto`

The worked example is the [pet store]({{ repo_url }}/tree/main/samples/petstore) schema.

``` proto title="petstore.proto"
--8<-- "snippets/graphql/petstore.proto:petdata"
```
{ .annotate }

1. A oneof becomes a GraphQL union (`PetDataKind = Dog | Cat | Bird`) on output, and a `@oneOf` input
   on input.

``` proto title="petstore.proto"
--8<-- "snippets/graphql/petstore.proto:pet"
```
{ .annotate }

1. `Pet` is a Federation v2 entity keyed by its id view (`entity = {key: "pet_id"}` on the message).
   Flattening the views makes their fields the pet's own: `id`, `name`, `addedAt`, …

``` proto title="petstore.proto"
--8<-- "snippets/graphql/petstore.proto:orderdata"
```
{ .annotate }

1. `ref` adds the edge `Order.pets` next to `petIds`, resolved through your app's `Pet` batch loader.

``` proto title="petstore.proto"
--8<-- "snippets/graphql/petstore.proto:update"
```
{ .annotate }

1. Only ever sent in: an input type and no output type. Every rpc request type is an input root
   anyway; the option makes it explicit and drops the unused output type.

## The generated schema

``` graphql title="petstore.graphqls"
--8<-- "snippets/graphql/petstore.graphqls:pet"

--8<-- "snippets/graphql/petstore.graphqls:union"
```
{ .annotate }

1. The type implements the interfaces of the views it flattens, and `@key` makes it a federation
   entity.
2. A `UUID` (a [format field](../reference/options.md#format-fields)) stays a `String` in GraphQL.
3. The oneof is a union field. Proto comments become GraphQL descriptions, like `addedAt`'s.

``` graphql title="petstore.graphqls"
--8<-- "snippets/graphql/petstore.graphqls:order"
```
{ .annotate }

1. The edge from `ref`: a list of pets, loaded in one batch per request.

The input type for a mutation is flat, like the record: the id view's `id` sits next to the data.

``` graphql title="petstore.graphqls"
--8<-- "snippets/graphql/petstore.graphqls:update"

--8<-- "snippets/graphql/petstore.graphqls:kindinput"
```
{ .annotate }

1. `not_null` makes an input field non-null. Every other input field is nullable, so a client can
   omit it.
2. The oneof as a `@oneOf` input: the client sets exactly one member.

## The generated wiring

Each type gets one data fetcher per field, reading the record's accessor:

``` java title="PetstoreGraphQlWiring.java"
--8<-- "snippets/graphql/PetstoreGraphQlWiring.java:pet"
```
{ .annotate }

1. A format field is rendered as the string its format produces.
2. The flat accessor of a flattened view: `Pet.name()` reads `pet.data().name()`.

A union gets a type resolver that matches the sealed interface's record cases:

``` java title="PetstoreGraphQlWiring.java"
--8<-- "snippets/graphql/PetstoreGraphQlWiring.java:union"
```

An edge loads its targets through a DataLoader, keyed by the id view, and the entities are listed
for federation's `_entities` query:

``` java title="PetstoreGraphQlWiring.java"
--8<-- "snippets/graphql/PetstoreGraphQlWiring.java:edge"
```
{ .annotate }

1. One DataLoader call per edge, so a list of orders loads its pets in one batch.

``` java title="PetstoreGraphQlWiring.java"
--8<-- "snippets/graphql/PetstoreGraphQlWiring.java:entities"
```
{ .annotate }

1. An `_entities` lookup of `Pet` goes through the same `PetId` loader as the edge.

## Wiring it into an app

This is everything the Spring sample adds. It writes the roots:

``` graphql title="schema.graphqls (written by the app)"
--8<-- "snippets/graphql/schema.graphqls:mutation"
```
{ .annotate }

1. The argument types are the generated inputs.

registers the wiring, the shared runtime schemas and the federation transform:

``` java title="GraphQlConfig.java (written by the app)"
--8<-- "snippets/graphql/GraphQlConfig.java:config"
```
{ .annotate }

1. Registers the shared scalars (`Long`, `DateTime`, …) and the generated fetchers and resolvers.
2. The scalar declarations and the federation `@link`, shipped in `recordbuf-graphql`.
3. Builds the schema through the federation transform, so it answers `_entities` and `_service`.

provides a batch loader per entity:

``` java title="GraphQlConfig.java (written by the app)"
--8<-- "snippets/graphql/GraphQlConfig.java:loader"
```
{ .annotate }

1. Keyed by the id view record, which is what the generated edges and entity handlers ask for.

and reads each mutation's input into a record:

``` java title="PetGraphQlController.java (written by the app)"
--8<-- "snippets/graphql/PetGraphQlController.java:create"
```
{ .annotate }

1. `Inputs.argument` reads the `PetDataInput` argument into a `PetData` record, through the record's
   own Jackson surface.
2. Reading enforces only `not_null`; the app runs its `Validator` for the other constraints.

The app depends on `recordbuf-graphql` (which brings graphql-java) and `recordbuf-json`. The
[Netflix DGS, Micronaut and Quarkus samples](../guides/petstore.md) show the same wiring in those
frameworks.

## The failure shape

- **An input that cannot be read** (a malformed UUID in `input.id`) is a `GraphqlErrorException`
  naming the input path, with an `inputPaths` extension. The sample answers it as `BAD_REQUEST`.
- **A missing `not_null` input field** is non-null (`!`) in the input type, so graphql-java rejects
  the request before your code runs.
- **A broken constraint** (`not_blank`, `not_empty`, …) is caught by the app's `Validator`. The sample
  maps every `ConstraintViolationException` to a `BAD_REQUEST` error whose message lists each
  `path: message`, such as `Invalid input: petIds: must not be empty`.
- **Two members of a `@oneOf` input** are rejected by graphql-java itself, as a `ValidationError`,
  before any of your code runs.

## See it for yourself

Run the Spring sample (`./gradlew bootRun` in `samples/petstore`, JDK 25), then:

```bash
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"mutation { createPet(input: {name: \"Polly\", kind: {bird: {species: \"Parrot\", canTalk: true}}, priceCents: 4000}) { id name kind { __typename } } }"}'

curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ pets { name priceCents kind { __typename ... on Dog { breed } } } }"}'
```

Send `name: \"\"` in the mutation to see the `BAD_REQUEST` from the `not_blank` constraint.

## What it does not do

- **No resolvers for your roots.** recordbuf writes the fetchers of its own types; your `Query`,
  `Mutation` and `Subscription` fields are yours to resolve.
- **No constraint checks beyond `not_null` when reading input.** Run your `Validator` on the record.
- **No server.** The wiring is plain graphql-java, so it runs in any framework that lets you
  configure a `RuntimeWiring`; the HTTP transport is your framework's.
- **Not every output field is non-null.** A field is, when the record always has a value for it: plain
  scalars, enums, lists, and `not_null` fields such as `id` and `addedAt`. Other message, well-known-type
  and format fields, such as `updatedAt`, are nullable.

## Next steps

- The [GraphQL bridge reference](../reference/graphql.md) for every mapping rule, input types and id
  views.
- [TypeScript types](../reference/json-schema.md#typescript-types) for a front end.
- [Views and composition](views.md), which shape the flat types and interfaces.
- The [pet store samples](../guides/petstore.md) for subscriptions, DGS, Micronaut and Quarkus.
