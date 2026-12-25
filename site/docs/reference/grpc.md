---
icon: custom/grpc
---
#:custom-grpc: gRPC stubs

For every `service` in a generated `.proto`, recordbuf emits a `<Service>Grpc` class next to the records. It has the shape protoc-gen-grpc-java generates, with the records as the messages: there are no protobuf-java classes and no conversion per call. The stubs run on [`recordbuf-grpc`](../modules/index.md#recordbuf-grpc) and grpc-java.

gRPC stubs are the one place recordbuf generates client and server code. A `.proto` with services is already a gRPC contract, compiled by protoc for one RPC ecosystem, so the stubs come from the same schema as the records.

## Turning it on and off

Stubs are on by default for any file that declares a `service`; a file without one generates nothing extra. Turn them off for every file with the plugin parameter `grpc=off`, or for one file with `option (recordbuf.grpc) = false;`. The file option wins over the parameter.

## What gets generated

Given

```proto
package petstore.v1;
option java_package = "com.example.petstore";

service PetService {
  rpc GetPet(GetPetRequest) returns (Pet);
  rpc WatchPets(WatchRequest) returns (stream Pet);
}
```

recordbuf emits `com/example/petstore/PetServiceGrpc.java` holding:

| Member | What it is |
|---|---|
| `SERVICE_NAME`, `getGetPetMethod()`, `getServiceDescriptor()` | The service name and the gRPC method and service descriptors. Full method names are the proto's (`petstore.v1.PetService/GetPet`), so any gRPC client or server interoperates. |
| `PetServiceImplBase` | The server base class: extend it and override the rpcs you serve. An rpc you do not override answers `UNIMPLEMENTED`. It is a `BindableService`, so Spring's gRPC server or `ServerBuilder.addService` takes it directly. |
| `newStub(channel)` → `PetServiceStub` | The async client stub, for every rpc type. |
| `newBlockingStub(channel)` → `PetServiceBlockingStub` | The blocking client stub, for unary and server-streaming rpcs. |

All four rpc types are supported: unary, server streaming, client streaming and bidirectional streaming. Method names are the rpc names in lowerCamelCase (`GetPet` → `getPet`).

```java
class PetGrpc extends PetServiceGrpc.PetServiceImplBase {
  @Override
  public void getPet(GetPetRequest request, StreamObserver<Pet> responseObserver) {
    responseObserver.onNext(pets.get(request.id()));
    responseObserver.onCompleted();
  }
}

Pet pet = PetServiceGrpc.newBlockingStub(channel).getPet(GetPetRequest.builder().id(id).build());
```

## Well-known types as messages

An rpc may take or return a well-known type; the stub then uses the Java type recordbuf maps it to: `google.protobuf.Empty` is `bijnagte.recordbuf.runtime.Empty`, `Timestamp` is `Instant`, `Duration` is `java.time.Duration`, `FieldMask` is the runtime `FieldMask`, and a wrapper (`StringValue`, `Int64Value`, ...) is the value it wraps. `Any`, `Struct`, `Value` and `ListValue` have no marshaller yet: an rpc that uses one fails generation and names the rpc. Wrap it in a message, or turn the stubs off for that file.

## Interceptors, reflection and other tooling

The stubs are built on grpc-java's own types, so the tooling around them works unchanged:

- **Interceptors.** Client and server interceptors, call options and deadlines work as they do with protoc-gen-grpc-java's stubs. The request is decoded in the method's marshaller, so a server interceptor's `onMessage` gets the typed record.
- **Server reflection.** Each `<Service>Grpc` embeds the descriptor of its `.proto` file and of every file it imports, and puts it on the method and service descriptors. `ProtoReflectionServiceV1` (from `io.grpc:grpc-services`) lists the service and resolves its types, so `grpcurl` and Postman work. With Spring Boot 4.2.1 and later, also set `spring.grpc.server.reflection.enabled=true`.
- **Servers that need a `PrototypeMarshaller`.** The marshallers implement `MethodDescriptor.PrototypeMarshaller` (with no prototype message, since the messages are records), so servers that require it, such as the Vert.x gRPC server in Quarkus, serve the stubs as they are.
- **Health, in-process channels, Spring.** These see only grpc-java's service and channel types.

!!! note "Keep grpc-java on one version"
    `recordbuf-grpc` brings grpc-java as a dependency. A framework platform that also manages grpc-java (Micronaut's, for example) can pin an older version, and Gradle then resolves a mix: `grpc-api` from one release, `grpc-core` and `grpc-services` from another. Import `io.grpc:grpc-bom` at the version `recordbuf-bom` lists, after the framework's platform, so every grpc-java artifact resolves to that one version.

The stubs are not source-compatible with protoc-gen-grpc-java's: the same names, but the message types are the records. On the wire they are identical, so a recordbuf server and a protoc-gen-grpc-java client (or the other way round) interoperate.

## Errors and validation

The stubs carry calls; policy stays in your service. This is a unary call on the server:

```mermaid
sequenceDiagram
  participant C as Client
  participant G as grpc-java
  participant I as Your interceptors
  participant M as Request marshaller<br/>(recordbuf)
  participant S as Your service
  C->>G: request
  G->>I: interceptCall (headers)
  G->>M: request bytes
  alt the bytes do not decode into the record
    M--xG: exception
    G-->>C: UNKNOWN
  else
    M->>I: onMessage (typed record)
    I->>S: getPet(request, observer)
    Note over S: run your Validator,<br/>map exceptions to a status
    S-->>C: response, or the status you chose
  end
```

- **A request that does not decode** (a `java_type` id that does not parse, a missing `not_null` field) never
  reaches an interceptor's `onMessage` or your method. grpc-java answers it with `UNKNOWN`, as it does for a
  protobuf-java service that receives bytes it cannot parse.
- **A request that breaks another constraint** does reach your method. Run your `Validator` there and map your
  own exceptions to statuses, as the [pet store sample]({{ repo_url }}/tree/main/samples/petstore) does in
  `grpc/GrpcCalls`.
- **A field or enum value the schema does not know** is not an error by default. The `RejectUnknowns` interceptor
  [rejects it](../features/evolution.md#rejecting-unknowns-in-the-service-that-owns-the-schema) with
  `INVALID_ARGUMENT`.
