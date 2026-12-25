---
icon: custom/grpc
---
#:custom-grpc: gRPC

Serve and call gRPC with your records as the messages. For each `service` in a `.proto`, recordbuf generates the
server base class and the client stubs, with no protobuf-java classes and no conversion per call.

## How it works

- **One `<Service>Grpc` class per service.** It has the shape protoc-gen-grpc-java generates, so it works with
  the servers, channels and interceptors you already use.
- **The same wire.** Method names and message bytes are the proto's, so a recordbuf server works with
  gRPC clients in any language, and the other way round.
- **You write the service.** Extend the base class and override the rpcs you serve. An rpc you do not override
  answers `UNIMPLEMENTED`.

Stubs are on by default for a file that declares a `service`. Turn them off for every file with the plugin
parameter `grpc=off` (`grpc = false` in the Gradle plugin's `recordbuf` block), or for one file with
`option (recordbuf.grpc) = false;`. They need [`recordbuf-grpc`](../modules/index.md#recordbuf-grpc) on the classpath.

## The `.proto`

``` proto title="petstore.proto"
--8<-- "snippets/grpc/petstore.proto:petservice"
```

A request can be a [view](views.md): `CreatePet` takes the `PetData` a client says about a pet, and answers with the
whole `Pet`.

## The service

``` java title="PetGrpcService.java (written by the app)"
--8<-- "snippets/grpc/PetGrpcService.java:head"

  @Override
  --8<-- "snippets/grpc/PetGrpcService.java:create"

  @Override
  --8<-- "snippets/grpc/PetGrpcService.java:get"
  ...
}
```
{ .annotate }

1. The request is the record. The app runs its `Validator` on it, because recordbuf enforces only
   [required values](validation.md).
2. `GetPetRequest` flattens a `PetId`, so it is a `PetIdView` and the service takes it as it is.

The REST and GraphQL controllers call the same `PetService`, with the same records.

## The client

``` java
--8<-- "snippets/grpc/GrpcApiTest.java:client"
```

`newBlockingStub` has the unary and server-streaming rpcs, and `newStub` every rpc, with a `StreamObserver`.

## Streaming

All four rpc types are supported. The pet store streams an order's status changes:

``` proto title="petstore.proto"
--8<-- "snippets/grpc/petstore.proto:watch"
```

The server's method calls `onNext` for each update. The blocking client gets an `Iterator`:

```java
orders.watchOrder(WatchOrderRequest.builder().orderId(order.toOrderId()).build())
    .forEachRemaining(update -> System.out.println(update.status()));
```

## The failure shape

Which exception becomes which status is your app's policy. The pet store's:

``` java title="GrpcCalls.java (written by the app)"
--8<-- "snippets/grpc/GrpcCalls.java:status"
```

| Problem | Status | Decided by |
|---|---|---|
| Bytes that do not decode into the record: a missing `not_null` field, an id that is not a UUID | `UNKNOWN` | grpc-java, before your method runs |
| A broken constraint such as `not_blank` | `INVALID_ARGUMENT` | your service, as above |
| A field or enum value the schema does not know | none, or `INVALID_ARGUMENT` with the [`RejectUnknowns`](evolution.md#rejecting-unknowns-in-the-service-that-owns-the-schema) interceptor | your server |

[Errors and validation](../reference/grpc.md#errors-and-validation) draws the order of a call.

## See it for yourself

Run the Spring sample (`./gradlew bootRun` in `samples/petstore`, JDK 25). It serves gRPC reflection, so `grpcurl`
needs no `.proto`:

```bash
grpcurl -plaintext localhost:9090 list
grpcurl -plaintext localhost:9090 petstore.v1.PetService/ListPets
```

## What it does not do

- **No server.** The stubs are plain grpc-java: bring a transport such as `grpc-netty-shaded`, or a framework.
- **No error policy.** Exceptions become statuses where you map them.
- **Not source-compatible with protoc-gen-grpc-java.** The names are the same, but the messages are records.
- **No `Any`, `Struct`, `Value` or `ListValue` as an rpc's own message.** Wrap one in a message.

## Next steps

- [gRPC stubs](../reference/grpc.md) in the reference: the generated members, well-known types, reflection and
  interceptors.
- [Validation](validation.md), for what the record checks and what your `Validator` does.
- The [pet store samples](../guides/petstore.md) for Spring, Micronaut and Quarkus.
