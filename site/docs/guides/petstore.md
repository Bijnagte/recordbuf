---
icon: material/paw
---
#:material-paw: Pet store samples

There are four pet store samples, one per framework: [Spring Boot]({{ repo_url }}/tree/main/samples/petstore), [Netflix DGS]({{ repo_url }}/tree/main/samples/petstore-dgs), [Micronaut]({{ repo_url }}/tree/main/samples/petstore-micronaut) and [Quarkus]({{ repo_url }}/tree/main/samples/petstore-quarkus). Each serves **one set of generated records** with no DTOs and no mappers between the transports, and they all serve the same contract from the same `.proto`. The Spring sample is the reference: it serves REST, gRPC, GraphQL and Avro, and has a schema-evolution test. The others show what each framework needs to take the records and the GraphQL wiring recordbuf generates.

## Which sample differs how

| | Spring Boot | Netflix DGS | Micronaut | Quarkus |
|---|---|---|---|---|
| Transports served | REST, gRPC, GraphQL | GraphQL only | REST, gRPC, GraphQL | REST, gRPC, GraphQL |
| GraphQL path | Generated schema and wiring | Generated schema and wiring | Generated schema and wiring | SmallRye, code-first: the records are the GraphQL types, annotated from an annotated copy of the proto |
| Subscriptions transport | Server-sent events | Server-sent events | graphql-ws on a WebSocket | graphql-ws on a WebSocket |
| Native image | No | No | Yes (`./gradlew nativeScenarioTest`) | Yes (`./mvnw verify -Pnative`) |
| Notable glue | Spring for GraphQL builder customizer; gRPC services extend the generated base classes | A `DgsFederationResolver` over recordbuf's entity helpers; DataLoaders named after the record classes | Jackson databind, not Micronaut Serde; a `GraphQL` bean; Hibernate Validator used directly | A `JsonMapperBuilderCustomizer`; `@GrpcService` on the generated base classes; `@Query` on the view fields through `field_java_annotation`; the `kind` oneof input is flat, not `@oneOf` |

The GraphQL schema and wiring come from the `graphql=on` [plugin parameter](../reference/graphql.md) in every sample except Quarkus, which does not use them. The Micronaut and Quarkus samples need a framework release that runs on Jackson 3, because recordbuf's JSON support is a Jackson 3 module.

##:simple-springboot: Spring Boot sample

The Spring Boot application serves **one set of generated records** over REST, gRPC, GraphQL and Avro. There are no DTOs and no mappers between the transports.

```mermaid
{{ flow_style }}
flowchart TB
  proto(["petstore.proto"]) -->|"protoc + recordbuf"| rec["Records, Avro wrappers, gRPC stubs"]
  rec --> svc["PetService / OrderService"]
  svc --> rest["REST controllers (Jackson JSON)"]
  svc --> grpc["gRPC services (protobuf wire)"]
  svc --> gql["GraphQL controllers (/graphql)"]
  proto -->|"graphql=on parameter"| sdl["petstore.graphqls + PetstoreGraphQlWiring"]
  sdl --> gql
  svc -->|"order placed"| log["Avro event log"]
  log --> events["GET /events"]

  class proto hub
  class rec java
  class svc plain
  class rest,events json
  class grpc grpc
  class gql,sdl gql
  class log avro
{{ flow_classes }}
```

## Run it

The sample is a standalone Gradle build that includes the recordbuf repository, so it always builds against the current generator and runtime. It needs a JDK 25.

```bash
git clone {{ repo_url }}.git
cd recordbuf/samples/petstore
./gradlew bootRun
```

REST and GraphQL listen on port 8080 and gRPC on 9090. The app starts with three pets.

```bash
curl localhost:8080/pets
curl -X POST localhost:8080/pets -H 'content-type: application/json' \
  -d '{"name":"Polly","bird":{"species":"Parrot","canTalk":true},"priceCents":4000}'
curl localhost:8080/graphql -H 'content-type: application/json' \
  -d '{"query":"{ pets { name priceCents kind { __typename ... on Dog { breed } } } }"}'
```

!!! note "The sample builds recordbuf from source"
    Inside this repository the sample applies the recordbuf Gradle plugin from the repository's `gradle-plugin/` build, and substitutes the generator and the libraries with the repository's own projects, so it always runs the current code. In your own project apply the released plugin and depend on the released libraries, as shown in [Build setup](../setup/index.md).

## The shape: views

The proto splits a pet into three views: `PetId` (what identifies it), `PetData` (what a client says about it) and `PetMetadata` (what the server records), which `Pet` flattens. `Order` is built the same way from `OrderId`, `OrderData` and `OrderMetadata`. [Views and composition](../features/views.md) walks through the generated code; in this sample:

- `CreatePet` takes a `PetData`, so a client never sends an id or a timestamp. `UpdatePet` takes an `UpdatePetRequest`, which flattens `PetId` and `PetData`.
- `AdvanceOrder` takes an `AdvanceOrderRequest`, which flattens `OrderId` and the `OrderStatusChange` view. Over REST, `POST /orders/{id}/status` takes only the `OrderStatusChange` (`{"status": ...}`) and builds the request with the id from the path.
- Every request, event and ref that names a pet or an order carries the id view: `GetPetRequest`, `AdvanceOrderRequest`, `OrderStatusUpdate`, and `OrderData.pet_ids` as a `repeated PetId`. The repositories, the services and the GraphQL batch loaders are keyed by it.

## A tour by transport

| You want to see | Look at |
|---|---|
| Records generated from one schema | `samples/proto/petstore/v1/petstore.proto` (shared by every pet store sample) |
| Views: `Pet` composed of `PetId`, `PetData` and `PetMetadata`, with flat accessors and view interfaces | the `Views` part of the proto, `domain/PetRepository` (lookups take a `PetIdView`), and `SchemaShapeTest` |
| A sealed oneof (`PetData.Kind`: dog, cat or bird), flat on `Pet` | `PetData` in the proto, and `SchemaShapeTest` |
| `Timestamp` as `java.time.Instant`, repeated and map fields | `PetMetadata.added_at`, `PetData.tags`, `OrderData.attributes` |
| Your own interface on a record (`java_interface`) | `Pet` implements `domain/Priced` |
| **REST** with the records as request and response bodies | `rest/` |
| An **OpenAPI** document and Swagger UI (springdoc), with the generated [JSON Schema](../reference/json-schema.md) as its component schemas, the input definitions for request bodies | `jsonSchema = true` in `build.gradle.kts`, `openapi/OpenApiConfig`; served at `/v3/api-docs` and `/swagger-ui.html`. Micronaut and Quarkus do the same with their own OpenAPI libraries |
| **gRPC** stubs generated from the proto's services, with the records as the messages | `grpc/` extends the generated `PetServiceGrpc` and `OrderServiceGrpc`; `WatchOrder` for server streaming; reflection for grpcurl |
| **GraphQL** schema and wiring generated from the same proto | `graphql = true` in the `recordbuf` block of `build.gradle.kts`, `graphql/` |
| A graph edge from a relationship (`Order.pets`), keyed by the `PetId` id view | `(recordbuf.ref)` on `OrderData.pet_ids` |
| Apollo Federation entities keyed by an id view | `(recordbuf.entity) = {key: "pet_id"}` in the proto |
| Validation constraints on every transport | `(recordbuf.constraints)` in the proto, `rest/RestExceptionHandler`, `grpc/PetGrpcService` |
| The **Avro** bridge | `domain/AvroEventLog` stores each order event as Avro bytes, through the generated `OrderEventAvro` wrapper |
| **Schema evolution** without lockstep upgrades | `evolution/UnknownFieldsTest` |

recordbuf generates the [gRPC stubs](../reference/grpc.md) from the proto's `service`s. The sample's gRPC services extend the generated server base classes, its client calls the generated stubs, and `grpc/GrpcCalls` holds the app's own error policy.

The sample's own [README]({{ repo_url }}/blob/main/samples/petstore/README{{ ".md" }}) goes deeper on how the gRPC side, the GraphQL side, batch loaders, federation and validation work.

## One proto, one scenario suite

```mermaid
{{ flow_style }}
flowchart LR
  proto(["petstore.proto"]) --> spring["Spring Boot"] & dgs["Netflix DGS"] & mn["Micronaut"] & q["Quarkus"]
  spring & dgs & mn & q --> suite["Shared scenarios<br/>HTTP, gRPC, GraphQL"]

  class proto hub
  class spring,dgs,mn,q plain
  class suite java
{{ flow_classes }}
```

All four samples generate from `samples/proto/petstore/v1/petstore.proto` (Quarkus from a copy with the same shapes plus annotation options, kept in step by a test). The black-box suite in [`samples/scenarios`]({{ repo_url }}/blob/main/samples/scenarios/README{{ ".md" }}) talks to a running pet store and knows nothing about the framework, so one set of assertions proves that every framework serves the same wire shapes, JSON, error bodies and GraphQL behaviour.

- **It is test source, not a build project.** A sample compiles the directories for the transports it serves (`common`, `rest`, `grpc`, `graphql`) into its own tests, so the scenarios use that sample's generated records as the client model.
- **A sample binds each scenario class to its app** by implementing one method, `target()`: once in the framework's test harness, for `check`, and once through `ExternalTarget` for an app that is already running, such as a native executable.
- **Not every sample runs every scenario.** DGS compiles only the GraphQL ones, and Quarkus disables those SmallRye cannot run, each with a reason. The README holds the coverage matrix.

## What each framework needs

The glue between the framework and the generated code. Spring's is on the [GraphQL](../features/graphql.md#wiring-it-into-an-app) page.

=== ":simple-netflix: Netflix DGS"

    The [DGS sample]({{ repo_url }}/blob/main/samples/petstore-dgs/README{{ ".md" }}) serves GraphQL only, and asks the generator for nothing else (`grpc=off`, `avro=off`). DGS runs its own federation transform, so recordbuf's two entity pieces plug into its `DgsFederationResolver`:

    ``` java title="RecordbufDgsWiring.java"
    --8<-- "snippets/guides-petstore/RecordbufDgsWiring.java:wiring"

    @Override
    --8<-- "snippets/guides-petstore/RecordbufDgsWiring.java:entities"

    @Override
    --8<-- "snippets/guides-petstore/RecordbufDgsWiring.java:types"
    ```

    - **Schema.** DGS builds the schema itself. It finds the generated file through its schema locations, and a `@DgsTypeDefinitionRegistry` method adds the shared scalars and the federation `@link` file.
    - **DataLoaders** are named after the record classes.

=== ":custom-micronaut: Micronaut"

    The [Micronaut sample]({{ repo_url }}/blob/main/samples/petstore-micronaut/README{{ ".md" }}) has full parity with the Spring one. It registers recordbuf's Jackson module as a bean:

    ``` java title="JsonConfig.java"
    --8<-- "snippets/guides-petstore/MicronautJsonConfig.java:module"
    ```

    and builds a `GraphQL` bean from these schema files and the generated wiring:

    ``` java title="GraphQlConfig.java"
    --8<-- "snippets/guides-petstore/MicronautGraphQlConfig.java:files"

    // ... parse and merge them, and add the root fetchers to the wiring

    --8<-- "snippets/guides-petstore/MicronautGraphQlConfig.java:schema"
    ```

    - **Jackson databind, not Micronaut Serde.** Serde needs introspection metadata that the generated records do not carry. An opt-in Serde variant is written up in its `SERDE.md`.
    - **gRPC.** `micronaut-grpc` binds the generated service base classes as beans.

=== ":simple-quarkus: Quarkus"

    The [Quarkus sample]({{ repo_url }}/blob/main/samples/petstore-quarkus/README{{ ".md" }}) serves all three transports, and is the one with a Maven build: it applies the [Maven plugin](../setup/maven.md). It registers recordbuf's Jackson module in a `JsonMapperBuilderCustomizer`:

    ``` java title="JsonConfig.java"
    @Override
    --8<-- "snippets/guides-petstore/QuarkusJsonConfig.java:customize"
    ```

    Its GraphQL is SmallRye's, which is code-first: there is no generated schema, and the records are the GraphQL types. recordbuf's [annotation options](../reference/options.md#adding-your-own-annotations) put the SmallRye annotations on them, which is why this sample has its own annotated copy of the proto:

    ``` proto title="petstore.proto"
    --8<-- "snippets/guides-petstore/quarkus-petstore.proto:petid"
    ```

    ``` java title="PetGraphQlApi.java"
    --8<-- "snippets/guides-petstore/PetGraphQlApi.java:create"
    ```

    - **`@Query` on every view field.** SmallRye makes a GraphQL field of a getter or a `@Query` method only, and a record's accessors are neither. recordbuf copies the annotation onto the view interface's method and onto `Pet`'s and `Order`'s flat accessors.
    - **`@Union` and `@Key`** come from the proto too, for `PetData.kind` and for federation.
    - **Input types.** SmallRye reads a record's public `@JsonCreator` as its input type, and recordbuf's `fromJson` has no carrier parameter, so the mutations take the records.
    - **One gap.** SmallRye reads the `kind` oneof input flat (`kind: String`, `dog`, `cat`, `bird`), not as a `@oneOf` `kind`. The scenarios it affects are disabled by name against `docs/known-findings.md`.

## Native image

The Micronaut and Quarkus samples also build as GraalVM native executables. These build the executable, launch it, run the shared scenarios against it and stop it:

| Sample | Command |
|---|---|
| Micronaut | `./gradlew nativeScenarioTest` |
| Quarkus | `./mvnw verify -Pnative` |

The ordinary `check`, `build` and `verify` do not need GraalVM. The generator writes the reflection metadata for the records and the Avro wrappers when you pass `native_image=on`; see the [native image reference](../reference/native-image.md) for what is written and how to copy it into your resources. Each sample README has a Native section listing what else its framework needed.
