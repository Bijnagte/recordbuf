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

## SmallRye GraphQL reads a oneof input flat

Found while building the Quarkus pet store sample (Quarkus 4.0.1, SmallRye GraphQL 3.0.0.Beta9; the
schema-building code is the same in 3.0.0 final and on `main`). Formerly "SmallRye GraphQL cannot take `Pet` as an
input type": `createPet` and `updatePet` took a `Pet` then, and were missing from the Quarkus schema. Since the pet
store moved to views (2026-12) they take `PetData` and `UpdatePetRequest`, and both are in the schema, as
`createPet(input: PetDataInput!)` and `updatePet(input: UpdatePetRequestInput!)`. What still keeps the shared
scenarios from passing is the shape of the oneof in those inputs.

How SmallRye reads an input type: `InputTypeCreator.findCreator` takes a public constructor or a public static
factory annotated `@JsonCreator` (or `@JsonbCreator`), or a record's public canonical constructor, and
`addFields` makes one input field for every parameter of that creator.
`FieldCreator.createFieldForParameter` never asks whether the field is ignored (`@Ignore` and `@JsonIgnore`
are not read, as the output path reads them). At runtime SmallRye binds the value with its own plain Jackson
mapper, which has to accept the shape. SmallRye passes an explicit `null` for every input field the client
omitted.

- **The creator used to carry the carriers (closed).** The generated `fromJson` was package-private, so SmallRye
  fell back to the canonical constructor and made `jsonExtras`, `unknownFields` and the oneof holder `kind$` into
  input fields (`type UnknownFields not found in schema`; `Name must be non-null, non-empty and match
  [_A-Za-z][_0-9A-Za-z]* - was 'kind$'`). `carrier_java_annotation` with `@Ignore` could not help: `@Ignore` cannot
  target a constructor parameter. Closed by the generator: `fromJson` is a public static `@JsonCreator` with no
  `jsonExtras` parameter (Jackson still captures unknown properties through the component's `@JsonAnySetter`), so
  a record with no `@Key` becomes an input type without any annotation.
- **`@Key` was on the same class (closed by views).** SmallRye derives `type Pet` and `input PetInput` from the
  one Java class and copies the class's directive annotations onto both (`InputTypeCreator.create` reads
  `Annotations.getAnnotationsForClass`, and `Directives.buildDirectiveInstances` throws when the directive's
  locations do not include `INPUT_OBJECT`). `@Key` is `@Directive(on = {OBJECT, INTERFACE})`, so
  `createPet(Pet input)` stopped the Quarkus build with `Directive instance: 'io.smallrye.graphql.api.federation.Key'
  assigned to '...Pet' cannot be applied. The directive is allowed on locations '[INTERFACE, OBJECT]' but on
  'INPUT_OBJECT'`. `PetData` and `UpdatePetRequest` carry no `@Key` (only the `Pet` and `Order` entities do), so
  the mutations no longer take the entity.
- **The oneof is flat (open).** A creator's parameters are the input fields, and the JSON creator takes the oneof
  as the flat JSON shape: the discriminator `kind: String` and one field per member. `PetDataInput` is `{ name:
  String! priceCents: BigInteger! status: PetStatus tags: [String] kind: String dog: DogInput cat: CatInput bird:
  BirdInput }`, not the shared scenarios' `kind: { dog: { ... } }`, and it is no `@oneOf`: two members set pass
  GraphQL validation and fail later, in the creator. A sealed interface cannot be a SmallRye input type, so there
  is no creator parameter that produces `PetDataKindInput @oneOf`. A flat input with one member set (`dog: {
  ... }`, with or without `kind: "dog"`) creates and updates a pet (`QuarkusGraphQlTest`).
- **A binding failure has no input path (open).** When the creator throws (two members set, a malformed `id` in
  `UpdatePetRequestInput`, or no `id`, since the omitted field arrives as an explicit `null` for the required
  `PetId` view), SmallRye reports `argument 'input' with value '...' is not a valid 'Unknown Scalar Type
  [...UpdatePetRequest]'` as a `ValidationError`, with no `input.id` and no `BAD_REQUEST`.
  `PetDataInput.priceCents` is also `BigInteger!`: `PetData.fromJson` takes the proto3 `int64` as a primitive
  `long`, which SmallRye makes non-null, so a `createPet` without `priceCents` fails GraphQL validation (the
  composite `UpdatePetRequest.fromJson` takes a boxed `Long`, so its `priceCents` is nullable).

So the shared scenarios whose subject is `createPet` or `updatePet`
(`createPetReadsTheInputIntoTheRecordTheServiceStores`, `updatePetChangesASeededPetAndALaterQuerySeesIt`,
`updatePetWithAMalformedIdNamesTheInputPath`, `createPetWithTwoKindsSetIsRejectedByOneOf`) are still disabled in
the Quarkus bindings: each sends `kind` as a `@oneOf` object. What would close it is an input type for the oneof
(a generated `@OneOf` input record for `kind`, which recordbuf does not generate) and a SmallRye binding error that
carries the input path.

Dedicated request messages were spiked and not adopted (2026-12, before views). Moving the oneof into its own
message (`PetKindChoice { oneof kind { ... } }`) with SmallRye `@OneOf` added through `java_annotation` lets Quarkus
pass create, update and the two-kinds scenario, but the schema-first samples then generate a doubly nested `kind:
{ kind: { dog } }` input, so the shared query shape needs a generator change first: emit a message that holds
only a oneof directly as an `@oneOf` input, with a marker so the runtime `Inputs` reader flattens it. It was judged
not worth the scenarios it would enable.

## SmallRye GraphQL cannot bind a `Map` field of a record input type

Found with the Quarkus pet store sample (SmallRye GraphQL 3.0.0.Beta9, still true in 3.0.0 final). A GraphQL
`Map` input field is a list of `{key value}` entries that SmallRye's default map adapter turns into a `Map`; it
sets the adapted value on the bound object by reflection after the JSON round trip
(`ArgumentHelper.correctComplexObjectFromMap`). A record's fields are final, so `Field.set` throws and SmallRye
fails the request with `Failed to set deferred map field: attributes` (the client sees `System error`). It
affects `PlaceOrderRequest.attributes`: a `placeOrder` mutation that sends `attributes` fails, while one without
`attributes` binds. Fixed on SmallRye `main`, which rebuilds a record through its canonical constructor
(`ArgumentHelper.applyDeferredMapFieldsToRecord`); no release has it yet. The sample offers `placeOrder` and the
shared scenario that sends `attributes` (`placeOrderTakesPetIdsAndAttributesAndResolvesThePetsEdge`) is disabled
in the Quarkus bindings. It closes when Quarkus takes a SmallRye release with that fix.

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
proto generated by `generateTestRecordbuf` produced a `<Nested>AvroConverter` that referenced a
`<Nested>Avro` class the test source set did not contain, so the fixture turns Avro off for that
file. Not yet investigated: it may be specific to how the Avro twin is generated for the test source
set rather than to nesting.

## A field named `tag` does not compile

Found while building the view fixtures. The generated codec's decode loop reads each wire tag into a
local `int tag`, and a message field named `tag` gets a decode local of the same name, so the codec
declares `tag` twice and fails to compile. Generation succeeds. The generator should give its own
locals names a proto field cannot take, as the Jackson oneof component does with a `$` suffix.

## The Avro bridge skips a message whose fields reach another proto package

Found while building the view fixtures. A message with a field typed as a message from another proto
package (`identity.proto`'s `Holder`, or a composite flattening a view declared in another package)
gets no Avro specific record or converter, and generation reports nothing. The view fixtures keep
`view_far.proto` in `view.proto`'s package so `Line` has Avro goldens. The bridge should either
support the cross-package reference or fail generation with a clear message.

## Unknown varint fields are labelled `I32` in Avro JSON

The runtime `WireType` enum names wire type 0 (varint) `I32`, while protobuf's own `I32` is wire
type 5 (fixed 32-bit). Values round-trip because both directions use the same enum, but the name
reaches users through the Avro `unknownFields` entries, for example `"wireType" : "I32"` in
`golden/combined/unknown-*.avro.json`. Renaming it to `VARINT` changes public API and those frozen
goldens, so it needs a reviewed change of its own.
