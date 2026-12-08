# Pet store sample: Quarkus

The pet store on [Quarkus](https://quarkus.io/) 4, over REST, gRPC and GraphQL, with the Avro event
log. It uses the same `.proto` as the [Spring sample](../petstore/README.md), and the records that
recordbuf generates from it are the domain model, with no DTOs and no mappers. This sample shows what
Quarkus's own pieces (REST with Jackson, `quarkus-grpc`, SmallRye GraphQL, Hibernate Validator) need
to take the code recordbuf generates, and where they cannot: SmallRye GraphQL is code-first, so it
reads the generated records instead of the generated schema, and that is where the
[gaps](#gaps-smallrye-graphql-and-the-generated-records) are.

```mermaid
flowchart TB
  proto["petstore.proto (shared)"] -->|"protoc + recordbuf<br/>(no graphql=on)"| rec["Records, Avro twins, converters, gRPC stubs"]
  rec --> svc["PetService / OrderService"]
  svc --> rest["REST resources<br/>(Jackson 3 + RecordbufJsonModule, @Valid)"]
  svc --> grpc["gRPC services, bound to Quarkus<br/>by GrpcBindings (Vert.x gRPC server)"]
  svc --> gql["@GraphQLApi classes<br/>(SmallRye, code-first)"]
  rec -.->|"read as plain types"| gql
  gql --> http["POST /graphql"]
  gql --> ws["graphql-ws on /graphql<br/>(watchOrder subscription)"]
  svc -->|"order placed"| log["Avro event log"]
  log --> events["GET /events"]
  grpc --> watch["WatchOrder (server streaming)"]
```

## What it demonstrates

| Feature | Where to look |
|---|---|
| Records generated from one schema, with no GraphQL schema (the sample is code-first) | `samples/proto/petstore/v1/petstore.proto` (shared; this build adds `../proto` as a proto source directory), the `recordbuf` plugin without `graphql=on` in `build.gradle` |
| REST with the records as bodies, through Jackson (Jackson 3, as Quarkus 4 uses) | `rest/`, `config/JsonConfig` |
| The shared `Invalid request` problem body, including Jackson binding failures through `JsonViolations` | `rest/RestExceptionHandler` |
| Validation: `@Valid` on REST bodies (Quarkus's Hibernate Validator), a plain validator on gRPC | `rest/PetResource`, `config/ValidationConfig`, `grpc/GrpcCalls` |
| gRPC stubs generated from the proto's `service`s, bound to Quarkus's gRPC server | `grpc/GrpcBindings`, `grpc/VertxMarshallers`, `grpc/PetGrpcService`, `grpc/OrderGrpcService` |
| gRPC server reflection, so grpcurl works | `quarkus.grpc.server.enable-reflection-service` in `application.properties`, `grpc/GrpcReflectionTest` |
| Server streaming, with the current status first | `WatchOrder` in `grpc/OrderGrpcService`, `domain/OrderService.watch` |
| Code-first GraphQL over the generated records: queries, `deletePet`, the `Order.pets` edge batched through `@Source List<Order>` | `graphql/PetGraphQlApi`, `graphql/OrderGraphQlApi` |
| Subscriptions over graphql-ws, and the watcher released on cancel | `OrderGraphQlApi.watchOrder`, `graphql/QuarkusGraphQlTest` |
| Error classification (`NOT_FOUND`, `BAD_REQUEST`) | `graphql/ClassificationExtension` |
| Avro bridge | `domain/AvroEventLog` stores each order event as Avro bytes |
| The shared black-box scenario suite, every transport, with the gaps disabled by name | `../scenarios`, bound by `scenarios/Quarkus*ScenariosTest` |

## Run it

The sample is a standalone Gradle build that includes the recordbuf repository two directories up,
so it always builds against the current generator and runtime. Run it from this directory (JDK 25):

```bash
./gradlew quarkusDev
```

REST, GraphQL and gRPC are all on port 8080: Quarkus 4 serves gRPC on the HTTP server's port. The app
starts with three pets. The requests are the ones in the [Spring sample's
README](../petstore/README.md#run-it), except for subscriptions, which are graphql-ws on a
WebSocket, not server-sent events, and for the GraphQL mutations that create data (see the gaps):

```bash
curl localhost:8080/pets
curl localhost:8080/events        # the order event, decoded from Avro
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ pets { name priceCents tags } }"}'
curl localhost:8080/graphql/schema.graphql    # the schema SmallRye built from the records
grpcurl -plaintext localhost:8080 list
websocat -E --protocol graphql-transport-ws ws://localhost:8080/graphql   # then send:
#   {"type":"connection_init"}
#   {"id":"1","type":"subscribe","payload":{"query":"subscription { watchOrder(orderId: \"<an order id>\") { status } }"}}
```

Tests: `./gradlew build` (this also runs Spotless; `./gradlew spotlessApply` fixes formatting).
Most tests are the shared scenario suite in [`../scenarios`](../scenarios/README.md): `build.gradle`
compiles its four source directories into the test source set, and the `scenarios/Quarkus*ScenariosTest`
classes are `@QuarkusTest`s that bind each scenario class to the app (`quarkus.http.test-port=0` picks a
random port; gRPC is on the same one). `@QuarkusTest` starts the application once for the whole run, not
once per class. A scenario SmallRye or Quarkus cannot run is overridden and `@Disabled` with a reason
that names its entry in [`docs/known-findings.md`](../../docs/known-findings.md) (`scenarios/QuarkusGaps`),
so the build reports it as skipped. The tests that stay in this sample need the app's internals:
`grpc/GrpcReflectionTest` and `graphql/QuarkusGraphQlTest` (the GraphQL API the scenarios cannot run,
with its data created over REST, and the watcher count after a cancel).

## How Quarkus wires recordbuf

**Quarkus 4, because of Jackson.** recordbuf's JSON support is built on Jackson 3 (`tools.jackson`).
Quarkus 3 is on Jackson 2, which cannot register a Jackson 3 module, so this sample uses Quarkus 4.0.1
(the platform BOM and the Gradle plugin share the version), whose `quarkus-jackson` is Jackson 3. It
runs on the repository's Gradle 9.9.1 and the Java 25 toolchain unchanged.

**JSON: a `JsonMapperBuilderCustomizer`.** `quarkus-rest-jackson` builds the `JsonMapper` and hands its
builder to every `JsonMapperBuilderCustomizer` bean, so `config/JsonConfig` is one bean that adds
`new RecordbufJsonModule()`. Jackson then reads and writes the records through the annotations
recordbuf put on them. Quarkus turns `FAIL_ON_UNKNOWN_PROPERTIES` off, so the records keep unknown
properties, as the scenario suite checks.

**Errors on REST.** `rest/RestExceptionHandler` holds `@ServerExceptionMapper` methods that answer
`NotFoundException`, `ConstraintViolationException` (from `@Valid`, and what wire decode and record
constructors throw) and Jackson's `MismatchedInputException` (through `JsonViolations.from`) with the
shared 400 `Invalid request` problem body and 404. Quarkus has a mapper of its own for
`MismatchedInputException` that writes a different body; declaring the same exception replaces it. A
body that is not JSON arrives as a `WebApplicationException` with Jackson's exception as its cause. A
`@Valid` argument's violation path starts with the method and parameter names (`create.arg0.name`), so
the handler drops them to report `name`, as the other samples do.

**Validation: `quarkus-hibernate-validator`, and a plain validator for gRPC.** The REST resources put
`@Valid` on the body, and Quarkus validates the generated records against the Jakarta annotations
recordbuf put on them. A gRPC service method is an override of the generated base class, and Bean
Validation does not allow an override to add parameter constraints, so the gRPC services call a
`Validator` themselves. It is not the one Quarkus injects: Quarkus's picks the message language
through a resolver that SmallRye GraphQL registers, which throws a `NullPointerException` on an
event-loop thread that has served a GraphQL subscription (the subscription's context is still on the
thread, with no data-fetching environment in it), and gRPC calls run on those threads.
`config/ValidationConfig` builds a plain Hibernate Validator for them.

**gRPC: `quarkus-grpc`, with two adaptations.** Quarkus 4 serves gRPC with Vert.x's gRPC server, on
the HTTP port, and serves the beans that carry `@GrpcService` and implement `BindableService`.
`PetGrpcService` and `OrderGrpcService` extend the generated `ImplBase` classes as in the other samples,
but:

- Vert.x's bridge casts every marshaller to `PrototypeMarshaller`, and recordbuf's are plain
  `Marshaller`s, so the server does not start. `grpc/VertxMarshallers` rebuilds each service definition
  with wrapped marshallers. See [the known finding](../../docs/known-findings.md#quarkuss-grpc-server-needs-a-prototypemarshaller).
- The generated `bindService()` is final, and Quarkus rejects a `BindableService` bean without
  `@GrpcService`. So the two services are plain objects, and `grpc/GrpcBindings` has the `@GrpcService`
  beans, which create them and hand Quarkus their adapted definitions.

Both services run on the event loop (neither `@Blocking`): the services are in-memory and nothing blocks.
A service that does needs `@Blocking`. Reflection is one property,
`quarkus.grpc.server.enable-reflection-service=true`, and it reads the descriptors the generated stubs
embed. The Quarkus platform manages grpc-java 1.81 and recordbuf-grpc builds against 1.84, so `build.gradle`
imports the Quarkus BOM and the `grpc-bom` as plain platforms (not `enforcedPlatform`, which would pin the
older one) and Gradle takes 1.84.1 for every `io.grpc` artifact. protobuf-java is aligned the same way, by
the direct dependency.

**GraphQL: SmallRye, code-first.** `quarkus-smallrye-graphql` builds the schema from `@GraphQLApi` classes
and the types they use, so this sample has no `.graphqls` file, no `graphql=on`, no `recordbuf-graphql`
module and none of the generated wiring: the records are plain GraphQL types, which is what a Quarkus
adopter writes. `graphql/PetGraphQlApi` and `graphql/OrderGraphQlApi` return the generated records
directly. The `Order.pets` edge is a method on `@Source List<Order>`, which SmallRye batches into one call
(it returns one list of pets per order). `watchOrder` returns a Mutiny `Multi` over `OrderService.watch`
and completes on `ORDER_STATUS_DELIVERED`; SmallRye serves it over graphql-ws on `/graphql` (the same path
as queries) and cancels the `Multi` when the socket closes, which releases the watcher.

**Error classification.** SmallRye reports every data-fetching error as `classification:
DataFetchingException` and hides the message of a runtime exception. `graphql/ClassificationExtension` is
an `ErrorExtensionProvider` (found by `ServiceLoader`, listed in `META-INF/services`) that sets
`extensions.classification` to `NOT_FOUND` or `BAD_REQUEST`, and `application.properties` lists the
exceptions whose messages SmallRye may show.

**The build.** The protobuf Gradle plugin (0.10.1) and the Quarkus plugin do not work together as they
come: Quarkus adds source sets with hyphenated names (`native-test`, `quarkus-generated-sources`), the
protobuf plugin looks up their configurations as `native-testCompileOnly`, but Gradle names them
`nativeTestCompileOnly`, and applying the second plugin fails with "Configuration with name
'native-testCompileOnly' not found". `build.gradle` declares the names the protobuf plugin looks for
before applying either plugin. The shared proto sits outside `src/main/proto` (`../proto`), where
Quarkus's own gRPC code generation does not scan, so only recordbuf generates stubs; recordbuf's output
is on the main source set like any protobuf plugin output.

## Gaps: SmallRye GraphQL and the generated records

SmallRye builds its schema from Java types, and the types here are generated, so a limit of SmallRye
that needs an annotation on the type cannot be worked around in the sample (and the sample does not wrap
the records in types of its own). Each gap is an entry in
[`docs/known-findings.md`](../../docs/known-findings.md), and each scenario it keeps from running is
`@Disabled` in the binding with the entry's heading:

| Gap | Effect | Scenarios disabled |
|---|---|---|
| [SmallRye GraphQL cannot take a generated record as an input type](../../docs/known-findings.md#smallrye-graphql-cannot-take-a-generated-record-as-an-input-type) | no `createPet`, `updatePet`, `placeOrder` or `advanceOrder` mutation (the app does not start if one is declared) | all of `GraphQlMutationScenarios` but the `@oneOf` one, `orderEdgeReturnsNullAndAnErrorForADeletedPet`, `GraphQlSubscriptionScenarios`, `EventScenarios.rejectedOrdersAreNotLogged` (they seed or drive data through those mutations) |
| [SmallRye GraphQL cannot expose a oneof as a union](../../docs/known-findings.md#smallrye-graphql-cannot-expose-a-oneof-as-a-union) | `Pet` has no `kind` field and there is no `@oneOf` input | `GraphQlQueryScenarios.petsQueryReturnsTheGeneratedTypes...`, `GraphQlMutationScenarios.createPetWithTwoKindsSetIsRejectedByOneOf` |
| [SmallRye GraphQL cannot serve federation for generated records](../../docs/known-findings.md#smallrye-graphql-cannot-serve-federation-for-generated-records) | no `_entities`, `_service` or `@key` | `GraphQlFederationScenarios` |
| [Quarkus's gRPC server needs a PrototypeMarshaller](../../docs/known-findings.md#quarkuss-grpc-server-needs-a-prototypemarshaller) | worked around in `grpc/VertxMarshallers`; every Quarkus adopter of the stubs needs it | none |
| [Quarkus's gRPC server fails an undecodable request with INTERNAL](../../docs/known-findings.md#quarkuss-grpc-server-fails-an-undecodable-request-with-internal) | the call fails with `INTERNAL`, not `UNKNOWN` | the two `GrpcScenarios` that send an unparseable id |

What does pass: REST and the Avro events in full (but for the one scenario that sends a GraphQL
mutation), gRPC (but for the two decode-status scenarios), and from GraphQL the `aMissingPetIsANotFoundError`
query scenario. `graphql/QuarkusGraphQlTest` covers the rest of what SmallRye serves, with its data
created over REST: `pets`, `pet(id)`, the not-found and bad-id errors, the batched `Order.pets` edge,
`deletePet`, the subscription to `DELIVERED` and the watcher released on cancel.

## Things to know

- **The schema is SmallRye's, not the generated one.** `curl localhost:8080/graphql/schema.graphql` shows
  it. Differences a client may notice: ids are `String` (not `ID`) on output; `priceCents` is a
  `BigInteger` scalar, not `Long` (it is still a JSON number); a `map<string, string>` is a list of
  `Entry_String_String { key value }` (the same selection the other samples use, with an optional `key`
  filter argument); list items are nullable. `id` arguments are `ID` in the schema but `String` in the
  Java methods, because SmallRye 3.0.0.Beta9 rejects an `ID` it must coerce into a `UUID`.
- A pet that was deleted is `null` in `Order.pets`, with no error. The batched edge has no way to report
  one error for one element, so it does not match the other samples (which return the error naming the
  id); its scenario is disabled anyway, by the input-type gap.
- The GraphQL UI and the schema endpoint are SmallRye's defaults; the UI is only in dev mode.
- REST resource methods run on worker threads (Quarkus's default for methods that return plain values),
  gRPC services on the event loop.

## Using recordbuf with Quarkus in your own project

This build is the template; see the [Spring sample](../petstore/README.md#using-recordbuf-in-your-own-project)
for the two differences (depend on the released `io.github.bijnagte.recordbuf` artifacts instead of
including this repository, and point the protobuf Gradle plugin at the released
`protoc-gen-recordbuf` launcher). Versions: Quarkus 4.0.1 (platform BOM and Gradle plugin), Gradle 9.9.1.
Keep the proto outside `src/main/proto`, add the hyphenated-source-set configurations before applying
the two plugins, and add `grpc/VertxMarshallers` and `grpc/GrpcBindings` until `RecordbufGrpc`'s
marshallers implement `PrototypeMarshaller`.
