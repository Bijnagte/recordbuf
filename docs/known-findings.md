# Known findings not in the gap ledger

Generator findings from building the compatibility suite that are not protobuf constructs. The
[gap ledger](../fixtures/src/test/resources/golden/gap-ledger.md) cannot carry them: its rows
name constructs of the vendored `test_messages_proto3.proto` and conformance scenarios, and each
row needs a `GAP(<id>)` marker in a proto. Each finding below is a recordbuf option or converter
behaviour, so it is listed here until it is fixed.

## Avro class trust is the consumer's job

Reading an Avro record back through a generated `<Name>Avro.fromByteBuffer` fails with a
`SecurityException` ("This class is not trusted to be included in Avro schemas") until the generated
package is trusted, either with `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=<package>` or through
`ClassSecurityValidator.setGlobal`. The README's *Bindings* section does not mention it. The fixtures
set the system property in their test tasks, and the pet store sample sets the validator in code
(`AvroEventLog`).


## Validation paths differ by surface

A field violation's property path uses Java component names when wire decode, a constructor or a
`Validator` reports it (`byKind`), and JSON property names when `JsonViolations` translates a Jackson
failure (`byKind`, or the `json_name` override). The two only differ for a field with `json_name`.
A violation inside a map value decoded from the wire is reported under the map property without the
entry key (`byId.at`): the key is not known when the entry fails. JSON reports it with the key
(`byId[k].at`).

## Element-level constraints are not supported

`(recordbuf.constraints)` on a repeated or map field takes only `not_empty`, `size` and `valid`;
constraints on the elements themselves (`List<@Email String>`) fail generation. Groups and the less
common built-ins (`Digits`, `DecimalMin`/`DecimalMax`, `Negative`, `AssertTrue`/`AssertFalse`) are
not mirrored yet.

## A oneof with two identity cases of one message type is ambiguous

Found while building the GraphQL bridge. When a oneof has two cases of the same generated message
type and both qualify as identity subtypes (same Java package, both files in the request; see
*Identity subtype* in `CONCEPTS.md`), the record holds the bare message for either case, so the
sealed component cannot tell which case was set. `IdentityCases` does not check for this, so the Java
output is ambiguous. The GraphQL bridge cannot resolve a union member for such a value and fails
generation with "oneof … has several cases of type …, and the case … is an identity subtype"
(`GraphQlModel`). Two cases of a message from another package are wrapped and work. The likely
fix is to treat a repeated case type as ineligible for identity in `IdentityCases`, which changes
the Java records for those oneofs on every surface.

## A message named like its own oneof does not compile

Found while building the GraphQL fixtures. A message `Choice` with a oneof `choice` generates the
record `Choice` with a nested sealed interface `Choice`, and Java rejects a nested type that has the
same name as its enclosing class. Generation succeeds and the output fails to compile. The generator
should either rename the interface or fail generation with a clear message.

## Avro specific records are not reproducible byte for byte (fixed)

The plugin runs Avro's `SpecificCompiler` in-process and ships the `<Name>Specific`/`<Name>Avro`
source it produces. For a record with logical-type fields, the compiler emits the
`addLogicalTypeConversion` lines in hash-set order, scrambled relative to the schema (seen on
`avrologicaltypes/LogicalFieldsAvro.java`). Verified against Avro 1.12.2: the set is keyed by
conversion class name (`String`), whose hash is stable, so the order was in fact identical across
runs; the risk was a future Avro collecting conversion *instances* (identity hashes) and breaking
reproducibility. `AvroBridge.stableConversionOrder` now sorts each run of those lines when the
bridge reads the source back (registration order is semantically irrelevant), pinning the
generated source byte-for-byte by the generator's own guarantee. Regression tests:
`AvroBridgeTest` in `:recordbuf-generator`.

## SmallRye GraphQL cannot take a generated record as an input type

Found while building the Quarkus pet store sample (Quarkus 4.0.1, SmallRye GraphQL 3.0.0.Beta9). A
`@GraphQLApi` method that takes a generated record as an argument (`createPet(Pet input)`,
`placeOrder(PlaceOrderRequest input)`) stops the application at startup: SmallRye fails with `Name
must be non-null, non-empty and match [_A-Za-z][_0-9A-Za-z]* - was 'kind$'` for a record with a oneof
and `type UnknownFields not found in schema` for any other. SmallRye appears to read a record's input
fields from the canonical constructor's parameters. `@JsonIgnore` on the carriers (`jsonExtras`,
`unknownFields`, the oneof holder `kind$`) sits on the component's field and accessor but not on that
constructor, so SmallRye turns each carrier into an input field. The same records work as output types:
SmallRye honours `@JsonIgnore` there and leaves the carriers out. Nothing short of annotating the
generated records fixes it (they are generated, so the sample cannot), so the sample serves no mutation
that takes a record: `createPet`, `updatePet`, `placeOrder` and `advanceOrder` are missing from its
schema, and every shared GraphQL scenario that creates its data through one is disabled in the Quarkus
bindings (the REST-seeded `QuarkusGraphQlTest` covers the queries, the `Order.pets` edge, `deletePet`
and the subscription instead).

## SmallRye GraphQL cannot expose a oneof as a union

Found with the Quarkus pet store sample. The oneof `Pet.kind` is a sealed interface component (`kind$`)
that recordbuf marks `@JsonIgnore`, so SmallRye leaves it out of the `Pet` type: the schema has no
`kind` field, and `Dog`, `Cat` and `Bird` are not types at all. Exposing it would need a union, and
SmallRye builds one only from a marker interface annotated `@Union` (the annotation's target is `TYPE`),
and a `@oneOf` input only from `@OneOf` on the input type. Both annotations belong on the Java type,
which here is generated, so the Quarkus sample does not expose `kind` and the scenarios that query it
(`... on Dog { breed }`) or send the `@oneOf` `kind` input are disabled.

## SmallRye GraphQL cannot serve federation for generated records

Found with the Quarkus pet store sample. SmallRye's federation support is annotation-driven: `@Key` on
the Java type and `@Resolver` on a method, with federation switched on by configuration. recordbuf
generates the records, which carry no such annotations, so the sample has no `_entities` or `_service`
field and no `@key` in its SDL, and the federation scenario is disabled in the Quarkus binding. (The
other samples get federation from the generated schema and `RecordbufGraphQl.federated`, which a
code-first server does not use.)

## Quarkus's gRPC server needs a PrototypeMarshaller

Found with the Quarkus pet store sample. Quarkus 4 serves gRPC with Vert.x's gRPC server (the
`io.vertx.grpcio` bridge) and offers no grpc-java server, and the bridge casts every method's marshaller
to `io.grpc.MethodDescriptor.PrototypeMarshaller` to read a protobuf-java message prototype from it (for
gRPC JSON). `RecordbufGrpc`'s marshallers are plain `Marshaller`s over records, so a recordbuf
`BindableService` stops the server at startup with a `ClassCastException` in `BridgeMessageDecoder`. The
prototype is read with a cast to `MessageLite` and used only for JSON, so a marshaller that implements
`PrototypeMarshaller` and answers `null` is enough for the binary wire format. The sample works around it
in `grpc/VertxMarshallers`, which rebuilds each service definition with wrapped marshallers (and
`grpc/GrpcBindings`, because the generated `bindService()` is final and Quarkus rejects any other
`BindableService` bean). Every Quarkus 4 adopter of recordbuf's gRPC stubs hits this; the fix belongs in
`RecordbufGrpc`: make its marshallers `PrototypeMarshaller`s.

## Quarkus's gRPC server fails an undecodable request with INTERNAL

Found with the Quarkus pet store sample. A request whose bytes decode to an invalid record (a `string`
field with a UUID `java_type` holding `not-a-uuid`) makes `RecordbufGrpc`'s marshaller throw a
`StatusRuntimeException` with `INVALID_ARGUMENT`. grpc-java's server turns an exception from `parse` into
`UNKNOWN` (which the shared `GrpcScenarios.unparseableIdOnTheWireFailsTheCall` and
`unparseablePetIdInAnOrderFailsTheCall` assert), but Vert.x's gRPC server does not catch it at all: it logs
"Uncaught exception received by Vert.x" and resets the stream, so the client sees `INTERNAL`. The call
still fails and nothing is stored; only the status code differs, and the marshaller cannot choose it, so
the two scenarios are disabled in the Quarkus binding.
