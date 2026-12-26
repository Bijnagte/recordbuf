# Pet store sample

A Spring Boot pet store that shows the recordbuf pitch end to end: one `.proto` generates Java
records, and those records are the domain model for REST, gRPC, GraphQL and Avro. There are no DTOs
and no mappers between the transports.

```mermaid
flowchart TB
  proto["petstore.proto"] -->|"recordbuf Gradle plugin"| rec["Records, Avro wrappers"]
  rec --> svc["PetService / OrderService"]
  svc --> rest["REST controllers (Jackson JSON)"]
  svc --> grpc["gRPC services (protobuf wire)"]
  svc --> gql["GraphQL controllers (/graphql)"]
  proto -->|"graphql = true"| sdl["petstore.graphqls + PetstoreGraphQlWiring"]
  sdl --> gql
  proto -->|"jsonSchema = true"| schema["petstore.schema.json"]
  schema --> openapi["OpenAPI document (/v3/api-docs, Swagger UI)"]
  rest --> openapi
  svc -->|"order placed"| log["Avro event log"]
  log --> events["GET /events"]
  grpc --> watch["WatchOrder (server streaming)"]
  gql --> sub["watchOrder (subscription over SSE)"]
```

## What it demonstrates

| Feature | Where to look |
|---|---|
| Records generated from one schema | `samples/proto/petstore/v1/petstore.proto` (shared by every pet store sample; this build adds `../proto` as a proto source directory) |
| Views: `Pet` composed of `PetId`, `PetData` and `PetMetadata` (and `Order` of `OrderId`, `OrderData` and `OrderMetadata`), with flat accessors, view interfaces and no nullable id or timestamp | the `Views` part of the proto, [The shape](#the-shape-views), `domain/PetService`, `SchemaShapeTest` |
| Sealed oneof (`PetData.Kind`: dog, cat or bird), flat on `Pet` | `PetData` in the proto, `SeedData` and `SchemaShapeTest` |
| `Timestamp` as `java.time.Instant`, repeated and map fields | `PetMetadata.added_at`, `PetData.tags`, `OrderData.attributes` |
| Your own interface on a record (`java_interface`) | `Pet` implements `domain/Priced` |
| Builders instead of constructors | every `*.builder()` and `toBuilder()` call in `domain/` |
| REST with the records as bodies, via Jackson | `rest/` |
| An OpenAPI document whose schemas are the generated JSON Schema, served by springdoc | `jsonSchema = true` in the `recordbuf` block of `build.gradle.kts`, `openapi/OpenApiConfig`, `OpenApiScenarios` |
| gRPC stubs generated from the proto's `service`s, with the records as the messages | `PetServiceGrpc` and `OrderServiceGrpc` (generated), extended in `grpc/` |
| gRPC server reflection, so grpcurl works | `io.grpc:grpc-services` in `build.gradle.kts`, `grpc/GrpcReflectionTest` (the other gRPC scenarios are `GrpcScenarios`) |
| Server streaming | `WatchOrder` in `grpc/OrderGrpcService` |
| GraphQL schema and wiring generated from the same proto | `graphql = true` in the `recordbuf` block of `build.gradle.kts`, `graphql/` |
| A graph edge from a relationship option (`Order.pets`), keyed by the `PetId` id view | `(recordbuf.ref)` on `OrderData.pet_ids`, `graphql/GraphQlConfig` |
| GraphQL mutations with generated input types (`PetDataInput`, the flat `UpdatePetRequestInput`, a `@oneOf` `kind`) read straight into the records | `Mutation` in `src/main/resources/graphql/schema.graphqls`, `Inputs.argument` in `graphql/PetGraphQlController` and `OrderGraphQlController`, `GraphQlMutationScenarios` |
| `service` declarations as GraphQL input roots, with request-only messages marked `RECORDBUF_USAGE_INPUT` | `service PetService` and `service OrderService` and `(recordbuf.usage)` in the proto |
| Apollo Federation entities (`@key` on Pet and Order), keyed by their id views | `(recordbuf.entity) = {key: "pet_id"}` in the proto, `GraphQlFederationScenarios` |
| GraphQL subscription over server-sent events | `watchOrder` in `graphql/OrderGraphQlController`, `GraphQlSubscriptionScenarios` |
| Validation constraints, enforced by Spring on REST and by the app on gRPC and GraphQL mutations | `(recordbuf.constraints)` in the proto, `rest/RestExceptionHandler`, `grpc/PetGrpcService`, `graphql/GraphQlValidation` |
| Avro bridge | `domain/AvroEventLog` stores each order event as Avro bytes |
| Schema evolution without lockstep upgrades | `evolution/UnknownFieldsTest`, `grpc/GrpcApiTest` |
| One black-box test suite, shared with the other pet store samples | `../scenarios`, bound to this app by the `scenarios/Spring*ScenariosTest` classes |

## The shape: views

A pet is three [views](https://bijnagte.github.io/recordbuf/reference/options/#views): `PetId` (what
identifies it), `PetData` (what a client says about it) and `PetMetadata` (what the server records).
`Pet` flattens all three as required views, so its record holds them as components (`pet.petId()`,
`pet.data()`, `pet.metadata()`), exposes their fields as its own (`pet.id()`, `pet.name()`,
`pet.addedAt()`), and implements `PetIdView`, `PetDataView` and `PetMetadataView`. `Order` is built the
same way from `OrderId`, `OrderData` and `OrderMetadata`.

- **Inputs carry only what the client knows.** `CreatePet` takes a `PetData`; `UpdatePet` takes an
  `UpdatePetRequest`, which flattens `PetId` and `PetData`. The server adds the id and the metadata, so
  `PetId.id`, `PetMetadata.added_at` and `OrderMetadata.placed_at` are `not_null`, and a stored `Pet`
  always has them.
- **Ids are typed.** Every request, event and ref that names a pet or an order carries `PetId` or
  `OrderId`, including `OrderData.pet_ids` as a `repeated PetId`. `PetRepository` and `PetService`
  take a `PetIdView`, so they accept a `PetId`, a `Pet` or a request that carries one.
- **Flat where clients read, nested on the wire.** The REST JSON and the GraphQL types are flat
  (`{"id": ..., "name": ..., "addedAt": ...}`), while the protobuf wire, proto3 JSON and the Avro events
  keep each view a nested message. A list of ids is a list of objects: `"petIds": [{"id": "..."}]`.

## Run it

The sample is a standalone Gradle build that includes the recordbuf repository two directories up,
so it always builds against the current generator and runtime. Run it from this directory (JDK 25):

```bash
./gradlew bootRun
```

REST and GraphQL are on port 8080 and gRPC on 9090. The app starts with three pets.

```bash
curl localhost:8080/pets
curl -X POST localhost:8080/pets -H 'content-type: application/json' \
  -d '{"name":"Polly","bird":{"species":"Parrot","canTalk":true},"priceCents":4000}'
curl -X POST localhost:8080/orders -H 'content-type: application/json' \
  -d '{"petIds":[{"id":"<a pet id from /pets>"}]}'
curl localhost:8080/events        # the order event, decoded from Avro
```

Swagger UI is at <http://localhost:8080/swagger-ui.html>, and the OpenAPI document it shows at
`/v3/api-docs` (`/v3/api-docs.yaml` for YAML).

GraphQL is one endpoint, `POST /graphql`. A query, with the `Order.pets` edge and the `kind` union:

```bash
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ pets { name priceCents kind { __typename ... on Dog { breed } } } }"}'
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ order(id: \"<an order id>\") { status pets { name } } }"}'
```

A mutation takes a generated input type. `createPet` takes a `PetDataInput`, which has the `kind` oneof
as a `@oneOf` input, so set exactly one of `dog`, `cat` or `bird`. The controller reads the argument
into a `PetData` record, validates it, and calls the same `PetService` as REST and gRPC. `updatePet`
takes the flat `UpdatePetRequestInput`: the pet's `id` next to its new data.

```bash
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"mutation { createPet(input: {name: \"Polly\", kind: {bird: {species: \"Parrot\", canTalk: true}}, priceCents: 4000}) { id name } }"}'
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"mutation { placeOrder(input: {petIds: [{id: \"<a pet id>\"}], attributes: [{key: \"gift\", value: \"yes\"}]}) { id pets { name } } }"}'
```

Reading an argument enforces only `not_null`, so the controllers run the app's Jakarta `Validator`
on the record, as the gRPC services do; a violated constraint (an empty `petIds`) is a
`BAD_REQUEST` error from `GraphQlErrorAdvice`.

A subscription is the same endpoint with `Accept: text/event-stream`. The response stays open and
each status change of the order arrives as an event. It ends when the order is delivered:

```bash
curl -N localhost:8080/graphql -H 'content-type: application/json' -H 'accept: text/event-stream' \
  -d '{"query":"subscription { watchOrder(orderId: \"<an order id>\") { status at } }"}'
```

`AdvanceOrder` moves an order to a new status over every transport, and each move reaches the
watchers. `AdvanceOrderRequest` flattens two views, `OrderId` and `OrderStatusChange`. Over REST,
`POST /orders/{id}/status` takes only the `OrderStatusChange` as its body, and the controller builds
the request from it and the id in the path:

```bash
curl -X POST localhost:8080/orders/<an order id>/status -H 'content-type: application/json' \
  -d '{"status":"ORDER_STATUS_SHIPPED"}'
```

GraphQL has the `advanceOrder(input: AdvanceOrderRequestInput!)` mutation and gRPC the
`OrderService/AdvanceOrder` rpc. Like gRPC's `WatchOrder`, the stream's first message is the order's
current status, and then comes each change until the order is delivered.

For gRPC, `./gradlew runGrpcClient` lists the pets with the generated blocking stub. The server
serves gRPC reflection, so `grpcurl` works too:

```bash
grpcurl -plaintext localhost:9090 list
grpcurl -plaintext localhost:9090 petstore.v1.PetService/ListPets
```

In Java, the generated stubs take and return the records:

```java
Pet pet = PetServiceGrpc.newBlockingStub(channel).getPet(GetPetRequest.builder().id(id).build());
Iterator<OrderStatusUpdate> updates = OrderServiceGrpc.newBlockingStub(channel)
    .watchOrder(WatchOrderRequest.builder().id(orderId).build());
```

Tests: `./gradlew build` (this also runs Spotless; `./gradlew spotlessApply` fixes formatting).

Most tests are the shared scenario suite in [`../scenarios`](../scenarios/README.md): black-box REST,
gRPC and GraphQL scenarios that call the app over the network. `build.gradle.kts` compiles the suite's
four source directories into the test source set, and `src/test/.../scenarios/Spring*ScenariosTest`
start the app on random ports and bind each scenario class to it. The tests that stay in this sample
need the app's internals: `grpc/GrpcApiTest` and `graphql/GraphQlApiTest` (watcher counts after a
cancel, the generated schema resource, unknown fields through a stored record),
`grpc/GrpcReflectionTest`, `domain/SchemaShapeTest`, `domain/ServiceTest`,
`evolution/UnknownFieldsTest` and `GenerationSmokeTest`. Spotless formats the suite too: the scenario
directory is a project of this build (`settings.gradle.kts`) that carries only the formatter.

Two tests serve the [docs site](../../site/README.md#code-snippets). `SnippetDriftTest` fails when a
copy under `site/docs/snippets/` no longer matches the file it was copied from: this sample's
generated output, its sources, or the test-only protos of the tutorial (`src/test/proto/tutorial/`) and
of single docs pages (`src/test/proto/docs/`). `LandingPageExamplesTest` and the tests in the `docs`
package run the usage code that the pages show, and check the JSON it prints against
`src/test/resources/docs/`, which the pages embed.

## How the OpenAPI side works

[springdoc](https://springdoc.org/) builds the paths and operations from the REST controllers. The
component schemas come from the proto: `jsonSchema = true` in `build.gradle.kts` generates
`petstore.schema.json`, the [JSON Schema](https://bijnagte.github.io/recordbuf/reference/json-schema/)
of the records' Jackson JSON, and `openapi/OpenApiConfig` puts those definitions in place of the
ones springdoc infers from the record classes. A request body refers to the input definition of its
message (`PetDataInput`), a response to the output one (`Pet`). OpenAPI 3.1 schemas are JSON Schema 2020-12, so only
the `$ref` paths change.

The inferred schemas have the right property names but lose rules the model has: the required fields
and constraints of `Pet` and `Order` (they sit in the flattened views), the values of `kind`, and
that at most one of `dog`, `cat` and `bird` is set. The shared `OpenApiScenarios` check that the served schemas
equal the generated ones, that each operation uses the right one, and that real responses validate
against them.

The two kinds hold the same limits. An input definition does not require what has a default, and the
output definition requires every property the app always writes, so generated TypeScript types need no
needless null checks. The document does not describe the error responses.

## How the gRPC side works

recordbuf generates a `<Service>Grpc` class for each `service` in the proto, the same shape
protoc-gen-grpc-java generates, with the records as the messages: a server base class
(`PetServiceImplBase`), a blocking and an async stub, and the method descriptors. `PetGrpcService`
and `OrderGrpcService` extend the base classes and are Spring components, so Spring Boot's gRPC
server binds them. The generated code needs `recordbuf-grpc` on the classpath.

The application decides its own error policy. `grpc/GrpcCalls` maps a `NotFoundException` to
`NOT_FOUND` and a constraint violation to `INVALID_ARGUMENT`, as REST and GraphQL do.

## How the GraphQL side works

GraphQL is opt-in. Here `build.gradle.kts` turns it on with `graphql = true` in the `recordbuf` block for every
file; the proto itself carries no GraphQL option, because it is shared with samples that do not
serve GraphQL (the file option `option (recordbuf.graphql) = true;` would turn it on for one file
and wins over the setting). It needs the Jackson
surface, which is on by default, because GraphQL renders values the way Jackson does.

**Generated from the proto:**

- `graphql/io/github/bijnagte/petstore/model/petstore.graphqls`: an object type per message, an
  interface per view (`PetIdView`, `PetDataView`, ...), which `Pet` and `Order` implement with their
  flat fields, enums, the `PetDataKind` union for the oneof, and `Order.pets`. It uses the `Long`, `DateTime`, `Duration`,
  `Bytes` and `JSON` scalars without declaring them: the runtime ships those declarations (see
  *Loading the schema*). The recordbuf Gradle plugin puts it in the resources, so it is in the jar with no copy step.
- `PetstoreGraphQlWiring`, next to the records: the data fetchers, the union type resolver, the
  view interfaces and the record classes that implement them, and the entity lookups. It never builds or embeds the schema.
- The edge. `(recordbuf.ref) = {type: "Pet", edge: "pets"}` on `OrderData.pet_ids` adds `pets: [Pet]!`
  next to the raw `petIds`. The ids are `PetId` records, the same id view `Pet`'s key flattens, which
  is how the ref finds its target.
- The federation keys. `(recordbuf.entity) = {key: "pet_id"}` on `Pet` (and `{key: "order_id"}` on
  `Order`) names the flattened id view, so both types get `@key(fields: "id")`, the view's one field,
  and the wiring answers `_entities` lookups for them.

**Written by hand:**

- `src/main/resources/graphql/schema.graphqls`: only the `Query`, `Mutation` and `Subscription` roots.
- `PetGraphQlController` and `OrderGraphQlController`: `pets`, `pet(id)`, `order(id)`, `advanceOrder(input)` and
  `watchOrder(orderId)`, calling the same `PetService` and `OrderService` as REST and gRPC.
  `watchOrder` adapts `OrderService.watch` to a `Flux` the same way `OrderGrpcService` adapts it to
  a gRPC stream: it completes on `ORDER_STATUS_DELIVERED` and unregisters the watcher on cancel.
- `GraphQlConfig`: applies `RecordbufGraphQl.configure` with the generated wiring (which also gives
  each view interface its type resolver), adds the runtime's shared schema files, builds the schema with `RecordbufGraphQl.federated`, and registers
  the batch loaders.
- `GraphQlErrorAdvice`: a missing pet or order becomes a `NOT_FOUND` error.

**Batch loaders and their names.** Edges and entity lookups never touch a repository. They ask a
DataLoader, named after the record class (`Class#getName()`, for example
`io.github.bijnagte.petstore.model.Pet`), for a set of ids, and the app answers with the records it
has. The ids are id view records (`PetId`, `OrderId`), which the generated wiring passes through
`toKey()` first, so an id that arrived with unknown fields still matches. The name is what Spring's
`BatchLoaderRegistry.forTypePair(PetId.class, Pet.class)` registers by default, so `GraphQlConfig`
needs no recordbuf-specific glue: one mapped batch loader per type, reading the repository. An id the loader leaves out resolves to `null` with an error naming the
id, so an order whose pet was deleted returns the other pets and one error. All the edges of a
request batch into a single loader call, and `_entities` lookups of `Pet` use the same loader.

**Loading the schema.** `application.properties` sets no schema locations. Spring's default,
`classpath:graphql/**/`, finds the hand-written root file and the generated file wherever the build
put it under `graphql/`, so no package path is spelled out. The runtime keeps its two shared files
under `recordbuf/graphql/`, outside every default scan (Spring's `classpath*:graphql/**` included),
so they are never loaded by accident or twice. `GraphQlConfig` adds them by URL:
`RecordbufGraphQl.scalarsSchemaUrl()` (the `Long`, `DateTime`, `Duration`, `Bytes` and `JSON`
declarations, shared by every generated file) and
`federationSchemaUrl()` (the Federation 2 `@link`).

**Federation and the extra dependency.** `{ _service { sdl } }` and `_entities` come from Apollo's
`federation-graphql-java-support`, which is the one dependency a federated app adds itself
(`libs.federation.graphql.java.support` in `build.gradle.kts`; Spring Boot does not manage its
version). recordbuf's runtime only compiles against it, so an app that does not serve entities
leaves it out and skips `federationSchemaUrl()` and `RecordbufGraphQl.federated`.

**Subscriptions use server-sent events.** Spring for GraphQL serves a subscription on the same
`/graphql` endpoint when the request asks for `text/event-stream`, so the sample needs no
WebSocket configuration.

## Validation

Constraints live in the proto, next to the field they guard:

```proto
string name = 1 [(recordbuf.constraints) = {not_blank: true, size: {max: 64}}];
int64 price_cents = 7 [(recordbuf.constraints) = {min: 0}];
```

recordbuf puts the matching Jakarta annotations on the generated record and never runs a
`Validator` itself. Who enforces them depends on the transport:

- **REST:** `@Valid` on the `@RequestBody` of `PetController` (a `PetData`) and `OrderController`, so
  Spring runs the Validator. A value Jackson cannot bind (`"priceCents": "abc"`) never reaches it: recordbuf's
  JSON support raises it, and `RestExceptionHandler` turns it into the same violation through
  `JsonViolations.from`.
- **gRPC:** `PetGrpcService` calls the injected `Validator` on create and update, and
  `GrpcCalls` fails the call with `INVALID_ARGUMENT`, listing `path: message` pairs in the status
  description. A request the wire cannot carry (an unparseable `id`) fails in the generated
  request marshaller, before interceptors or the service see it. grpc-java answers that with
  `UNKNOWN`, as it does for protobuf-java services.

REST answers every bad request with one shape: a 400 problem detail titled `Invalid request`:

```json
{"title": "Invalid request", "status": 400,
 "violations": [{"field": "name", "message": "must not be blank"}]}
```

A syntax error in the body is a plain 400 `Malformed request body`.

`PetId.id` is `not_null`, and so is every id. A create sends only `PetData`, which has no id, so the
id the server assigns can be required everywhere else. `UpdatePetRequest` cascades `valid` into its
`PetData`, so an update is checked against the same constraints as a create.

## Using recordbuf in your own project

This build is the template, with two differences:

- **Dependencies.** `settings.gradle.kts` includes the repository (`includeBuild`) so the plugin and
  the `io.github.bijnagte.recordbuf` artifacts resolve to local projects, and the plugin is applied
  without a version. In your project, drop that block, add `mavenCentral()` to `pluginManagement`
  repositories, give the plugin a version, and depend on the released versions. See the
  [Gradle setup](https://bijnagte.github.io/recordbuf/setup/gradle/).
- **The generator.** The plugin resolves `recordbuf-generator` and `protoc` itself. Here the
  `includeBuild` substitutes the in-repo generator, so the sample always runs the current one. Yours
  resolves the released generator from Maven Central.

`build.gradle.kts` is the Kotlin DSL. The `recordbuf` block holds the generator settings
(`srcDir`, `graphql`, `jsonSchema`), and generation runs before `compileJava` with no other wiring. Two things to
know when you read it:

- It does not turn on `protobufJava`, because nothing here uses protobuf-java message classes.
- It trusts Avro's generated package at runtime (`domain/AvroEventLog`): Avro 1.11+ refuses to
  instantiate classes it was not told about.

## Limits worth knowing

- Unknown fields survive the protobuf wire, as `UnknownFieldsTest` shows, and an Avro round trip
  (the wrapper carries them in an `unknownFields` array). The event log is Avro only, and nothing
  sends it unknown fields.
- Storage is in memory behind `PetRepository` / `OrderRepository`. They are the seams where a
  database would go.
