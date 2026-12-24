# Known findings not in the gap ledger

Generator findings from building the compatibility suite that are not protobuf constructs. The
[gap ledger](../fixtures/src/test/resources/golden/gap-ledger.md) cannot carry them: its rows
name constructs of the vendored `test_messages_proto3.proto` and conformance scenarios, and each
row needs a `GAP(<id>)` marker in a proto. Each finding below is a recordbuf option or converter
behaviour, so it is listed here until it is fixed.

## Some Jakarta constraints are not mirrored

`(recordbuf.constraints)` has no validation groups and none of the less common built-ins (`Digits`,
`DecimalMin`/`DecimalMax`, `Negative`, `AssertTrue`/`AssertFalse`).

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

## Quarkus's gRPC server fails an undecodable request with INTERNAL

Found with the Quarkus pet store sample. A request whose bytes decode to an invalid record (a `string`
field with a UUID `java_type` holding `not-a-uuid`) makes `RecordbufGrpc`'s marshaller throw a
`StatusRuntimeException` with `INVALID_ARGUMENT`. grpc-java's server turns an exception from `parse` into
`UNKNOWN` (which the shared `GrpcScenarios.unparseableIdOnTheWireFailsTheCall` and
`unparseablePetIdInAnOrderFailsTheCall` assert), but Vert.x's gRPC server does not catch it at all: it logs
"Uncaught exception received by Vert.x" and resets the stream, so the client sees `INTERNAL`. The call
still fails and nothing is stored; only the status code differs, and the marshaller cannot choose it, so
the two scenarios are disabled in the Quarkus binding. Quarkus 4 offers no way around it: it serves gRPC
only through Vert.x on the HTTP server's port, and its configuration has no separate grpc-java server to
switch to (checked in `quarkus-grpc` 4.0.1). It closes when Vert.x or Quarkus maps the exception's status.

## Jackson 3.2 and later skip a oneof's discriminator when reading

Found by running the suite on newer Jackson versions. A record hides the component of a oneof whose members are
used directly (`@JsonIgnore Choice choice`), and its creator reads the discriminator from the JSON property of the
same name (`"choice": "name"`). From 3.2.0 on, databind also skips an incoming property that has the name of an
ignored component when the record keeps unknown properties, unless the creator parameter was renamed, which it
sees only for code compiled with `-parameters`.

Valid JSON reads the same, because the member that is present decides. What is lost is the check that the
discriminator agrees with it: `{"name": "blue", "choice": "count"}` is accepted. Two members at once still fail.

Ways around it cost more: a write-only component without `@JsonIgnore` shows up in what SmallRye GraphQL and
Micronaut OpenAPI derive from the record, and reading the discriminator as an alias renames an input field of
SmallRye GraphQL. `AllCasesOneofTest` leaves the affected inputs out on 3.2 and later. It closes when databind
keeps a property that a creator names explicitly.

## grpc-java 1.86.0 hangs the Spring sample's network-channel scenarios

Found by Dependabot #102 (grpc 1.84.1 to 1.86.0). The petstore Spring sample's
`SpringGrpcScenariosTest` never completes: a blocking `createPet` call parks forever in
`ClientCalls$ThreadlessExecutor.waitAndDrain`, no client-side gRPC threads ever start, and the
server's NIO workers stay idle. The same test passes in seconds on 1.84.1. The in-process
`GrpcApiTest`, `GrpcReflectionTest`, the Micronaut sample's gRPC scenarios, and
`:recordbuf-grpc:test` all pass on 1.86.0, so the break is the pairing of grpc 1.86.0 with
spring-grpc 1.1.2 (Spring Boot 4.2.1 manages grpc-java 1.84.1; the sample resolves 1.86.0
through `:recordbuf-grpc`'s `api` dependencies, which win conflict resolution).
Disabling the new Pick First Leaf load balancer (`GRPC_EXPERIMENTAL_ENABLE_NEW_PICK_FIRST=false`)
does not help. The root catalog therefore stays at 1.84.1, the version Spring Boot manages,
and Dependabot ignores `io.grpc:* >= 1.85` until Spring moves. It closes when spring-grpc or
Spring Boot ships a grpc-java version the sample passes with.
