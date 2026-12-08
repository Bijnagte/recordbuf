# Pet store sample

The [pet store sample]({{ repo_url }}/tree/main/samples/petstore) is a Spring Boot application that serves **one set of generated records** over REST, gRPC, GraphQL and Avro. There are no DTOs and no mappers between the transports. It also has a schema-evolution test.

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

!!! note "The sample builds the plugin from source"
    Inside this repository the sample points `protoc` at the launcher built from the repository. In your own project use the released plugin, as shown in [Build setup](../setup/index.md).

## A tour by transport

| You want to see | Look at |
|---|---|
| Records generated from one schema | `samples/proto/petstore/v1/petstore.proto` (shared by every pet store sample) |
| A sealed oneof (`Pet.Kind`: dog, cat or bird) | `Pet` in the proto, and `SchemaShapeTest` |
| `Timestamp` as `java.time.Instant`, repeated and map fields | `Pet.addedAt`, `Pet.tags`, `Order.attributes` |
| Your own interface on a record (`java_interface`) | `Pet` implements `domain/Priced` |
| **REST** with the records as request and response bodies | `rest/` |
| **gRPC** stubs generated from the proto's services, with the records as the messages | `grpc/` extends the generated `PetServiceGrpc` and `OrderServiceGrpc`; `WatchOrder` for server streaming; reflection for grpcurl |
| **GraphQL** schema and wiring generated from the same proto | `option 'graphql=on'` on the recordbuf plugin in `build.gradle`, `graphql/` |
| A graph edge from a relationship (`Order.pets`) | `(recordbuf.ref)` on `Order.pet_ids` |
| Apollo Federation entities | `(recordbuf.entity)` in the proto |
| Validation constraints on every transport | `(recordbuf.constraints)` in the proto, `rest/RestExceptionHandler`, `grpc/PetGrpcService` |
| The **Avro** bridge | `domain/AvroEventLog` stores each order event as Avro bytes |
| **Schema evolution** without lockstep upgrades | `evolution/UnknownFieldsTest` |

recordbuf generates the [gRPC stubs](../reference/grpc.md) from the proto's `service`s. The sample's gRPC services extend the generated server base classes, its client calls the generated stubs, and `grpc/GrpcCalls` holds the app's own error policy.

The sample's own [README]({{ repo_url }}/blob/main/samples/petstore/README.md) goes deeper on how the gRPC side, the GraphQL side, batch loaders, federation and validation work.

## Schema evolution

`evolution/UnknownFieldsTest` decodes a message written by a newer schema with an older one and shows that the fields it does not know survive a decode, encode round trip. See [Generated output](../reference/generated-output.md) for the unknown-field carrier.
