# Pet store sample: Netflix DGS

The pet store served over GraphQL only, by [Netflix DGS](https://netflix.github.io/dgs/) on Spring
Boot. It uses the same `.proto` as the [Spring sample](../petstore/README.md), and the records that
recordbuf generates from it are the domain model, with no DTOs. This sample shows how DGS's own
annotations and schema loading take the schema and the wiring recordbuf generates.

```mermaid
flowchart TB
  proto["petstore.proto (shared)"] -->|"protoc + recordbuf<br/>graphql=on, grpc=off, avro=off"| rec["Records, codecs, JSON support"]
  proto --> sdl["petstore.graphqls + PetstoreGraphQlWiring"]
  root["schema/schema.graphqls<br/>(Query, Mutation, Subscription)"] --> dgs["DGS schema provider"]
  sdl --> dgs
  shared["runtime's scalars + federation files"] --> dgs
  rec --> svc["PetService / OrderService"]
  svc --> fetchers["@DgsQuery / @DgsMutation / @DgsSubscription"]
  fetchers --> dgs
  dgs --> http["POST /graphql (queries, mutations,<br/>subscriptions over SSE)"]
```

REST, gRPC and the Avro event log are not here: the [Spring sample](../petstore/README.md) serves
all of them from the same proto. This build asks the generator for GraphQL only, so no Avro twins
and no gRPC stubs are generated, and `recordbuf-avro` and `recordbuf-grpc` are not dependencies.

## What it demonstrates

| Feature | Where to look |
|---|---|
| Records, codecs and the GraphQL surface generated from one schema, with the other surfaces off | `option 'graphql=on'`, `'grpc=off'` and `'avro=off'` on the recordbuf plugin in `build.gradle` |
| Your own interface on a record (`java_interface`) | `Pet` implements `domain/Priced` |
| DGS data fetchers returning the records | `graphql/PetDataFetchers`, `graphql/OrderDataFetchers` |
| Mutations with generated input types (`PetDataInput`, `UpdatePetRequestInput`, a `@oneOf` `kind`) read straight into the records | `Inputs.argument` in the data fetchers, `schema/schema.graphqls` |
| The `Order.pets` edge, batched through DataLoaders | `graphql/PetLoader`, `graphql/OrderLoader`, `DgsWiringTest` |
| Apollo Federation (`_entities`, `_service`, `@key` on Pet and Order) | `graphql/RecordbufDgsWiring`, `DgsWiringTest` |
| Subscriptions (`watchOrder`) over server-sent events | `OrderDataFetchers.watchOrder`, `GraphQlSubscriptionScenarios` |
| Validation and error classification (`BAD_REQUEST`, `NOT_FOUND`) | `graphql/GraphQlErrors`, `graphql/GraphQlValidation` |
| The shared black-box scenario suite, GraphQL half only | `../scenarios`, bound by `scenarios/DgsGraphQl*ScenariosTest` |

## Run it

The sample is a standalone Gradle build that includes the recordbuf repository two directories up,
so it always builds against the current generator and runtime. Run it from this directory (JDK 25):

```bash
./gradlew bootRun
```

GraphQL is on `POST localhost:8080/graphql`, and the app starts with three pets. The queries and
mutations are the ones in the [Spring sample's README](../petstore/README.md#run-it):

```bash
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ pets { name priceCents kind { __typename ... on Dog { breed } } } }"}'
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"mutation { createPet(input: {name: \"Polly\", kind: {bird: {species: \"Parrot\", canTalk: true}}, priceCents: 4000}) { id name } }"}'
curl localhost:8080/graphql -H 'content-type: application/json' -H 'accept: text/event-stream' -N \
  -d '{"query":"subscription { watchOrder(orderId: \"<an order id>\") { status at } }"}'
```

Tests: `./gradlew build` (this also runs Spotless; `./gradlew spotlessApply` fixes formatting). The
build compiles only the `common` and `graphql` directories of [`../scenarios`](../scenarios/README.md),
so no REST or gRPC scenario exists in this build: they are not applicable here, rather than
skipped. `DgsWiringTest` covers what needs the app's internals: the federation SDL, and the batch
loader count.

## How DGS wires recordbuf

DGS builds the schema itself, from its own annotations and its own schema locations, so the pieces
that a Spring for GraphQL app hands to `GraphQlSourceBuilderCustomizer` go through DGS's hooks
instead. All of it is `graphql/RecordbufDgsWiring`, plus `application.properties`.

**Loading the schema.** `dgs.graphql.schema-locations` lists the hand-written root file
(`classpath*:schema/**/*.graphqls`, which is DGS's default) and the generated file
(`classpath*:graphql/**/*.graphqls`; `build.gradle` copies it into the jar's resources, as in the
Spring sample). The runtime's two shared files, the scalar declarations and the federation `@link`,
live under `recordbuf/graphql/`, outside both locations, so they are added by URL from a
`@DgsTypeDefinitionRegistry` method: `RecordbufGraphQl.scalarsSchemaStream()` and
`federationSchemaStream()`.

**The runtime wiring hook.** A `@DgsRuntimeWiring` method calls
`RecordbufGraphQl.configure(wiring, new PetstoreGraphQlWiring())`, which adds the shared scalars,
the generated data fetchers, union resolvers and enum values, and a type resolver for each view
interface (`PetIdView`, `PetDataView`, ...) the records implement. The DGS data fetchers
(`@DgsQuery`, `@DgsMutation`, `@DgsSubscription`) sit next to them; the generated types
(`Pet`, `Order`, ...) need none of their own.

**Federation glue.** DGS runs Apollo's `Federation.transform` inside its own schema build, so
`RecordbufGraphQl.federated`, the schema factory the Spring sample passes to Spring's builder, has
no place to go: `DgsGraphQLSourceBuilder` ignores `schemaResources` and rejects `schemaFactory`.
The seam DGS does offer is a `DgsFederationResolver` bean, the `_entities` fetcher and `_Entity`
type resolver it plugs into that transform. recordbuf-graphql exposes exactly those two pieces for
a framework that owns the transform, so `RecordbufDgsWiring` implements the resolver with two
one-line overrides: `entitiesFetcher()` returns `RecordbufGraphQl.entitiesFetcher(wiring)` and
`typeResolver()` returns `RecordbufGraphQl.entityTypeResolver(wiring)`. DGS then serves recordbuf's
`_entities` handling (`EntityHandler.loaded`, through the DataLoaders below) instead of its own
`@DgsEntityFetcher` lookups. DGS's federation stays enabled; nothing is switched off.

**DataLoader names.** The generated edge and entity helpers look a DataLoader up under the record
class's `Class#getName()`. `PetLoader` and `OrderLoader` are `@DgsDataLoader` classes named
`io.github.bijnagte.petstore.model.Pet` and `...Order`, a `MappedBatchLoader<PetId, Pet>` and a
`MappedBatchLoader<OrderId, Order>`, keyed by the entity's id view (the generated wiring passes each
id through `toKey()` first). They read the repositories and leave an unknown id out (it becomes
`null` plus one error naming the id).
The name in the annotation must be that literal string, because an annotation value cannot call
`Class#getName()`. `{ _entities(...) { ... on Order { pets { name } } } }` for two orders runs the
`Pet` loader once; `DgsWiringTest` counts it.

**Errors.** `GraphQlErrors` is a Spring `DataFetcherExceptionResolverAdapter` bean, which DGS runs
ahead of its own default handler: `NotFoundException` is `NOT_FOUND`, a Jakarta
`ConstraintViolationException` is `BAD_REQUEST`, and the `GraphqlErrorException` that
`Inputs.argument` throws for an unreadable value is `BAD_REQUEST` with its `inputPaths` extension
kept. `Inputs.argument` enforces only `not_null`, so the mutations run the app's `Validator` on the
record (`GraphQlValidation`), as the Spring sample does.

**Subscriptions use server-sent events.** DGS here is its Spring for GraphQL integration, so a
subscription is served by Spring's web endpoint: `POST /graphql` with `Accept: text/event-stream`.
The scenario binding uses the suite's `SseSubscriptions`, and no WebSocket is configured. The
`@DgsSubscription` method returns a Reactor `Flux` that completes on `ORDER_STATUS_DELIVERED` and
unregisters the watcher on cancel.

## Things to know

- DGS invokes `@DgsTypeDefinitionRegistry` and `@DgsRuntimeWiring` methods reflectively without
  making them accessible, so `RecordbufDgsWiring` and those two methods are `public`. The data
  fetchers and loaders can stay package-private.
- Two sibling root fields do not share a DataLoader batch under DGS (`{ a: order(...) { pets {...} }
  b: order(...) { pets {...} } }` calls the `Pet` loader once per field). Edges under a list, such as
  the `_entities` lookup above, do.
- The test-only `@MockitoSpyBean` on `PetLoader` makes Mockito attach its agent at runtime, which
  JDK 25 warns about on stderr.

## Using recordbuf with DGS in your own project

This build is the template; see the [Spring sample](../petstore/README.md#using-recordbuf-in-your-own-project)
for the two differences (depend on the released `io.github.bijnagte.recordbuf` artifacts instead of
including this repository, and point the protobuf Gradle plugin at the released
`protoc-gen-recordbuf` launcher). Versions: Netflix DGS 12.2, on Spring Boot 4.2, managed by the DGS
platform BOM (`libs.dgs.platform.dependencies` in `build.gradle`).
