# Pet store sample: Quarkus

The pet store on [Quarkus](https://quarkus.io/) 4, over REST, gRPC and GraphQL, with the Avro event
log. Its `.proto` has the same message shapes as the one the [Spring sample](../petstore/README.md)
uses (a copy that adds the recordbuf annotation options SmallRye needs, see [Annotating the
proto](#annotating-the-proto-for-smallrye)), and the records that recordbuf generates from it are the
domain model, with no DTOs and no mappers. This sample shows what Quarkus's own pieces (REST with Jackson,
`quarkus-grpc`, SmallRye GraphQL, Hibernate Validator) need to take the code recordbuf generates, and
where they cannot: SmallRye GraphQL is code-first, so it reads the generated records instead of the
generated schema, and that is where the [gaps](#gaps-smallrye-graphql-and-the-generated-records) are.

```mermaid
flowchart TB
  proto["petstore.proto<br/>(this sample's copy, with SmallRye annotations)"] -->|"recordbuf Maven plugin<br/>(no graphql)"| rec["Records, Avro wrappers, gRPC stubs"]
  rec --> svc["PetService / OrderService"]
  svc --> rest["REST resources<br/>(Jackson 3 + RecordbufJsonModule, @Valid)"]
  svc --> grpc["gRPC services, bound to Quarkus<br/>as @GrpcService beans (Vert.x gRPC server)"]
  svc --> gql["@GraphQLApi classes<br/>(SmallRye, code-first)"]
  rec -.->|"read as annotated types"| gql
  gql --> http["POST /graphql"]
  gql --> ws["graphql-ws on /graphql<br/>(watchOrder subscription)"]
  proto -->|"jsonSchema"| schema["petstore.schema.json"]
  schema --> openapi["OpenAPI document (/q/openapi, Swagger UI)"]
  rest -->|"SmallRye OpenAPI, at build time"| openapi
  svc -->|"order placed"| log["Avro event log"]
  log --> events["GET /events"]
  grpc --> watch["WatchOrder (server streaming)"]
```

## What it demonstrates

| Feature | Where to look |
|---|---|
| Records generated from one schema, with no GraphQL schema (the sample is code-first) | `src/main/recordbuf-proto/petstore/v1/petstore.proto` (a copy of the shared `samples/proto/petstore/v1/petstore.proto`, with annotations), the recordbuf plugin's `configuration` in `pom.xml`, which leaves `graphql` off |
| recordbuf's annotation options (`java_annotation`, `oneof_java_annotation`, `field_java_annotation`) configuring SmallRye from the proto: the `PetDataKind` union, the federation `@Key` and `@Query` on the view fields | the options in `src/main/recordbuf-proto/.../petstore.proto`, [Annotating the proto](#annotating-the-proto-for-smallrye) |
| A guard that the annotated copy keeps the shared proto's shapes | `PetStoreProtoShapeTest`, the `exec-maven-plugin` executions that run protoc in `pom.xml` |
| REST with the records as bodies, through Jackson (Jackson 3, as Quarkus 4 uses) | `rest/`, `config/JsonConfig` |
| The shared `Invalid request` problem body, including Jackson binding failures through `JsonViolations` | `rest/RestExceptionHandler` |
| An OpenAPI document whose schemas are the generated JSON Schema | `openapi/RecordbufSchemaFilter`, `<jsonSchema>` in `pom.xml`, `OpenApiScenarios` |
| Validation: `@Valid` on REST bodies, a validator with its own message interpolator on gRPC | `rest/PetResource`, `config/ValidationConfig`, `grpc/GrpcCalls` |
| gRPC stubs generated from the proto's `service`s, served by Quarkus's gRPC server | `grpc/PetGrpcService`, `grpc/OrderGrpcService` |
| gRPC server reflection, so grpcurl works | `quarkus.grpc.server.enable-reflection-service` in `application.properties`, `grpc/GrpcReflectionTest` |
| Server streaming, with the current status first | `WatchOrder` in `grpc/OrderGrpcService`, `domain/OrderService.watch` |
| Code-first GraphQL over the generated records: queries, `deletePet`, `Pet`'s flat fields and its view interfaces (`PetIdView`, `PetDataView`, `PetMetadataView`), `Pet.kind` as the `PetDataKind` union through `@Source Pet`, the `Order.pets` edge through `@Source Order`, with a partial result and an error for a deleted pet | `graphql/PetGraphQlApi`, `graphql/OrderGraphQlApi` |
| GraphQL mutations over the generated records: `createPet` takes a `PetData`, `updatePet` an `UpdatePetRequest`, `placeOrder` and `advanceOrder` a `PlaceOrderRequest` and an `AdvanceOrderRequest`, as input types with no DTOs, through the records' public `fromJson` creator | `graphql/PetGraphQlApi`, `graphql/OrderGraphQlApi`, [Input types](#input-types-the-public-creator) |
| Apollo Federation: `_entities` for `Pet` and `Order`, and `@key` in the subgraph SDL | `@Key` from the proto, the `@Resolver` methods in `graphql/PetGraphQlApi` and `graphql/OrderGraphQlApi`, `quarkus.smallrye-graphql.federation.enabled` |
| Subscriptions over graphql-ws, and the watcher released on cancel | `OrderGraphQlApi.watchOrder`, `graphql/QuarkusGraphQlTest` (the cancel) |
| Error classification (`NOT_FOUND`, `BAD_REQUEST`) | `graphql/ClassificationExtension` |
| Avro bridge | `domain/AvroEventLog` stores each order event as Avro bytes |
| The shared black-box scenario suite, every transport, with the gaps disabled by name | `../scenarios`, bound by `scenarios/Quarkus*ScenariosTest` |

## Run it

The sample is a standalone Maven build (with its own Maven Wrapper) that applies the recordbuf Maven
plugin. It resolves the plugin and the recordbuf libraries from your local Maven repository at this
repository's version, so it always builds against the current generator and runtime. The repository's
Gradle build installs them there, so the first build goes through the repository root (it installs the
plugin and the libraries, then builds the sample), or you install them yourself:

```bash
# From the repository root (JDK 25): install the in-repo generator, plugin and libraries.
./gradlew mavenPluginBuild
```

Then run it from this directory (JDK 25). `-Drecordbuf.version=x.y.z` builds against a released recordbuf
from Maven Central instead:

```bash
./mvnw quarkus:dev
```

REST, GraphQL and gRPC are all on port 8080: Quarkus 4 serves gRPC on the HTTP server's port. The app
starts with three pets. The requests are the ones in the [Spring sample's
README](../petstore/README.md#run-it), except for subscriptions, which are graphql-ws on a
WebSocket, not server-sent events, and for the `kind` input of `createPet` and `updatePet` (flat here; see
the gaps):

```bash
curl localhost:8080/pets
curl localhost:8080/events        # the order event, decoded from Avro
curl 'localhost:8080/q/openapi?format=json'   # Swagger UI is at /q/swagger-ui
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ pets { name priceCents tags } }"}'
curl localhost:8080/graphql/schema.graphql    # the schema SmallRye built from the records
grpcurl -plaintext localhost:8080 list
websocat -E --protocol graphql-transport-ws ws://localhost:8080/graphql   # then send:
#   {"type":"connection_init"}
#   {"id":"1","type":"subscribe","payload":{"query":"subscription { watchOrder(orderId: \"<an order id>\") { status } }"}}
```

Tests: `./mvnw verify` (this also checks formatting with Spotless; `./mvnw spotless:apply` fixes it).
Most tests are the shared scenario suite in [`../scenarios`](../scenarios/README.md):
`pom.xml` adds its four source directories to the test sources (build-helper), and the `scenarios/Quarkus*ScenariosTest`
classes are `@QuarkusTest`s that bind each scenario class to the app (`quarkus.http.test-port=0` picks a
random port; gRPC is on the same one). `@QuarkusTest` starts the application once for the whole run, not
once per class. A scenario SmallRye or Quarkus cannot run is overridden and `@Disabled` with a reason
that names its entry in [`docs/known-findings.md`](../../docs/known-findings.md) (`scenarios/QuarkusGaps`),
so the build reports it as skipped. The scenarios create their data through the target's
`PetStoreFixtures`, and `QuarkusTarget` gives them the REST ones, so a scenario whose subject is a
query, federation or a subscription runs here even though SmallRye's `createPet` cannot take the `@oneOf`
`kind` that creates a pet in the other samples. The tests that stay in this sample cover what the suite does not:
`PetStoreProtoShapeTest` (the shape guard), `grpc/GrpcReflectionTest` and `graphql/QuarkusGraphQlTest`
(every case of the `kind` union, the queries without `kind`, the view interfaces, `createPet` and `updatePet`
with the flat oneof input, `placeOrder` with `PetIdInput`s, the malformed id, the `Order.pets` edge over
several orders, and the watcher count after a cancel).

## How Quarkus wires recordbuf

**Quarkus 4, because of Jackson.** recordbuf's JSON support is built on Jackson 3 (`tools.jackson`).
Quarkus 3 is on Jackson 2, which cannot register a Jackson 3 module, so this sample uses Quarkus 4.0.1
(the platform BOM and the Maven plugin share the version), whose `quarkus-jackson` is Jackson 3. It
runs on Maven 3.9 (through the wrapper) and Java 25 unchanged.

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

**OpenAPI: a build-time `OASFilter`.** `quarkus-smallrye-openapi` describes the resources and infers
schemas from the records, which lose the required fields and constraints of `Pet` and `Order` (they sit
in the flattened views) and the rules of the `kind` oneof. `openapi/RecordbufSchemaFilter` puts the
definitions of the generated `petstore.schema.json` in their place, the input definitions for request
bodies. It runs while Quarkus builds the
app, so the native executable needs nothing extra. SmallRye does not read RESTEasy's
`@ResponseStatus`, so the two creates declare their 201 again with `@APIResponseSchema`, which takes its
media type from the class's `@Produces`.

**Validation: `quarkus-hibernate-validator`, and a plain validator for gRPC.** The REST resources put
`@Valid` on the body, and Quarkus validates the generated records against the Jakarta annotations
recordbuf put on them. A gRPC service method is an override of the generated base class, and Bean
Validation does not allow an override to add parameter constraints, so the gRPC services call a
`Validator` themselves. It is not the one Quarkus injects: Quarkus's picks the message language
through a resolver that SmallRye GraphQL registers, which throws a `NullPointerException` on an
event-loop thread that has served a GraphQL subscription (the subscription's context is still on the
thread, with no data-fetching environment in it), and gRPC calls run on those threads.
`config/ValidationConfig` takes Quarkus's `ValidatorFactory` and opens a validator from it with a
message interpolator of its own (`ParameterMessageInterpolator`, which resolves no language). It has to
be Quarkus's factory: a native executable has no standard Hibernate Validator provider to build one
with (see [Native](#native)).

**gRPC: `quarkus-grpc`.** Quarkus 4 serves gRPC with Vert.x's gRPC server, on the HTTP port, and serves
the beans that carry `@GrpcService` and implement `BindableService`. `PetGrpcService` and
`OrderGrpcService` extend the generated `ImplBase` classes as in the other samples and carry
`@GrpcService`: nothing else is needed. (Vert.x's bridge casts every marshaller to `PrototypeMarshaller`;
`RecordbufGrpc`'s marshallers implement it, so the server starts. Before they did, this sample rebuilt
each service definition with wrapped marshallers.)

Both services run on the event loop (neither `@Blocking`): the services are in-memory and nothing blocks.
A service that does needs `@Blocking`. Reflection is one property,
`quarkus.grpc.server.enable-reflection-service=true`, and it reads the descriptors the generated stubs
embed. The Quarkus platform manages grpc-java 1.81 and recordbuf-grpc builds against 1.84, so `pom.xml`
imports the `grpc-bom` before the Quarkus BOM (the first import wins) and Maven takes 1.84.1 for every `io.grpc` artifact. protobuf-java is aligned the same way, by
the direct dependency.

**GraphQL: SmallRye, code-first.** `quarkus-smallrye-graphql` builds the schema from `@GraphQLApi` classes
and the types they use, so this sample has no `.graphqls` file, no `graphql = true`, no `recordbuf-graphql`
module and none of the generated wiring: the records are GraphQL types, annotated from the proto (see
the next section), which is what a Quarkus adopter writes. `graphql/PetGraphQlApi` and
`graphql/OrderGraphQlApi` return the generated records directly. `Pet` flattens its views (`PetId`,
`PetData`, `PetMetadata`), and SmallRye exposes a method as a field only when it is a getter or carries
`@Query`, so the proto puts `@Query` on every view field: recordbuf copies it onto the view interface's
method and onto `Pet`'s flat accessor, and `Pet` gets `id`, `name`, `addedAt` and the rest. Each view
interface the record implements becomes a GraphQL interface (`type Pet implements PetDataView & PetIdView &
PetMetadataView`). `Pet.kind` is a method on `@Source Pet` that returns the oneof, which the `@Union` on its
sealed interface turns into the `PetDataKind` union. The
`Order.pets` edge is a method on `@Source Order`, called once per order. A pet that was deleted
is `null` in the list with one error naming its id, as in the other samples: the method throws a
`GraphQLException` that carries the pets it found as partial results, and SmallRye returns them next to the
error. (The batched form, `@Source List<Order>`, cannot do that: an exception there fails every order's
list, and a `null` element has no error, so this sample gives up the batching, which costs nothing on an
in-memory store.) `watchOrder` returns a Mutiny `Multi` over `OrderService.watch`
and completes on `ORDER_STATUS_DELIVERED`; SmallRye serves it over graphql-ws on `/graphql` (the same path
as queries) and cancels the `Multi` when the socket closes, which releases the watcher.

**Error classification.** SmallRye reports every data-fetching error as `classification:
DataFetchingException` and hides the message of a runtime exception. `graphql/ClassificationExtension` is
an `ErrorExtensionProvider` (found by `ServiceLoader`, listed in `META-INF/services`) that sets
`extensions.classification` to `NOT_FOUND` or `BAD_REQUEST`, and `application.properties` lists the
exceptions whose messages SmallRye may show.

## Native

The app also builds as a GraalVM native executable (GraalVM for JDK 25) and passes the same scenario
suite as a launched process, with the same scenarios disabled as in the JVM run. Neither `check` nor
`build` needs GraalVM. `GRAALVM_HOME` names the JDK that builds the image (a local build, not a container
build), so Maven can keep running on any JDK:

```bash
export GRAALVM_HOME=/path/to/graalvm-for-jdk-25
./mvnw verify -Pnative     # builds target/petstore-quarkus-<version>-runner, launches it, runs the scenarios, stops it
```

The `native` profile turns `quarkus.native.enabled` on for the build it is part of (a plain `verify` still
packages the JVM app), and runs only the `scenarios/External*ScenariosIT` classes, under failsafe. The test
`NativeAppSessionListener`, a JUnit Platform launcher session listener that only acts when the profile sets
`petstore.native.executable`, starts the executable on a free port (HTTP, GraphQL and gRPC share it), waits
until it answers on `/pets`, and sets the addresses the scenarios read: `petstore.http.url`,
`petstore.grpc.host`, `petstore.grpc.port` (the same port) and `petstore.subscriptions=graphql-ws`. Each
`External*ScenariosIT` binds a scenario class through `ExternalTarget.fromSystemProperties`. The executable
is stopped when the test session ends, also when a test fails; its output is in
`target/native-scenarios/app.log`. The ordinary `test` run leaves the `External*` classes out. (The
listener is a launcher of its own rather than `@QuarkusIntegrationTest`, so this sample and the Micronaut one
keep one contract: the shared scenario classes, bound through `ExternalTarget`.)

Quarkus registers most of what a native image needs for reflection itself: the record types that REST and
GraphQL serve, their Jackson serializers and the validation metadata. What the sample adds:

| Metadata | Where | What it is for |
|---|---|---|
| `--initialize-at-run-time=petstore.v1`: the generated Avro wrappers (`OrderEventAvro`, `OrderAvro`, ...) | Written by the generator (`<nativeImage>true</nativeImage>` in `pom.xml`) to `META-INF/native-image/recordbuf-generated/**` in the generated resources, as `native-image.properties`; the recordbuf plugin puts them in the jar's resources | Each wrapper builds an Avro `BinaryMessageDecoder`, and with it a `SpecificDatumReader`, in its static initializer. GraalVM runs that initializer while it builds the image, and the reader holds a build-time thread, so the build fails with "Type is not available in this platform: NativeImageForkJoinWorkerThread". |
| The generated records and the Avro wrappers that `AvroEventLog` decodes: constructors (and, for the records, methods and fields) | The same generated resources directory, as `reachability-metadata.json` | Avro's `SpecificData` finds the wrapper by name and instantiates it. Without the entry it decodes a `GenericData.Record` and the cast to the wrapper fails. Quarkus registers the records itself; the generated entries are redundant for them. See [Native image](https://bijnagte.github.io/recordbuf/reference/native-image/). |
| `config/ValidationConfig` opens the gRPC validator from Quarkus's `ValidatorFactory` | The sample's code | `Validation.byProvider(HibernateValidator.class)` fails at startup in a native executable: the provider has no reachable constructor, and registering it pulls in the standard provider's constraint set, which does not link. |

Nothing else was needed: no hand-written metadata at all, not `recordbuf-json`'s serializer entries (Quarkus
finds the serializers the records name in their annotations; the entries matter to Micronaut), not the
graphql-java message bundles, and not the gRPC marshallers, the embedded descriptors or the Avro schemas.
The native image is about 69 MiB, takes about 35 seconds to build and starts in about 0.03 s.

## Annotating the proto for SmallRye

SmallRye builds its schema from annotations on the Java types, and the types are generated, so the
annotations have to come from the `.proto`. recordbuf's
[annotation options](https://bijnagte.github.io/recordbuf/reference/options/#adding-your-own-annotations)
write them. They are on this sample's own copy of the pet store proto,
`src/main/recordbuf-proto/petstore/v1/petstore.proto`, because the other samples share
`samples/proto/petstore/v1/petstore.proto` and get their GraphQL from the generated schema, where
SmallRye annotations would be dead weight on their records.

| Option, on | Value | Generated annotation | What it does for SmallRye |
|---|---|---|---|
| `oneof_java_annotation`, `PetData.kind` | `{type: "io.smallrye.graphql.api.Union"}` | `@Union` | The sealed interface `PetData.Kind` becomes a GraphQL union over `Dog`, `Cat` and `Bird` |
| `oneof_java_annotation`, `PetData.kind` | `{type: "org.eclipse.microprofile.graphql.Name" element {string: "PetDataKind"}}` | `@Name("PetDataKind")` | SmallRye names the union after the interface (`Kind`; `@Union`'s value does not change that), and the other samples' schema calls it `PetDataKind` |
| `field_java_annotation`, every field of a view (`PetId`, `PetData`, `PetMetadata`, `OrderId`, `OrderData`, `OrderMetadata`) | `{type: "org.eclipse.microprofile.graphql.Query"}` | `@Query` on the view's record accessor, the view interface's method and every flat accessor of a record that flattens the view | SmallRye makes a field of a getter or a `@Query` method only, and a record's accessors are neither, so without it `Pet` and `Order` would have none of their flattened fields. The interface methods need it too: SmallRye drops an interface with no fields |
| `java_annotation`, `Pet` and `Order` | `{type: "io.smallrye.graphql.api.federation.Key" element {name: "fields" annotation {type: "io.smallrye.graphql.api.federation.FieldSet" element {string: "id"}}}}` | `@Key(fields = @FieldSet("id"))` | `@key(fields: "id")` in the subgraph SDL, and `_entities` and `_service` with `quarkus.smallrye-graphql.federation.enabled=true` and the `@Resolver` methods in the `@GraphQLApi` classes |

The union needs one more thing in the app: recordbuf marks the oneof's holder component `@JsonIgnore`,
which SmallRye honours, and the flat `kind()` accessor carries no `@Query`, so `Pet` has no `kind` field until
`PetGraphQlApi.kind(@Source Pet)` adds it back. The view components themselves (`petId`, `data`,
`metadata`) are `@JsonIgnore` too, so `Pet` has only its flat fields. The view records are object types
of their own as well (`type PetData implements PetDataView`), which nothing returns.

Two options were tried and left out. `carrier_java_annotation` with `org.eclipse.microprofile.graphql.Ignore`
would drop the carriers (`jsonExtras`, `unknownFields`, the oneof holder) from SmallRye's types, but the
output types already drop them through `@JsonIgnore`, and the input types never consult it (`@Ignore` cannot
target a constructor parameter, and SmallRye's creator-parameter path does not check it): the input types need
no option, see [Input types](#input-types-the-public-creator). `@Key` on `Pet` would be in the way of `Pet` as
an input type, because SmallRye applies a type's directives to its input type too, but no mutation takes the
entity: `createPet` takes the `PetData` view and `updatePet` an `UpdatePetRequest`.

## Input types: the public creator

SmallRye builds an input type from a creator: a public constructor or public static factory annotated
`@JsonCreator`, or a record's public canonical constructor, and every parameter of the creator becomes one
input field. It binds a request into the Java object with a plain Jackson mapper, so the creator must also
be what Jackson uses. Every generated record has such a creator, `fromJson`: public, static, annotated
`@JsonCreator`, and taking the proto fields, each oneof's discriminator and one parameter per oneof member,
and no carrier. (The unknown JSON properties are not a parameter: the `jsonExtras` component's
`@JsonAnySetter` collects them after the creator has run.) A record that flattens a view takes the view's
fields flat, as its JSON does. So `PetData`, `UpdatePetRequest`, `PlaceOrderRequest` and
`AdvanceOrderRequest` become `PetDataInput`, `UpdatePetRequestInput` (with a flat `id`),
`PlaceOrderRequestInput` (its pet ids a list of `PetIdInput`) and `AdvanceOrderRequestInput` with nothing added
to the proto, and the mutations take the records directly. Two things stay on the app:

- The mutations validate the record themselves (`graphql/GraphQlValidation`) and throw an
  `IllegalArgumentException`: the JSON read enforces only `not_null`, and a `ConstraintViolationException` from a
  data fetcher is rendered by SmallRye as its own `ValidationError`, where the other samples answer `BAD_REQUEST`
  (`ClassificationExtension` classifies the `IllegalArgumentException`).
- The oneof input is flat: `kind: String` and one field per member (`dog`, `cat`, `bird`), not a `@oneOf`
  `kind`. A client sets the member (`dog: {breed: "Beagle"}`). It is the [oneof
  gap](#gaps-smallrye-graphql-and-the-generated-records).

A `Map` input field (`placeOrder`'s `attributes`) needs SmallRye GraphQL 3.0.1 or later, which binds one on a
record. Quarkus 4.0.2 still manages 3.0.0.Beta9, so `pom.xml` imports the SmallRye GraphQL BOM ahead of the
Quarkus one; drop that import once the platform catches up.

**The shape guard.** The copy and the shared proto must have identical shapes: the black-box scenarios
send the same wire and JSON bytes to every sample. Each proto's header says so, and
`PetStoreProtoShapeTest` enforces it. `pom.xml` has two `exec-maven-plugin` executions run the protoc the recordbuf plugin resolved
(it publishes the path as the project property `recordbuf.protoc.executable`) to write a descriptor set for each proto (this sample's copy and the shared one), and the
test compares them with every option stripped: messages, fields (name, number, type, label, type name, JSON
name, oneof index), enums, services and methods. Adding or renumbering a field in one file and not the other
fails `./mvnw test` (so `verify`). Options are free to differ, which is what lets the copy
carry annotations.

**The build.** The recordbuf Maven plugin and the Quarkus plugin work together with no workaround: the
recordbuf plugin adds its generated sources to the compile source roots and its other outputs to the
resources itself, so `pom.xml` needs no build-helper for them. The proto sits in
`src/main/recordbuf-proto`, not `src/main/proto`, where Quarkus's own gRPC code generation scans, so only
recordbuf generates stubs; `protoSourceDirectories` in the plugin's `configuration` points the plugin at it.

## Gaps: SmallRye GraphQL and the generated records

SmallRye builds its schema from Java types, and the types here are generated, so a limit of SmallRye
that an annotation cannot work around cannot be worked around in the sample (and the sample does not
wrap the records in types of its own). The annotation options closed two of the first gaps (the `kind`
union and federation, above), the public creator closed a third (the request records as input types), and
views closed a fourth (`createPet` and `updatePet` take `PetData` and `UpdatePetRequest`, not the `@Key`
entity).
Each remaining gap is an entry in
[`docs/known-findings.md`](../../docs/known-findings.md), and each scenario it keeps from running is
`@Disabled` in the binding with the entry's heading:

| Gap | Effect | Scenarios disabled |
|---|---|---|
| [SmallRye GraphQL reads a oneof input flat](../../docs/known-findings.md#smallrye-graphql-reads-a-oneof-input-flat) | `createPet` and `updatePet` take `kind: String`, `dog`, `cat` and `bird`, not a `@oneOf` `kind`, and a binding failure (two members, a malformed id) is an opaque `ValidationError` with no input path | the four `GraphQlMutationScenarios` that send `kind` as an object (`createPet…`, `updatePet…`, the malformed id and the two kinds) |
| [Quarkus's gRPC server fails an undecodable request with INTERNAL](../../docs/known-findings.md#quarkuss-grpc-server-fails-an-undecodable-request-with-internal) | the call fails with `INTERNAL`, not `UNKNOWN` | the two `GrpcScenarios` that send an unparseable id |

What does pass: REST and the Avro events in full (including the rejected `placeOrder` over GraphQL),
gRPC (but for the two decode-status scenarios), and from GraphQL the queries (with `kind` and its
fragments), federation, `deletePet`, `advanceOrder`, the `not_empty` violation of `placeOrder` and the
`watchOrder` subscription, all with their data created over REST. `graphql/QuarkusGraphQlTest` covers the rest of what SmallRye serves: every case of
the `kind` union, `pets` and `pet(id)` without `kind`, the view interfaces, `createPet` and `updatePet` with the
flat oneof, `placeOrder` with `PetIdInput`s, the bad-id error, the `Order.pets` edge over several orders and the
watcher released on cancel.

## Things to know

- **The schema is SmallRye's, not the generated one.** `curl localhost:8080/graphql/schema.graphql` shows
  it. Differences a client may notice: the `kind` input is flat;
  the view records are object types nothing returns (`PetData`, `PetId`, ...); ids are `String` (not `ID`) on output; `priceCents` is a
  `BigInteger` scalar, not `Long` (it is still a JSON number); a `map<string, string>` is a list of
  `Entry_String_String { key value }` (the same selection the other samples use, with an optional `key`
  filter argument); list items are nullable. `id` arguments are `ID` in the schema but `String` in the
  Java methods, because SmallRye 3.0.0.Beta9 rejects an `ID` it must coerce into a `UUID`.
- The GraphQL UI and the schema endpoint are SmallRye's defaults; the UI is only in dev mode.
- REST resource methods run on worker threads (Quarkus's default for methods that return plain values),
  gRPC services on the event loop.

## Using recordbuf with Quarkus in your own project

This build is the template; see the [Spring sample](../petstore/README.md#using-recordbuf-in-your-own-project)
for the two differences (depend on the released `io.github.bijnagte.recordbuf` artifacts and plugin
instead of including this repository, and let the plugin resolve the released generator). Versions: Quarkus 4.0.1 (platform BOM and Maven plugin).
Keep the proto outside `src/main/proto` and annotate the services that extend the generated `ImplBase` classes with `@GrpcService`.
The annotated copy of the proto and the shape guard are for a project that shares a proto between
frameworks; a project with one proto just annotates it.
