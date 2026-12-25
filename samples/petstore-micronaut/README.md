# Pet store sample: Micronaut

The pet store on [Micronaut](https://micronaut.io/) 5, over REST, gRPC and GraphQL, with the Avro
event log. It uses the same `.proto` as the [Spring sample](../petstore/README.md), and the records
that recordbuf generates from it are the domain model, with no DTOs and no mappers. This sample
shows what Micronaut's own pieces (Jackson databind, `micronaut-grpc`, `micronaut-graphql`) need to
take the code and the wiring recordbuf generates.

```mermaid
flowchart TB
  proto["petstore.proto (shared)"] -->|"recordbuf Gradle plugin<br/>graphql = true"| rec["Records, Avro wrappers"]
  rec --> svc["PetService / OrderService"]
  svc --> rest["REST controllers<br/>(Jackson databind + RecordbufJsonModule)"]
  svc --> grpc["gRPC services (micronaut-grpc binds the ImplBase beans)"]
  svc --> gql["GraphQL data fetchers"]
  proto -->|"graphql = true"| sdl["petstore.graphqls + PetstoreGraphQlWiring"]
  sdl --> bean["GraphQL bean (GraphQlConfig)"]
  gql --> bean
  bean --> http["POST /graphql (micronaut-graphql)"]
  bean --> ws["graphql-ws on /graphql<br/>(watchOrder subscription)"]
  proto -->|"jsonSchema = true"| schema["petstore.schema.json"]
  schema --> openapi["OpenAPI document (/openapi.json, Swagger UI)"]
  rest -->|"Micronaut OpenAPI, at compile time"| openapi
  svc -->|"order placed"| log["Avro event log"]
  log --> events["GET /events"]
  grpc --> watch["WatchOrder (server streaming)"]
```

## What it demonstrates

| Feature | Where to look |
|---|---|
| Records generated from one schema, with the GraphQL surface switched on by a plugin setting | `samples/proto/petstore/v1/petstore.proto` (shared; this build adds `../proto` as a proto source directory), `graphql = true` in `build.gradle.kts` |
| REST with the records as bodies, through Jackson databind (not Micronaut Serde) | `rest/`, `config/JsonConfig` |
| The shared `Invalid request` problem body, including Jackson binding failures through `JsonViolations` | `rest/RestExceptionHandler` |
| An OpenAPI document whose schemas are the generated JSON Schema | `openapi/OpenApiController`, `openapi.properties`, `jsonSchema = true` in `build.gradle.kts`, `OpenApiScenarios` |
| Validation with Hibernate Validator used directly, on every transport | `config/ValidationConfig`, `rest/RestValidation`, `grpc/GrpcCalls`, `graphql/GraphQlValidation` |
| gRPC stubs generated from the proto's `service`s, bound by `micronaut-grpc` | `grpc/PetGrpcService`, `grpc/OrderGrpcService` |
| gRPC server reflection, so grpcurl works | `grpc/GrpcReflection`, `grpc/GrpcReflectionTest` |
| Server streaming, with the current status first | `WatchOrder` in `grpc/OrderGrpcService`, `domain/OrderService.watch` |
| A `GraphQL` bean built from the generated schema and wiring, with Apollo Federation | `graphql/GraphQlConfig`, `GraphQlFederationScenarios` |
| The `Order.pets` edge and `_entities` batched through DataLoaders | `GraphQlConfig.dataLoaderRegistry` |
| Mutations with generated input types (`PetDataInput`, `UpdatePetRequestInput`, a `@oneOf` `kind`) read straight into the records | `Inputs.argument` in `graphql/PetDataFetchers`, `graphql/OrderDataFetchers` |
| Subscriptions over graphql-ws, and the watcher released on cancel | `graphql/OrderDataFetchers.watchOrder`, `graphql/CancellingGraphQlInvocation`, `graphql/GraphQlSubscriptionWatcherTest` |
| Error classification (`BAD_REQUEST`, `NOT_FOUND`, `inputPaths`) | `graphql/GraphQlErrors` |
| Avro bridge | `domain/AvroEventLog` stores each order event as Avro bytes |
| The shared black-box scenario suite, every transport | `../scenarios`, bound by `scenarios/Micronaut*ScenariosTest` |

## Run it

The sample is a standalone Gradle build that includes the recordbuf repository two directories up,
so it always builds against the current generator and runtime. Run it from this directory (JDK 25):

```bash
./gradlew run
```

REST and GraphQL are on port 8080 and gRPC on 9090. The app starts with three pets. The requests
are the ones in the [Spring sample's README](../petstore/README.md#run-it), except for
subscriptions, which are graphql-ws on a WebSocket, not server-sent events:

```bash
curl localhost:8080/pets
curl localhost:8080/events        # the order event, decoded from Avro
curl localhost:8080/openapi.json  # Swagger UI is at /swagger-ui/index.html
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ pets { name priceCents kind { __typename ... on Dog { breed } } } }"}'
grpcurl -plaintext localhost:9090 list
websocat -E --protocol graphql-transport-ws ws://localhost:8080/graphql   # then send:
#   {"type":"connection_init"}
#   {"id":"1","type":"subscribe","payload":{"query":"subscription { watchOrder(orderId: \"<an order id>\") { status } }"}}
```

Tests: `./gradlew build` (this also runs Spotless; `./gradlew spotlessApply` fixes formatting). It runs on the JVM only; [Native](#native) covers the executable. Most
tests are the shared scenario suite in [`../scenarios`](../scenarios/README.md): `build.gradle.kts`
compiles its four source directories into the test source set, and the
`scenarios/Micronaut*ScenariosTest` classes start the app on random HTTP and gRPC ports
(`src/test/resources/application-test.properties`) and bind each scenario class to it, with the
graphql-ws subscription client. Each test class starts its own application. The tests that stay in
this sample need the app's internals: `grpc/GrpcReflectionTest` and
`graphql/GraphQlSubscriptionWatcherTest` (the watcher count after a cancel).

## How Micronaut wires recordbuf

**Micronaut 5, because of Jackson.** recordbuf's JSON support is built on Jackson 3
(`tools.jackson`). Micronaut 4 is on Jackson 2, which cannot register a Jackson 3 module, so this
sample uses the Micronaut 5 platform (5.2.9 with Gradle plugin 5.1.0), whose
`micronaut-jackson-databind` is Jackson 3. It runs on the repository's Gradle 9.9.1 and the Java 25
toolchain unchanged.

**JSON: Jackson databind, not Micronaut Serde.** `micronaut-jackson-databind` is the JSON codec, so
Jackson reads the generated records through the annotations recordbuf put on them. Serde would need
introspection metadata on every record, which the generated sources do not carry. Micronaut puts
every `JacksonModule` bean into the mapper it builds, so `config/JsonConfig` is one bean returning
`new RecordbufJsonModule()`. The module is also in `META-INF/services`, which Micronaut's module
scan would pick up; the bean makes the registration explicit. An opt-in `-Pserde` variant of this build, and what it would take to make Serde a first-class option, is written up in [SERDE.md](SERDE.md).

**Errors on REST.** A body Jackson cannot bind reaches the app as Jackson's own exception, not
wrapped in a Micronaut one, and a syntax error as Micronaut's `JsonSyntaxException`.
`rest/RestExceptionHandler` is a controller with global `@Error` methods that answers
`NotFoundException`, `ConstraintViolationException` (which is also what wire decode and record
constructors throw) and `JacksonException` (through `JsonViolations.from`) with the shared 400
`Invalid request` problem body and 404. Its members and `application/problem+json` content type
match Spring's `ProblemDetail`.

**OpenAPI: the compiled document, with the generated schemas.** `micronaut-openapi` is an annotation
processor that writes the document and the Swagger UI pages at compile time (`openapi.properties`
holds its settings, including OpenAPI 3.1, which is off by default). The operations are right, but the
schemas it infers from the records are not: a set `status` or `dog` is described as
`"type": "null"` with a `$ref`, which nothing satisfies. So `openapi/OpenApiController` reads that
document, puts the definitions of the generated `petstore.schema.json` in place of the inferred ones (the input
definitions for request bodies),
and serves the result at `/openapi.json`, which Swagger UI loads. The processor can merge extra OpenAPI
files itself (`micronaut.openapi.additional.files`), but in 5.2.9 that merge drops two of the three
`if`/`then` rules of the `kind` oneof.

**Validation: Hibernate Validator directly.** Micronaut's own validation (`micronaut-validation`)
validates from introspection metadata, which means `@Introspected` on the type. The generated
records carry Jakarta annotations but not `@Introspected`, so `config/ValidationConfig` builds a
plain Jakarta `Validator` with Hibernate Validator and the controllers, gRPC services and GraphQL
data fetchers call it themselves, as the Spring sample's gRPC services do. Neither
`hibernate-validator` nor Jakarta EL is managed by the Micronaut platform, so `libs.versions.toml`
pins them.

**gRPC: `micronaut-grpc-server-runtime`.** It starts a gRPC server and binds every `BindableService`
bean. `PetGrpcService` and `OrderGrpcService` extend the generated `ImplBase` classes and are
`@Singleton`s, so there is nothing else to register. Reflection is one more `BindableService` bean
(`grpc/GrpcReflection`, `ProtoReflectionServiceV1` from `grpc-services`). The Micronaut platform
manages grpc-java 1.82, recordbuf-grpc builds against 1.84, and Gradle would mix the two, so
`build.gradle.kts` imports the `grpc-bom` at the version in the catalog.

**GraphQL: a `GraphQL` bean.** `micronaut-graphql` serves whichever `GraphQL` bean the app defines.
`graphql/GraphQlConfig` builds it: it parses the runtime's scalar and federation files by URL
(`RecordbufGraphQl.scalarsSchemaUrl()`, `federationSchemaUrl()`), the generated `petstore.graphqls`
(the recordbuf plugin puts it in the jar's resources) and the hand-written root file, applies
`RecordbufGraphQl.configure` with `PetstoreGraphQlWiring` plus the root data fetchers, and builds the
schema with `RecordbufGraphQl.federated`. `configure` also gives each view interface the records
implement (`PetIdView`, `PetDataView`, ...) a type resolver that maps a record to its object type by
class. Unlike Spring, which scans `graphql/**`, there is no
scan: the two files are named in `schemaFiles()`. Error classification is a
`DataFetcherExceptionHandler` set on the `GraphQL` builder (`graphql/GraphQlErrors`).

**DataLoaders: a prototype registry.** `micronaut-graphql` asks for a `DataLoaderRegistry` bean for
every request, so the one in `GraphQlConfig` is `@Prototype`: each request, and each subscription,
gets fresh loaders. The edge and entity helpers look a loader up under `Class#getName()`, so the
registry registers one mapped batch loader for `Pet` and one for `Order` under those names. They are
keyed by the entity's id view (`PetId`, `OrderId`), which the generated wiring passes through
`toKey()` first.

**Subscriptions: graphql-ws.** `application.properties` turns on `graphql.graphql-ws` and moves its
path from the default `/graphql-ws` to `/graphql`, so subscriptions use the same URL as queries.
`watchOrder` returns a Reactor `Flux` over `OrderService.watch`, which completes on
`ORDER_STATUS_DELIVERED`. See below for what the sample adds to make a cancel release the watcher.

## Things to know

- **graphql-ws in `micronaut-graphql` 5.1.0 does not cancel a subscription when the WebSocket
  closes** (nor when the client sends `complete`) until the stream emits again, so the order
  watcher stays registered for as long as the order stays quiet. It also keys active subscriptions
  by the message id alone, not per connection, so a leaked subscription `1` turns the next
  connection's `1` away with close code 4409. `graphql/CancellingGraphQlInvocation` works around it:
  it wraps `GraphQLInvocation`, ends every subscription's event stream when the
  `WebSocketSessionClosedEvent` for its WebSocket arrives, and so cancels the app's publisher. It
  finds the session's request in the `httpRequest` session attribute, which is the handler's own
  bookkeeping, so it can break on a Micronaut upgrade; `GraphQlSubscriptionWatcherTest` would
  show it.
- Micronaut builds its Jackson mapper with `ACCEPT_SINGLE_VALUE_AS_ARRAY` and
  `UNWRAP_SINGLE_VALUE_ARRAYS` on and `FAIL_ON_UNKNOWN_PROPERTIES` off. The records keep unknown
  properties, as the scenario suite checks; the array settings are Micronaut's defaults and make
  its JSON a little more lenient than Spring's.
- Micronaut runs the HTTP endpoints on the event loop. The sample's services are in-memory, so
  nothing blocks; a service that blocks needs `@ExecuteOn(TaskExecutors.BLOCKING)`.
- `@MicronautTest` starts one application per test class, so the eight scenario bindings start it
  eight times.

## Native

The app also builds as a GraalVM native executable (GraalVM for JDK 25) and passes the same scenario
suite as a launched process. Neither `check` nor `build` needs GraalVM. `GRAALVM_HOME` names the JDK
that builds the image (`graalvmNative.toolchainDetection` is off), so Gradle can keep running on any JDK:

```bash
export GRAALVM_HOME=/path/to/graalvm-for-jdk-25
./gradlew nativeCompile          # build/native/nativeCompile/petstore-micronaut
./gradlew nativeScenarioTest     # builds it, launches it, runs the scenarios, stops it
```

`nativeScenarioTest` (group `verification`) starts the executable on free HTTP and gRPC ports, waits
until it answers on `/pets`, and runs only the `scenarios/External*ScenariosIT` classes against it.
Each one binds a scenario class through `ExternalTarget.fromSystemProperties`, with the addresses the
task passes as `petstore.http.url`, `petstore.grpc.host`, `petstore.grpc.port` and
`petstore.subscriptions=graphql-ws`. The executable is stopped afterwards, also when a test fails; its
output is in `build/native-scenarios/app.log`. The JVM `test` task leaves the `External*` classes out.

The native image needs reflection metadata for classes that are only reached by name. Where each
piece lives follows who owns the class:

| Metadata | Where | What it is for |
|---|---|---|
| The 19 Jackson serializer, deserializer and key classes that generated records name in `@JsonSerialize`/`@JsonDeserialize` (`FormatSerializer`, `JsonBytes.B64Serializer`, `JavaTimeTemporal.*`, ...): their no-argument constructors | `recordbuf-json` jar, `META-INF/native-image/io.github.bijnagte.recordbuf/recordbuf-json/reachability-metadata.json` | Jackson creates them by reflection. Without the entry, serializing a record fails with "has no default (no arg) constructor". |
| The generated records (and the nested record of a map field, and the value records of oneof cases): constructors, methods and fields. The Avro wrappers (`OrderEventAvro`, `OrderAvro`, `RecordbufUnknownField`, ...): constructors | Written by the generator (`nativeImage = true` in `build.gradle.kts`) to `META-INF/native-image/recordbuf-generated/**` in the generated resources, which the recordbuf plugin puts in the jar | Jackson reads the record components, annotations and creators of every record, and the sample's Hibernate Validator reads its fields. Avro's `SpecificData` finds a wrapper by name and instantiates it: without the entry `AvroEventLog` decodes a `GenericData.Record` and the cast to the wrapper fails. The same generated `native-image.properties` initializes the Avro package at run time. See [Native image](https://bijnagte.github.io/recordbuf/reference/native-image/). |
| The `io.micronaut.configuration.graphql.ws` message classes | This sample, `src/main/resources/META-INF/native-image/io.github.bijnagte.petstore/petstore-micronaut/reachability-metadata.json` | `micronaut-graphql` 5.1.0 reads and writes graphql-ws messages with Jackson and ships metadata only for its HTTP bodies. Without them the `connection_init` message cannot be read and no `connection_ack` is sent. |
| The resources `META-INF/swagger/**` and `jsonschema/**` | The same file | `OpenApiController` reads the compiled document and the generated schema, and Swagger UI is served from there. |
| The graphql-java message bundles (`i18n.Execution`, `General`, `Parsing`, `Scalars`, `Validation`) | `recordbuf-graphql` jar, `META-INF/native-image/io.github.bijnagte.recordbuf/recordbuf-graphql/reachability-metadata.json` | graphql-java looks them up when it reports an input error (the `@oneOf` scenario). |
| `config/ValidationConfig` builds the validator with Hibernate Validator's reflection accessors and a direct access context when it runs as a native image | The sample's code | Hibernate Validator 9's default accessors define classes at runtime, which a native image cannot do, and its lookup-based access calls a caller-sensitive JDK method reflectively. The JVM run keeps the default accessors. |

Nothing else was needed: the gRPC marshallers, the embedded descriptors, the Avro schemas and the
GraphQL wiring run as they are. The framework-specific entries were added one failure at a time and
pruned afterwards. Removing one `recordbuf-json` entry makes the native scenarios fail, which is how the native run catches a
runtime change that breaks reflection.

## Using recordbuf with Micronaut in your own project

This build is the template; see the [Spring sample](../petstore/README.md#using-recordbuf-in-your-own-project)
for the two differences (depend on the released `io.github.bijnagte.recordbuf` artifacts and plugin
instead of including this repository, and let the plugin resolve the released generator). Versions: Micronaut platform 5.2.9, Micronaut Gradle plugin 5.1.0,
Gradle 9.9.1; the Micronaut platform BOM is applied by the plugin (`micronaut { version = ... }`).
