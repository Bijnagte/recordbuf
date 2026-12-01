---
title: gRPC Stubs - Plan
type: feat
date: 2026-11-30
topic: grpc-stubs
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# gRPC Stubs - Plan

## Goal Capsule

- **Objective:** Generate gRPC server and client stubs from `service` definitions, on grpc-java's public types, with recordbuf records as the messages. Existing grpc-java tooling (interceptors, health, reflection, Spring) keeps working.
- **Product authority:** This Product Contract, then the Planning Contract. `STRATEGY.md` currently lists client and server generation under "Not working on"; this plan makes gRPC the one amended exception.
- **Stop conditions:** Stop and surface the change instead of making it if any of these happen:
  - an existing golden would change;
  - the JaCoCo minimums in `fixtures/build.gradle` would need lowering;
  - the vendored `test_messages_proto3.proto` would need an edit;
  - the protoc plugin's wire behavior changes for a file without a `service`;
  - an interceptor would see anything other than the typed record (a `byte[]` request, a non-record marshaller).
- **Execution profile:** Options and enablement (U1), then the runtime module (U2) and the service model (U3), then emission (U4) and descriptors (U5). Fixtures (U6), the petstore migration (U7) and docs (U8) come after. Code passes Spotless, Checkstyle, Error Prone/NullAway and `-Werror` at every unit.
- **Tail ownership:** Implementation ends with `./gradlew build` green from the repo root, which includes `petstoreSample`. Commit and PR follow the repo's git workflow.
- **Open blockers:** None.

---

## Product Contract

Product Contract changed at plan time, at the user's direction:
- R14 was revised. Request decoding moves into the marshaller so interceptors see typed records, which means the sample no longer maps undecodable bytes to `INVALID_ARGUMENT`.
- AE2 now runs in `:recordbuf-fixtures` instead of the petstore sample, because fixtures already generate the protobuf-java side.
- R16 (well-known types as rpc messages) was added.
- The former Outstanding Questions are resolved in place as KTDs.

### Summary

recordbuf generates gRPC code for every `service` in a `.proto`: a server base class to extend, plus blocking and async client stubs, covering all four rpc types. The stubs sit on grpc-java's public types and carry records over the wire with no protobuf-java classes. Each service embeds its descriptor so reflection works. The petstore sample drops its hand-written gRPC glue and uses the generated stubs.

### Problem Frame

A `.proto` with `service` blocks is tied to protoc and gRPC in a way that REST contracts are not: the proto is the wire contract, and there is effectively one client/server ecosystem for it. recordbuf already generates the records and their codecs, but a gRPC user must still hand-write the method descriptors, marshallers and server and client plumbing around them. The petstore sample does exactly this (a hand-built service definition layer and a method table) and says so in its own comments.

protoc-gen-grpc-java cannot fill the gap. Its stubs are typed on protobuf-java message classes, and a recordbuf record is not one. Generating protobuf-java classes next to the records and converting at the service edge would bring back the two-model, per-call adapter cost recordbuf exists to remove.

### Key Decisions

- **Own stubs on grpc-java's public types.** Records go straight over the wire with no per-call conversion. Interceptors, health checks, Spring's gRPC starter and in-process channels operate on grpc-java's service and channel types, not on message classes, so they keep working. The cost is that the stubs are not source-compatible with protoc-gen-grpc-java's `*Grpc` classes.
- **Reflection ships in v1.** Reflection tools only list a service that carries its proto file descriptor, so each generated service embeds it.
- **On whenever a file declares a service.** There are no users to break yet, so the feature skips the opt-in friction the GraphQL bridge needed. A plugin flag turns it off globally and a file option turns it off per file, as with the Avro and GraphQL bridges.
- **Decoding happens in the marshaller, as protoc-gen-grpc-java does.** Interceptors see typed records. A request that does not decode gets grpc-java's standard status, the same as a protobuf-java service would.
- **gRPC is the single exception to "models only".** The proto is bound to protoc and gRPC; REST and other transports have many clients and servers, so they stay out.

### Requirements

**Generation**

- R1. For each `service` in a generated file, the generator emits a server base class and client stubs.
- R2. All four rpc types are supported: unary, server streaming, client streaming and bidirectional streaming.
- R3. Client stubs come in two styles: blocking and async. There is no future-style stub.
- R4. The server side is an async-style base class the application extends, with one overridable method per rpc.
- R5. Request and response messages are recordbuf records, encoded and decoded with their generated codecs. No protobuf-java message classes are involved.
- R6. Full method names match the proto (`<package>.<Service>/<Method>`), so a standard gRPC client or server in any language interoperates.
- R16. An rpc whose request or response is `google.protobuf.Empty`, `Timestamp`, `Duration`, `FieldMask` or a wrapper type uses the native Java type recordbuf maps it to. `Any`, `Struct`, `Value` and `ListValue` fail generation with an error naming the rpc.

**Tooling compatibility**

- R7. Server definitions are standard grpc-java service definitions, and client stubs are built on grpc-java's stub base types. Server and client interceptors, call options, deadlines and in-process channels work unchanged, and interceptors see the typed records.
- R8. Each generated service embeds its proto file descriptor and those of the files it imports, so gRPC server reflection lists it.

**Enablement**

- R9. Stub generation is on for any file that declares a `service`, and a file with no `service` generates exactly what it generates today.
- R10. A plugin flag turns generation off for the whole invocation, and a file option overrides the flag for a single file.

**Verification**

- R11. The generated stubs pass the same gates as other generated output: Spotless, Checkstyle, NullAway and `-Werror`.
- R12. The fixtures module exercises the stubs over a real in-process channel for each rpc type, including an interceptor, and a reflection lookup against a generated service.

**Petstore sample**

- R13. The petstore sample's hand-written service definition layer and method table are removed. Its pet and order services extend the generated server base classes, and its client uses the generated stubs.
- R14. Application policy stays in the sample: mapping a not-found exception to `NOT_FOUND`, and running the app's validator on requests. Undecodable request bytes get grpc-java's standard status.

**Strategy**

- R15. `STRATEGY.md` and the GraphQL plan's "outside this product's identity" line name gRPC as the only exception to "no client or server generation". Wording stays narrow so REST and other transports remain excluded.

### Acceptance Examples

- AE1. **Covers R2, R7.** Given a service with one rpc of each type, a client with a client interceptor and a server with a server interceptor complete a unary call, a server stream, a client stream and a bidi exchange over an in-process channel. Both interceptors observe every call, and the server interceptor sees the request records.
- AE2. **Covers R6.** In fixtures, a client built from protoc-gen-grpc-java stubs over protobuf-java messages calls a server built from the recordbuf base class, and a recordbuf client calls a server built from protoc-gen-grpc-java. Both directions get the same results for all four rpc types.
- AE3. **Covers R8.** Given a generated service whose messages are declared in an imported file, a reflection client lists the service and its methods and resolves the imported message types.
- AE4. **Covers R9, R10.** Given a file that declares a service, stubs are generated by default. With the plugin flag off, or with the file option off, no stubs are generated for it. A file with no `service` generates the same output as today.
- AE5. **Covers R16.** Given `rpc Ping(google.protobuf.Empty) returns (google.protobuf.Timestamp)`, the stubs take an `Empty` and return an `Instant`, and the call interoperates with a protobuf-java client. Given an rpc returning `google.protobuf.Struct`, generation fails with an error naming the rpc.

### Scope Boundaries

**Deferred for later**

- Future-style client stubs.
- Source compatibility with protoc-gen-grpc-java's `*Grpc` classes.
- `Any`, `Struct`, `Value` and `ListValue` as rpc request or response types.
- Zero-copy marshalling (grpc-java's `Drainable`/`KnownLength` streams).

**Outside this product's identity**

- Status mapping, request validation and other policy. These are application code; the stubs only carry messages and calls.
- REST and every transport other than gRPC. gRPC is the one exception to "models only".

### Dependencies / Assumptions

- grpc-java is the target. Generated stubs need `:recordbuf-grpc` on the consumer's classpath, which brings grpc-java. A consumer that declares a `service` must add it or switch generation off.
- Building descriptors at runtime uses protobuf-java's descriptor classes, which are already on every recordbuf consumer's classpath.

### Sources / Research

- `samples/petstore/src/main/java/io/github/bijnagte/petstore/grpc/ServiceDefinitions.java` and `PetStoreMethods.java`: the hand-written layer this plan generates.
- `samples/petstore/src/main/proto/petstore/v1/petstore.proto`: services that today only document the API.
- `docs/plans/2026-11-28-003-feat-graphql-bridge-plan.md` and `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md`: the bridge pattern, runtime module and options precedent.
- `STRATEGY.md`: the "Not working on" line this plan amends.

---

## Planning Contract

### Context and Research

- **Bridge seam.** `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/FormatBridge.java` and `BridgeRegistry.defaultRegistry()` run every bridge per file. `BridgeContext` resolves `file option > plugin flag > default`, and `bridgeFlagOn(key, defaultWhenAbsent)` already supports default-on keys (Avro).
- **Service data today.** `ModelLoader.serviceRequestTypes` walks `ServiceDescriptorProto` only to feed GraphQL input roots. No service model exists yet.
- **Options.** `options/src/main/proto/recordbuf_options.proto` uses file-option tags up to 50019. The next free tag is 50020.
- **CLI.** `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GeneratorOptions.java` maps tri-state flags such as `--graphql` onto plugin parameters. `--grpc` follows the same shape.
- **Runtime.** `runtime/src/main/java/bijnagte/recordbuf/runtime/ProtobufMarshaller.java` was designed as the core that an io.grpc adapter wraps; its Javadoc names this adapter. `runtime/.../wkt/Wkt.java` has `wrap*`/`parse*` helpers for each well-known type's message content, which serve as top-level codecs for R16.
- **Codegen AST.** `codegen/src/main/java/bijnagte/recordbuf/codegen/source/` has `ClassSpec`, `Method`, `Lambda`, `RawExpr`, `StringLiteral` and `StaticBlock`. The GraphQL wiring emitter (`writer/GraphQlWiringSourceMapping.java`) is the closest precedent for emitting a class that calls a third-party API.
- **Sample.** `ServiceDefinitions` decodes in the handler (a raw-bytes server marshaller) to get `INVALID_ARGUMENT`. grpc-java parses requests before the interceptor chain and closes a parse failure with its own status, so that trick is the only way to get `INVALID_ARGUMENT`, and it hands interceptors `byte[]`. This plan drops it (Key Decisions).
- **Fixtures.** `fixtures/build.gradle` runs the protobuf-java builtin next to recordbuf (`package_suffix=.rec`, `graphql=on`, `jsonschema=on`). The only fixture `service` today is in `fixtures/src/test/proto/graphql_inputs.proto`, where it exists to make request types GraphQL input roots.
- **Versions.** grpc-java 1.84.1 is what the petstore's Spring gRPC starter resolves today (Gradle cache). It is not in the version catalog yet.

### Key Technical Decisions

- KTD1. **`GrpcBridge` is a fourth `FormatBridge`.** It registers after `JsonSchemaBridge`. `BridgeContext.grpcEnabled(file)` resolves the `recordbuf.grpc` file option (`optional bool grpc = 50020`), then the `grpc` plugin flag, then the default of on. The bridge emits nothing for a file with no `service`, which is what keeps R9's "unchanged output" true.
- KTD2. **The shape mirrors protoc-gen-grpc-java, with record types.** One class `<Service>Grpc` per service holds:
  - `SERVICE_NAME`, a `get<Method>Method()` accessor per rpc, and `getServiceDescriptor()`;
  - an abstract `<Service>ImplBase implements BindableService` whose methods default to `UNIMPLEMENTED`;
  - `<Service>Stub` (async, all four types) and `<Service>BlockingStub` (unary and server streaming, as in grpc-java);
  - `newStub(Channel)` and `newBlockingStub(Channel)`.

  Familiar names carry over what grpc-java users already know, even though the types differ. A record or enum that already claims the `<Service>Grpc` name fails generation.
- KTD3. **Binding uses method references, not a dispatch switch.** `bindService()` adds each method with `ServerCalls.async*Call(this::<method>)`. Stubs call `ClientCalls` with `getChannel().newCall(method, getCallOptions())`. The generated code stays one line per rpc per surface.
- KTD4. **New published module `:recordbuf-grpc` (`grpc/`).** It holds the grpc-java marshaller adapter over `ProtobufMarshaller`, the well-known-type marshallers, the schema-descriptor classes reflection reads, and the descriptor registry (KTD6). Its dependencies are `api` on grpc-api, grpc-stub and `:recordbuf-runtime`, plus grpc-protobuf for the reflection supplier interfaces. `:recordbuf-runtime` stays free of grpc-java. The module follows `:recordbuf-graphql`'s build wiring: Error Prone, NullAway, `@NullMarked`, publishing, and the BOM (which also gets the grpc-java constraints).
- KTD5. **Marshallers decode records directly.** A method descriptor's request and response marshallers come from the runtime, built from the record's `fromBytes` or from a `Wkt` pair (R16). A decode failure is thrown as a `StatusRuntimeException` with `INVALID_ARGUMENT`. Whether grpc-java passes that status to the client or closes with its own is recorded at implementation, and tests assert the observed behavior.
- KTD6. **Descriptors are built once per JVM by a registry keyed on file name.** Each service file emits one holder class with its serialized `FileDescriptorProto` and that of every non-`google/protobuf` file it transitively imports, chunked to stay under the class-file constant limit. On first use, the runtime registry builds them in dependency order, reuses any file another holder already built, and resolves `google/protobuf/*.proto` from protobuf-java's built-in descriptors. Sharing instances keeps reflection's index from seeing two descriptors with one name. `recordbuf_options.proto` is embedded like any other import.
- KTD7. **Service types resolve through the `FileTable`.** A new `Service` model record (methods with name, rpc type and Java request/response types) comes from `ModelLoader`. Message types resolve to their record FQN, including across files. The R16 well-known types resolve to their native type and runtime marshaller, and a dynamic well-known type fails with the R16 error.
- KTD8. **Test protos that declare a service only for GraphQL opt out.** `graphql_inputs.proto` sets `recordbuf.grpc = false`. Untested stubs would otherwise count against the JaCoCo minimums, and that file is not a gRPC fixture.
- KTD9. **Fixtures add protoc-gen-grpc-java next to the protobuf-java builtin**, for the interop proof (AE2) only. It generates the standard `*Grpc` classes in the natural package. The recordbuf stubs live in the `.rec` package, so both coexist on the test classpath.

### High-Level Technical Design

```mermaid
flowchart TB
  proto["service.proto<br/>(service + rpcs)"] -->|"protoc + recordbuf"| grpcClass["Generated &lt;Service&gt;Grpc<br/>(method descriptors, ImplBase,<br/>Stub, BlockingStub)"]
  proto --> holder["Generated descriptor holder<br/>(this file + imported files' descriptors)"]
  grpcClass --> rt[":recordbuf-grpc<br/>(marshallers, schema descriptors,<br/>descriptor registry)"]
  holder --> rt
  rt --> records["Generated records<br/>(fromBytes / toByteArray)"]
  rt --> grpcjava["grpc-java<br/>(ServerCalls, ClientCalls, AbstractStub)"]
  app["App: extends ImplBase,<br/>uses Stub / BlockingStub"] --> grpcClass
  grpcjava --> tooling["Interceptors, health,<br/>reflection, Spring gRPC"]
```

### Assumptions

- The codegen AST can express the generic stub classes (`extends AbstractAsyncStub<XStub>`, a private constructor, a constructor-reference factory). If it cannot, add the missing node the way `Lambda` and `StringLiteral` were added for GraphQL, never string concatenation.

---

## Implementation Units

### U1. Enablement option, plugin flag and CLI flag

- **Goal:** Generation can be switched off globally and per file.
- **Requirements:** R9, R10.
- **Dependencies:** None.
- **Files:**
  - `options/src/main/proto/recordbuf_options.proto`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoFile.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/BridgeContext.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GeneratorOptions.java`
  - test: `generator/src/test/java/bijnagte/recordbuf/plugin/GrpcToggleTest.java`
- **Approach:** Add the `grpc` bool file option at 50020 and a nullable `grpcToggle` on `ProtoFile`, mirroring `graphqlToggle`. `BridgeContext.grpcEnabled` resolves with a default of on. The CLI gains a tri-state `--grpc` mapped to `grpc`.
- **Patterns to follow:** `GraphQlToggleTest`, `BridgeContext.graphqlEnabled`, the `--graphql` option.
- **Test scenarios:**
  - No option and no flag: enabled.
  - `grpc=off` flag: disabled. `grpc=off` plus file option `true`: enabled.
  - File option `false` with no flag: disabled.
  - CLI `--grpc=false` produces the `grpc=off` parameter, and a missing `--grpc` produces no key.
- **Verification:** The toggle tests pass, and existing toggle and CLI tests are unchanged.

### U2. `:recordbuf-grpc` runtime module

- **Goal:** Generated stubs have their runtime support: marshallers, schema descriptors and the descriptor registry.
- **Requirements:** R5, R7, R8, R16.
- **Dependencies:** None.
- **Files:**
  - `settings.gradle.kts`, root `build.gradle.kts` (published modules, javadoc set), `bom/build.gradle.kts`, `gradle/libs.versions.toml`
  - `grpc/build.gradle.kts`
  - `grpc/src/main/java/bijnagte/recordbuf/grpc/` (package-info, marshallers, schema descriptors, descriptor registry)
  - tests: `grpc/src/test/java/bijnagte/recordbuf/grpc/RecordMarshallerTest.java`, `WktMarshallersTest.java`, `DescriptorRegistryTest.java`
- **Approach:**
  - Add `grpc = "1.84.1"` and the grpc-api, grpc-stub, grpc-protobuf, grpc-inprocess, grpc-services and protoc-gen-grpc-java coordinates to the catalog.
  - The record marshaller wraps `ProtobufMarshaller`, and a decode failure becomes an `INVALID_ARGUMENT` `StatusRuntimeException` (KTD5).
  - The well-known-type marshallers delegate to `Wkt`.
  - The schema-descriptor classes implement grpc-protobuf's file, service and method supplier interfaces.
  - The registry builds `FileDescriptor`s from serialized chunks, keyed by file name (KTD6).
- **Patterns to follow:** `graphql/build.gradle.kts` for wiring, and the `@NullMarked` package-info in the other runtime modules.
- **Test scenarios:**
  - A record round-trips through the marshaller and keeps its unknown fields.
  - Garbage bytes throw `INVALID_ARGUMENT`.
  - Each R16 type round-trips and is byte-identical to protobuf-java's encoding of the same value.
  - The registry builds a file with one imported file and one `google/protobuf` import.
  - Registering the same file from two holders returns the same `FileDescriptor` instance.
  - A missing dependency fails with a message naming it.
- **Verification:** `./gradlew :recordbuf-grpc:build` passes, and `publishToMavenLocal` produces the jar, sources and javadoc.

### U3. Service model

- **Goal:** The generator has a typed model of each file's services.
- **Requirements:** R1, R2, R6, R16.
- **Dependencies:** None.
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/Service.java` (new)
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoFile.java`
  - test: `generator/src/test/java/bijnagte/recordbuf/plugin/model/ServiceModelTest.java`
- **Approach:** A `@RecordBuilder` `Service` record holds the proto name, full name and methods. Each method carries its name, its rpc type from `client_streaming`/`server_streaming`, and its resolved request and response types (record FQN or well-known-type kind) (KTD7). `ProtoFile` gains `services`. `serviceRequestTypes` stays as is for GraphQL.
- **Patterns to follow:** `Message`/`Field` records with `@RecordBuilder` and `@Nullable` comments.
- **Test scenarios:**
  - Each of the four rpc types is classified correctly.
  - A request type declared in another file resolves to its record FQN.
  - Package suffixes apply to the resolved types, while full method names keep the proto package.
  - `Empty` and `Timestamp` resolve to well-known-type kinds.
  - `google.protobuf.Struct` throws an error naming the service and rpc.
  - A file with no service has an empty list.
- **Verification:** The model tests pass, and the GraphQL input tests are unchanged.

### U4. Stub emission

- **Goal:** Each service yields its `<Service>Grpc` class.
- **Requirements:** R1–R7, R11.
- **Dependencies:** U1, U2, U3.
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/GrpcBridge.java` (new)
  - `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/BridgeRegistry.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/writer/GrpcServiceSourceMapping.java` (new)
  - `generator/src/main/java/bijnagte/recordbuf/plugin/writer/GeneratedDocs.java`
  - test: `generator/src/test/java/bijnagte/recordbuf/plugin/GrpcBridgeTest.java`
- **Approach:**
  - Build the class with the codegen AST, never string concatenation (KTD2, KTD3).
  - Method descriptors are lazily built statics that set the type, full method name, marshallers from U2 and a method schema descriptor.
  - Proto comments on services and rpcs become Javadoc, and every type gets a `GeneratedDocs` Javadoc.
  - The bridge rejects duplicate output paths within a request, as `GraphQlBridge.claim` does, and rejects a `<Service>Grpc` name that clashes with a generated record or enum.
- **Patterns to follow:** `GraphQlBridge`, `GraphQlWiringSourceMapping` and the solution doc's codegen rules.
- **Test scenarios:**
  - A file with one service of each rpc type emits one `<Service>Grpc` with four method accessors.
  - The blocking stub has only the unary and server-streaming methods.
  - A file with no service emits no gRPC output, and its output otherwise matches what it generates today.
  - With the bridge off, nothing is emitted.
  - A message named `<Service>Grpc` fails generation with a clear error.
  - Two files emitting the same output path fail generation.
  - The emitted source compiles in the test's in-memory compile, if the existing bridge tests do one; otherwise U6 covers compilation.
- **Verification:** The bridge tests pass and `./gradlew :recordbuf-generator:build` is green.

### U5. Embedded descriptors

- **Goal:** Generated services carry descriptors that reflection can read.
- **Requirements:** R8.
- **Dependencies:** U2, U4.
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/writer/GrpcDescriptorSourceMapping.java` (new)
  - `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/GrpcBridge.java`
  - test: `generator/src/test/java/bijnagte/recordbuf/plugin/writer/GrpcDescriptorSourceMappingTest.java`
- **Approach:** One holder class per service file holds the file's serialized descriptor and those of its transitive non-`google/protobuf` imports, from the request's `FileTable`, in chunked string constants (KTD6). The `<Service>Grpc` service and method schema descriptors point at the holder.
- **Patterns to follow:** protobuf-java's own descriptor embedding (ISO-8859-1 string chunks), expressed through the codegen AST.
- **Test scenarios:**
  - The holder for a file that imports two others embeds all three files, in dependency order, and no `google/protobuf` file.
  - A descriptor larger than one chunk splits and reassembles to identical bytes.
  - The serialized bytes equal the request's `FileDescriptorProto` bytes.
- **Verification:** The holder tests pass, and U6's reflection test proves the end-to-end lookup.

### U6. Fixtures: rpc types, interceptors, reflection and interop

- **Goal:** The compatibility suite proves the stubs end to end.
- **Requirements:** R2, R6, R7, R8, R11, R12, R16.
- **Dependencies:** U1–U5.
- **Files:**
  - `fixtures/build.gradle` (grpc deps, protoc-gen-grpc-java plugin for main protos, KTD9)
  - `fixtures/src/main/proto/grpc_service.proto` (new: four rpc types, an imported message file, R16 types)
  - `fixtures/src/main/proto/grpc_messages.proto` (new)
  - `fixtures/src/test/proto/graphql_inputs.proto` (`recordbuf.grpc = false`, KTD8)
  - tests: `fixtures/src/test/java/bijnagte/recordbuf/fixture/grpc/GrpcStubsTest.java`, `GrpcInteropTest.java`, `GrpcReflectionTest.java`
- **Approach:** Run every test over in-process channels. A recording client interceptor and server interceptor assert they see each call and the server one sees the request records. Interop pairs the protoc-gen-grpc-java stubs with the recordbuf ones in both directions. The reflection test runs grpc-services' `ProtoReflectionService` with a reflection stub.
- **Patterns to follow:** The existing interop tests in `fixtures/src/test/java/bijnagte/recordbuf/fixture/`.
- **Test scenarios:**
  - Covers AE1. Unary, server stream, client stream and bidi each complete through both interceptors.
  - An unoverridden ImplBase method returns `UNIMPLEMENTED`.
  - Covers AE2. A protobuf-java client calls the recordbuf server, and a recordbuf client calls a protobuf-java server, for all four types.
  - Covers AE3. Reflection lists the service and resolves a message from the imported file.
  - Covers AE5. `Empty` and `Timestamp` rpcs interoperate with protobuf-java.
  - Garbage request bytes sent with a raw call get the status grpc-java produces, asserted as observed (KTD5).
  - Unknown fields from a newer protobuf-java client survive a recordbuf server round trip.
  - Deadlines and call options set on a recordbuf stub reach the server.
- **Verification:**
  - `./gradlew :recordbuf-fixtures:check` is green with the JaCoCo minimums untouched and no golden changed.
  - The generated stubs pass Spotless, Checkstyle, NullAway and `-Werror`.

### U7. Petstore migration

- **Goal:** The sample uses the generated stubs and drops its hand-written layer.
- **Requirements:** R13, R14.
- **Dependencies:** U4, U5.
- **Files:**
  - `samples/petstore/build.gradle`
  - `samples/petstore/src/main/proto/petstore/v1/petstore.proto` (update the comment about hand-written stubs)
  - delete `samples/petstore/src/main/java/io/github/bijnagte/petstore/grpc/ServiceDefinitions.java` and `PetStoreMethods.java`
  - `PetGrpcService.java`, `OrderGrpcService.java`, `GrpcClients.java`, `ExampleClient.java`
  - tests: `samples/petstore/src/test/java/io/github/bijnagte/petstore/grpc/GrpcApiTest.java`; delete `ServiceDefinitionsTest.java`
  - `samples/petstore/README.md`
- **Approach:**
  - The services extend `PetServiceImplBase` and `OrderServiceImplBase`, keeping their `NOT_FOUND` and validator handling inside the overridden methods.
  - Add `:recordbuf-grpc` to the sample's dependencies.
  - `GrpcClients` either goes away in favour of the generated stubs or becomes a thin helper over them.
  - The three tests that expect `INVALID_ARGUMENT` for unparseable ids on the wire change to the observed grpc-java status (R14). The validator test for a blank name stays `INVALID_ARGUMENT`.
- **Patterns to follow:** The sample's current Spring `@Component` `BindableService` registration.
- **Test scenarios:**
  - The existing CRUD, REST-to-gRPC, not-found, watch-stream and cancel tests pass unchanged against the generated stubs.
  - The blank-name validation test still gets `INVALID_ARGUMENT`.
  - The unparseable-id tests assert the new status.
- **Verification:** `./gradlew petstoreSample` is green, and `runGrpcClient` works against a running app.

### U8. Strategy and docs

- **Goal:** Docs describe the new surface, and the strategy names the exception.
- **Requirements:** R15.
- **Dependencies:** U4–U7.
- **Files:**
  - `STRATEGY.md`
  - `docs/plans/2026-11-28-003-feat-graphql-bridge-plan.md` (the "Outside this product's identity" line)
  - `README.md` (module table)
  - `AGENTS.md` (module list, publishing list)
  - `site/docs/modules/grpc.md` (new), `site/docs/modules/index.md`, `site/docs/modules/options.md`
  - `site/docs/reference/generated-output.md`
  - `site/docs/guides/petstore.md`
  - `CONCEPTS.md` (if a new domain term emerges)
- **Approach:**
  - `STRATEGY.md`: "Not working on" keeps client and server generation excluded except for gRPC, with one sentence on why the proto binds gRPC.
  - The site gets a gRPC module page covering setup, the `grpc` flag and option, stub shapes, interceptors, reflection and the R16 well-known types.
  - Pages use the site's version macros, never a hard-coded version.
- **Test expectation:** none (documentation only).
- **Verification:** `mkdocs build --strict`, if the site build runs locally, passes.

---

## Verification Contract

| Gate | Command | Proves |
|---|---|---|
| Format | `./gradlew spotlessApply` then `./gradlew spotlessCheck` | Google Java Format on first-party code and `.rec` output |
| Full build | `./gradlew build` | Compile, tests, Checkstyle, NullAway, `-Werror`, JaCoCo gate, `petstoreSample` |
| Launcher | `./gradlew :recordbuf-generator:installDist` | The plugin runs from protoc with the new bridge |
| CLI parity | `CliParityTest` (inside `build`) | The fat jar and plugin agree byte for byte, including gRPC output |
| Publishing | `./gradlew publishToMavenLocal` | `:recordbuf-grpc` javadoc passes doclint and the BOM lists it |

## Definition of Done

- All units' verification passes and `./gradlew build` is green from the repo root.
- No golden changed, the JaCoCo minimums are untouched, and the vendored proto is unedited.
- A file without a `service` generates byte-identical output to before.
- The petstore sample has no hand-written method descriptors or marshallers.
- Abandoned-attempt code and experiment scaffolding are removed from the diff.
