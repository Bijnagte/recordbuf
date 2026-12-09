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

Found while building the Quarkus pet store sample (Quarkus 4.0.1, SmallRye GraphQL 3.0.0.Beta9), and
still true with the recordbuf annotation options (`carrier_java_annotation`, `java_annotation`,
`oneof_java_annotation`) on the sample's own copy of the proto. A `@GraphQLApi` method that takes a
generated record as an argument (`createPet(Pet input)`, `placeOrder(PlaceOrderRequest input)`) stops
the application at startup: SmallRye fails with `type UnknownFields not found in schema` (or, for a
record with a oneof, `Name must be non-null, non-empty and match [_A-Za-z][_0-9A-Za-z]* - was 'kind$'`).
Cause: SmallRye reads a record's input fields from the canonical constructor's parameters, and for a
constructor parameter it never asks whether the field is ignored (read from the 3.0.0.Beta9 bytecode:
`FieldCreator.createFieldForParameter` does not call `IgnoreHelper`, as the output path does). So the carriers (`jsonExtras`, `unknownFields`,
the oneof holder `kind$`) become input fields whatever marks them:

- `@JsonIgnore` (which recordbuf already writes) sits on the component's field and accessor, not on the
  constructor parameter, and SmallRye's input path does not read it.
- `carrier_java_annotation = "org.eclipse.microprofile.graphql.Ignore"` writes `@Ignore` on every carrier
  component, and the sample's build ran with it to check. `@Ignore` has `@Target({FIELD, METHOD})`, so
  Java copies it to the field and accessor and never to the constructor parameter; and
  SmallRye's input path would not consult it on the parameter either. The startup failure is unchanged, and the output
  types already left the carriers out through `@JsonIgnore`, so the option bought nothing here and the
  sample's proto does not carry it.

A second, independent blocker for `Pet`: SmallRye applies a type's directive annotations to its input
type as well, so a record that is both an output and an input type fails at startup with `Directive
instance: 'io.smallrye.graphql.api.federation.Key' assigned to '...Pet' cannot be applied. The directive
is allowed on locations '[INTERFACE, OBJECT]' but on 'INPUT_OBJECT'`. `Pet` needs `@Key` (federation) and
is the input of `createPet` and `updatePet`, so it cannot be both. The `kind` input (`PetKindInput
@oneOf`) is a third: a sealed interface of records is not something SmallRye reads as a `@OneOf` input
object, and it could not be tried behind the first failure.

The sample therefore serves no mutation that takes a record: `createPet`, `updatePet`, `placeOrder` and
`advanceOrder` are missing from its schema, and the shared scenarios whose subject is one of those
mutations (`GraphQlMutationScenarios` but for `deletePet`, including the `@oneOf` one, and
`EventScenarios.orderRejectedOverGraphQlIsNotLogged`, which sends a rejected `placeOrder` over GraphQL) are
disabled in the Quarkus bindings. The scenarios that only need data (the queries, `deletePet`, the
subscription, federation) are not affected: the Quarkus target creates their data over REST through
`PetStoreFixtures`. The REST-seeded `QuarkusGraphQlTest` keeps the checks the suite lacks. What would
close it is on SmallRye's side (ignore a constructor parameter that is ignored on its field or marked
`@Ignore`/`@JsonIgnore`) or on the generator's (a creator SmallRye can pick that does not take the carriers; the canonical
constructor is the only one a record has).

The other SmallRye gaps this sample first logged (the `kind` union on output, and federation) are closed by
the annotation options; see the [sample's README](../samples/petstore-quarkus/README.md#annotating-the-proto-for-smallrye).

## Quarkus's gRPC server fails an undecodable request with INTERNAL

Found with the Quarkus pet store sample. A request whose bytes decode to an invalid record (a `string`
field with a UUID `java_type` holding `not-a-uuid`) makes `RecordbufGrpc`'s marshaller throw a
`StatusRuntimeException` with `INVALID_ARGUMENT`. grpc-java's server turns an exception from `parse` into
`UNKNOWN` (which the shared `GrpcScenarios.unparseableIdOnTheWireFailsTheCall` and
`unparseablePetIdInAnOrderFailsTheCall` assert), but Vert.x's gRPC server does not catch it at all: it logs
"Uncaught exception received by Vert.x" and resets the stream, so the client sees `INTERNAL`. The call
still fails and nothing is stored; only the status code differs, and the marshaller cannot choose it, so
the two scenarios are disabled in the Quarkus binding.

## A nested message in a test-source-set proto gets a dangling Avro converter

Found while adding the `java_annotations.proto` fixture. With the Avro bridge on, a nested message in a
proto generated by `generateTestProto` produced a `<Nested>AvroConverter` that referenced a
`<Nested>Avro` class the test source set did not contain, so the fixture turns Avro off for that
file. Not yet investigated: it may be specific to how the Avro twin is generated for the test source
set rather than to nesting.
