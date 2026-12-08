# Pet store sample

A Spring Boot pet store that shows the recordbuf pitch end to end: one `.proto` generates Java
records, and those records are the domain model for REST, gRPC, GraphQL and Avro. There are no DTOs
and no mappers between the transports.

```mermaid
flowchart TB
  proto["petstore.proto"] -->|"protoc + recordbuf"| rec["Records, Avro twins, converters"]
  rec --> svc["PetService / OrderService"]
  svc --> rest["REST controllers (Jackson JSON)"]
  svc --> grpc["gRPC services (protobuf wire)"]
  svc --> gql["GraphQL controllers (/graphql)"]
  proto -->|"graphql=on parameter"| sdl["petstore.graphqls + PetstoreGraphQlWiring"]
  sdl --> gql
  svc -->|"order placed"| log["Avro event log"]
  log --> events["GET /events"]
  grpc --> watch["WatchOrder (server streaming)"]
  gql --> sub["watchOrder (subscription over SSE)"]
```

## What it demonstrates

| Feature | Where to look |
|---|---|
| Records generated from one schema | `samples/proto/petstore/v1/petstore.proto` (shared by every pet store sample; this build adds `../proto` as a proto source directory) |
| Sealed oneof (`Pet.Kind`: dog, cat or bird) | `Pet` in the proto, `SeedData` and `SchemaShapeTest` |
| `Timestamp` as `java.time.Instant`, repeated and map fields | `Pet.addedAt`, `Pet.tags`, `Order.attributes` |
| Your own interface on a record (`java_interface`) | `Pet` implements `domain/Priced` |
| Builders instead of constructors | every `*.builder()` and `toBuilder()` call in `domain/` |
| REST with the records as bodies, via Jackson | `rest/` |
| gRPC stubs generated from the proto's `service`s, with the records as the messages | `PetServiceGrpc` and `OrderServiceGrpc` (generated), extended in `grpc/` |
| gRPC server reflection, so grpcurl works | `io.grpc:grpc-services` in `build.gradle`, `grpc/GrpcReflectionTest` (the other gRPC scenarios are `GrpcScenarios`) |
| Server streaming | `WatchOrder` in `grpc/OrderGrpcService` |
| GraphQL schema and wiring generated from the same proto | `option 'graphql=on'` on the recordbuf plugin in `build.gradle`, `graphql/` |
| A graph edge from a relationship option (`Order.pets`) | `(recordbuf.ref)` on `Order.pet_ids`, `graphql/GraphQlConfig` |
| GraphQL mutations with generated input types (`PetInput`, a `@oneOf` `kind`) read straight into the records | `Mutation` in `src/main/resources/graphql/schema.graphqls`, `Inputs.argument` in `graphql/PetGraphQlController` and `OrderGraphQlController`, `GraphQlMutationScenarios` |
| `service` declarations as GraphQL input roots, with request-only messages marked `RECORDBUF_GRAPHQL_INPUT` | `service PetService` and `service OrderService` and `(recordbuf.graphql_usage)` in the proto |
| Apollo Federation entities (`@key` on Pet and Order) | `(recordbuf.entity)` in the proto, `GraphQlFederationScenarios` |
| GraphQL subscription over server-sent events | `watchOrder` in `graphql/OrderGraphQlController`, `GraphQlSubscriptionScenarios` |
| Validation constraints, enforced by Spring on REST and by the app on gRPC and GraphQL mutations | `(recordbuf.constraints)` in the proto, `rest/RestExceptionHandler`, `grpc/PetGrpcService`, `graphql/GraphQlValidation` |
| Avro bridge | `domain/AvroEventLog` stores each order event as Avro bytes |
| Schema evolution without lockstep upgrades | `evolution/UnknownFieldsTest`, `grpc/GrpcApiTest` |
| One black-box test suite, shared with the other pet store samples | `../scenarios`, bound to this app by the `scenarios/Spring*ScenariosTest` classes |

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
  -d '{"petIds":["<a pet id from /pets>"]}'
curl localhost:8080/events        # the order event, decoded from Avro
```

GraphQL is one endpoint, `POST /graphql`. A query, with the `Order.pets` edge and the `kind` union:

```bash
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ pets { name priceCents kind { __typename ... on Dog { breed } } } }"}'
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ order(id: \"<an order id>\") { status pets { name } } }"}'
```

A mutation takes a generated input type. `PetInput` has the `kind` oneof as a `@oneOf` input, so set
exactly one of `dog`, `cat` or `bird`. The controller reads the argument into a `Pet` record,
validates it, and calls the same `PetService` as REST and gRPC:

```bash
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"mutation { createPet(input: {name: \"Polly\", kind: {bird: {species: \"Parrot\", canTalk: true}}, priceCents: 4000}) { id name } }"}'
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"mutation { placeOrder(input: {petIds: [\"<a pet id>\"], attributes: [{key: \"gift\", value: \"yes\"}]}) { id pets { name } } }"}'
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
watchers. Over REST, `POST /orders/{id}/status` takes the generated `AdvanceOrderRequest` as its
body (the id in the path wins):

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
    .watchOrder(WatchOrderRequest.builder().orderId(orderId).build());
```

Tests: `./gradlew build` (this also runs Spotless; `./gradlew spotlessApply` fixes formatting).

Most tests are the shared scenario suite in [`../scenarios`](../scenarios/README.md): black-box REST,
gRPC and GraphQL scenarios that call the app over the network. `build.gradle` compiles the suite's
four source directories into the test source set, and `src/test/.../scenarios/Spring*ScenariosTest`
start the app on random ports and bind each scenario class to it. The tests that stay in this sample
need the app's internals: `grpc/GrpcApiTest` and `graphql/GraphQlApiTest` (watcher counts after a
cancel, the generated schema resource, unknown fields through a stored record),
`grpc/GrpcReflectionTest`, `domain/SchemaShapeTest`, `domain/ServiceTest`,
`evolution/UnknownFieldsTest` and `GenerationSmokeTest`. Spotless formats the suite too: the scenario
directory is a project of this build (`settings.gradle.kts`) that carries only the formatter.

## How the gRPC side works

recordbuf generates a `<Service>Grpc` class for each `service` in the proto, the same shape
protoc-gen-grpc-java generates, with the records as the messages: a server base class
(`PetServiceImplBase`), a blocking and an async stub, and the method descriptors. `PetGrpcService`
and `OrderGrpcService` extend the base classes and are Spring components, so Spring Boot's gRPC
server binds them. The generated code needs `recordbuf-grpc` on the classpath.

The application decides its own error policy. `grpc/GrpcCalls` maps a `NotFoundException` to
`NOT_FOUND` and a constraint violation to `INVALID_ARGUMENT`, as REST and GraphQL do.

## How the GraphQL side works

GraphQL is opt-in. Here `build.gradle` turns it on with the plugin parameter `graphql=on` for every
file; the proto itself carries no GraphQL option, because it is shared with samples that do not
serve GraphQL (the file option `option (recordbuf.graphql) = true;` would turn it on for one file
and wins over the parameter). It needs the Jackson
surface, which is on by default, because GraphQL renders values the way Jackson does.

**Generated from the proto:**

- `graphql/io/github/bijnagte/petstore/model/petstore.graphqls`: an object type per message, enums,
  the `PetKind` union for the oneof, and `Order.pets`. It uses the `Long`, `DateTime`, `Duration`,
  `Bytes` and `JSON` scalars without declaring them: the runtime ships those declarations (see
  *Loading the schema*). The build copies the file into the jar's resources (`processResources` in
  `build.gradle`).
- `PetstoreGraphQlWiring`, next to the records: the data fetchers, the union type resolver, and the
  entity lookups. It never builds or embeds the schema.
- The edge. `(recordbuf.ref) = {type: "Pet", edge: "pets"}` on `Order.pet_ids` adds `pets: [Pet]!`
  next to the raw `petIds`. A ref needs the id's Java type to equal the target's key type, so both
  `Order.pet_ids` and `PlaceOrderRequest.pet_ids` carry `java_type = "java.util.UUID"`. The wire
  and the JSON are unchanged: they are still strings.
- The federation keys. `(recordbuf.entity) = {key: "id"}` on `Pet` and `Order` puts `@key(fields:
  "id")` on both types and makes the wiring answer `_entities` lookups for them.

**Written by hand:**

- `src/main/resources/graphql/schema.graphqls`: only the `Query`, `Mutation` and `Subscription` roots.
- `PetGraphQlController` and `OrderGraphQlController`: `pets`, `pet(id)`, `order(id)`, `advanceOrder(input)` and
  `watchOrder(orderId)`, calling the same `PetService` and `OrderService` as REST and gRPC.
  `watchOrder` adapts `OrderService.watch` to a `Flux` the same way `OrderGrpcService` adapts it to
  a gRPC stream: it completes on `ORDER_STATUS_DELIVERED` and unregisters the watcher on cancel.
- `GraphQlConfig`: applies `RecordbufGraphQl.configure` with the generated wiring, adds the
  runtime's shared schema files, builds the schema with `RecordbufGraphQl.federated`, and registers
  the batch loaders.
- `GraphQlErrorAdvice`: a missing pet or order becomes a `NOT_FOUND` error.

**Batch loaders and their names.** Edges and entity lookups never touch a repository. They ask a
DataLoader, named after the record class (`Class#getName()`, for example
`io.github.bijnagte.petstore.model.Pet`), for a set of ids, and the app answers with the records it
has. That name is what Spring's `BatchLoaderRegistry.forTypePair(UUID.class, Pet.class)` registers
by default, so `GraphQlConfig` needs no recordbuf-specific glue: one mapped batch loader per type,
reading the repository. An id the loader leaves out resolves to `null` with an error naming the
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
(`libs.federation.graphql.java.support` in `build.gradle`; Spring Boot does not manage its
version). recordbuf's runtime only compiles against it, so an app that does not serve entities
leaves it out and skips `federationSchemaUrl()` and `RecordbufGraphQl.federated`.

**Subscriptions use server-sent events.** Spring for GraphQL serves a subscription on the same
`/graphql` endpoint when the request asks for `text/event-stream`, so the sample needs no
WebSocket configuration.

## Validation

Constraints live in the proto, next to the field they guard:

```proto
string name = 2 [(recordbuf.constraints) = {not_blank: true, size: {max: 64}}];
int64 price_cents = 9 [(recordbuf.constraints) = {min: 0}];
```

recordbuf puts the matching Jakarta annotations on the generated record and never runs a
`Validator` itself. Who enforces them depends on the transport:

- **REST:** `@Valid` on the `@RequestBody` of `PetController` and `OrderController`, so Spring runs
  the Validator. A value Jackson cannot bind (`"priceCents": "abc"`) never reaches it: recordbuf's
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

`Pet.id` is deliberately unconstrained: it is null on create because the server assigns it, so a
`not_null` there would reject every create. Telling "assigned by the server" apart from "required"
is a follow-on.

## Using recordbuf in your own project

This build is the template, with two differences:

- **Dependencies.** `settings.gradle.kts` includes the repository so the `io.github.bijnagte.recordbuf`
  artifacts resolve to local projects. In your project, drop that block and depend on the released
  versions.
- **The protoc plugin.** `protoc-gen-recordbuf` is an executable, not a Gradle plugin, so the
  protobuf Gradle plugin is pointed at it by path. Here the path is the launcher built from the
  repository. Yours would be the unzipped release launcher; see the
  root [README](../../README.md#quick-start).

The `build.gradle` here is Groovy because the protobuf Gradle plugin's per-task settings are easier
to drive from Groovy. Two things to know when you read it:

- It removes protoc's `java` builtin, because nothing here uses protobuf-java message classes.
- It trusts Avro's generated package at runtime (`domain/AvroEventLog`): Avro 1.11+ refuses to
  instantiate classes it was not told about.

## Limits worth knowing

- Unknown fields survive the protobuf wire, as `UnknownFieldsTest` shows, but not an Avro round trip
  yet. The event log is Avro only, and nothing sends it unknown fields.
- Storage is in memory behind `PetRepository` / `OrderRepository`. They are the seams where a
  database would go.
