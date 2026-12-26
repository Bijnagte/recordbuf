# Micronaut Serde instead of Jackson databind (experimental)

Can the Micronaut sample serve the generated records through
[Micronaut Serialization](https://micronaut-projects.github.io/micronaut-serde/latest/guide/) (compile-time
bean introspection, no reflection) instead of `micronaut-jackson-databind` plus recordbuf's
`RecordbufJsonModule`? **Yes, for the REST and GraphQL surface the pet store uses**, with one
generator switch, `micronaut_serde=on` (experimental), and no source rewriting in the sample. It is not yet a
replacement for the Jackson module: the pet store proto happens to avoid every type the module has
special serializers for, and recordbuf has no Serde counterpart of those yet (see "What remains").

The default build is unchanged. Serde is an opt-in variant, `-Pserde`. Findings are from Micronaut
platform 5.2.9 (Micronaut Serde 3.2.6) against the recordbuf in this repository, 2026-12.

An earlier spike of this page could only run Serde by compiling a rewritten copy of the generated
records, with three annotations stripped and two more edits made by a Gradle task. `micronaut_serde=on` makes the
generator emit that shape itself, and the task, the `-PserdeAsIs` flag and the hand-written
`@SerdeImport` list are gone.

## Run it

```bash
# REST and event scenarios (the shared suite), with Serde as the server's JSON codec
./gradlew -Pserde test --tests '*RestScenariosTest' --tests '*EventScenariosTest' --console=plain

# Every test in the sample (REST, events, gRPC, GraphQL incl. federation and subscriptions)
./gradlew -Pserde test --console=plain

# Run the app on Serde
./gradlew -Pserde run
```

The Serde variant is an experiment and is not part of `check` or the root build: only the default build
runs there. A `-Pserde` test run fails like any other when a scenario fails, and the report
(`build/reports/tests/test/index.html`) lists it. Without `-Pserde` nothing changes:
`./gradlew spotlessApply build` is the default Jackson build, 50 tests, green.

What `-Pserde` switches (all in `build.gradle.kts`, plus `src/serde/java`):

| | default | `-Pserde` |
|---|---|---|
| JSON codec | `micronaut-jackson-databind` (Jackson 3) | `micronaut-serde-jackson` + `micronaut-serde-processor` |
| `RecordbufJsonModule` bean (`config/JsonConfig`) | registered | left out (`@Requires(notEnv = "serde")`; tests and `run` get `micronaut.environments=serde`) |
| generated records | as generated | generated with `micronautSerde = true` (see "The `micronaut_serde=on` switch") |
| extra sources | none | `src/serde/java` (enum and `JsonNode` Serdes, the exception handler), and `src/serde/proto` with `src/serdeTest/java` (sealed messages) |

The scenario *client* is unaffected: `ScenarioJson` in the test JVM is its own Jackson mapper with
`RecordbufJsonModule`, so every scenario also checks that Serde's output is readable by recordbuf's
Jackson module and the reverse.

## Result

Full test run with `-Pserde` (generated with `micronaut_serde=on`, nothing rewritten):

| Variant | Passed | Failed |
|---|---|---|
| `-Pserde` | 50 of 50 | none |

The previous spike needed two simulated recordbuf edits for 41 of 41 and got 40 of 41 without them
(`unknownJsonPropertiesAreAcceptedAndKept` failed). Both edits are now generator output.

The pet store is built on views (`Pet` flattens `PetId`, `PetData` and `PetMetadata`), so this run
is also the first of a flat composite under Serde. Serde reads a flat `Pet`, `UpdatePetRequest` or
`OrderStatusChange` (the advance endpoint's body, from which the controller builds the
`AdvanceOrderRequest` with the path id) through the generated `fromJson` creator, which takes every view's fields flat
and the JSON extras as an `@JsonAnySetter` creator parameter, and writes it through the flat
accessors, the same way it reads and writes a message without views. Nothing in the generator or the
glue had to change for it. Probed against the running app in both modes (create, `PUT`, `GET`, place,
advance, the event log), Serde writes the same flat JSON as Jackson, members and values alike, except
for member order: Serde writes the JSON extras first and orders some flat properties differently
(a `Pet`'s oneof after `updatedAt`, an `OrderEvent`'s `id` last). JSON readers, recordbuf's Jackson
module among them, do not depend on member order.

The 14 gRPC scenarios, 13 GraphQL scenarios (queries, mutations, federation, the graphql-ws
subscription), the sample's own `GraphQlSubscriptionWatcherTest` (2), `GrpcWatcherTest`, `SessionClosuresTest` (4) and `GrpcReflectionTest` do not
depend on the Serde shape of the records: gRPC never touches Micronaut's JSON, and GraphQL reads and
writes only the request and response envelope (maps and lists) through Micronaut's `JsonMapper`; the
records themselves reach graphql-java through the data fetchers. App startup is fine (about 0.4 s).

### REST and event scenarios

Per scenario class: `MicronautRestScenariosTest` 12 of 12, `MicronautEventScenariosTest` 3 of 3,
`MicronautGrpcScenariosTest` 14 of 14, `MicronautGraphQlQueryScenariosTest` 3 of 3,
`MicronautGraphQlMutationScenariosTest` 8 of 8, `MicronautGraphQlFederationScenariosTest` 1 of 1,
`MicronautGraphQlSubscriptionScenariosTest` 1 of 1, `GraphQlSubscriptionWatcherTest` 2 of 2,
`GrpcWatcherTest` 1 of 1, `SessionClosuresTest` 4 of 4, `GrpcReflectionTest` 1 of 1.

| Scenario | Result | Why |
|---|---|---|
| `RestScenarios.createdPetComesBackAsJsonWithDiscriminatorAndIsoTimestamp` | pass | The oneof is written and read through the generated `@JsonCreator` and `@JsonProperty` accessors, `Instant` is ISO (`ISO_INSTANT` prints 0/3/6/9 digits like proto3 JSON), `UUID` is its text form. |
| `listUpdateAndDelete` | pass | Round trip of a `Pet` with a `Cat` oneof. |
| `malformedBodyIsABadRequest` | pass | `JsonSyntaxException`, handled by the existing handler. |
| `blankNameIsRejectedWithItsFieldName` | pass | Hibernate Validator, same as Jackson. |
| `negativePriceIsRejectedWithItsFieldName` | pass | Same. |
| `unparseableValueIsRejectedWithItsFieldName` | pass | Needs `SerdeExceptionHandler`: a Serde failure is a `ConversionErrorException`, not a `JacksonException`. The field comes from `SerdeException.getPath()`. |
| `orderWithoutPetsIsRejected` | pass | Validator on `petIds`. |
| `orderWithAPetIdThatIsNotAUuidIsRejectedWithItsFieldName` | pass | Same handler. The id is inside a `PetId` in a list, so Serde's path is the `id` property, the list element and the `petIds` property, innermost first; the handler folds the element into its property to name `petIds[0].id`. |
| `advancingAnOrderReturnsItWithTheNewStatus` | pass | The enum is read by name. |
| `advancingAnUnknownOrderIsNotFound` | pass | |
| `orderPetIdsAreIdObjectsInJson` | pass | `List<PetId>` is written as one `{"id": ...}` object per pet. |
| `unknownJsonPropertiesAreAcceptedAndKept` | pass | `jsonExtras` carries no `@JsonIgnore` under `micronaut_serde=on`, so Serde writes the any-getter; it reads the extras through the creator parameter (it needs a `Serde<JsonNode>`, see Glue). |
| `EventScenarios.placedOrderShowsUpAsADecodedEvent` | pass | `OrderEvent` with a nested `Order`. |
| `EventScenarios.orderRejectedOverRestIsNotLogged` | pass | |
| `EventScenarios.orderRejectedOverGraphQlIsNotLogged` | pass | |

### Behaviour the scenarios do not cover

Found by probing the running app in both modes with the same requests (`curl`, diffed), when the shape was still hand-patched; the `micronaut_serde=on` output is the same shape. Only the
rows marked "differs" matter; the rest were identical.

| Input | Jackson + `RecordbufJsonModule` | Serde |
|---|---|---|
| missing or `null` name, bad `size`/`min` | 400 `Invalid request` | same |
| `priceCents` as `"123"` or `12.0` | accepted | same |
| oneof: two members, discriminator naming an absent or unknown member | 400 "Malformed request body" | same (through the creator's `IllegalArgumentException`) |
| oneof member without a discriminator | accepted | same |
| enum given by number (`"status": 1`) | accepted | **differs**: rejected. Fixed with a `Serde` bean per enum (`ProtoEnumSerdes`). |
| unknown enum name | 400, violation on `status` | 400, violation on `status`; message text differs |
| `"tags": null` | accepted (empty list) | accepted: `micronaut_serde=on` marks the creator's repeated and map parameters `@Nullable`. |
| `"tags": "x"` (single value for an array) | accepted | **differs**: 400. Micronaut's Jackson mapper turns on `ACCEPT_SINGLE_VALUE_AS_ARRAY`; Serde has no such switch. Not fixed. |
| unparseable `Instant`/`UUID` | 400, `invalid value:` / `type mismatch:` | 400, always `type mismatch:`; message text differs |
| a JSON property named `unknownFields` | ignored (the carrier is `@JsonIgnore`) | **differs**: it lands in `jsonExtras` |
| `Instant` output | ISO-8601, 3/6/9 fraction digits | identical |
| `byte[]` | base64 (`JsonBytes`) | **differs**: `[1,2,3]`, the plain array. The pet store has no `bytes` field, so no scenario sees it. |

## Glue

All of it is sample code: `build.gradle.kts` (it sets `micronautSerde = true`) and `src/serde/java`.

1. **Introspection metadata: nothing to write.** The earlier spike listed a `@SerdeImport` per
   generated type. The generated `@JsonClassDescription` makes Serde's annotation processor
   introspect every message record (checked: a `$Pet$Introspection` bean exists for each of them),
   so the list is gone. The `PetData.Kind` sealed interface needs no import: the pet store's oneof has
   identity members, so the `kind` component is `@JsonIgnore` and the oneof is carried by the flat
   `kind`/`dog`/`cat`/`bird` accessors (on `Pet` too, which flattens `PetData`). The enums are covered by their own `Serde` beans (item 3).
2. **`SerdeExceptionHandler`** (`rest`, same package as `RestExceptionHandler`, whose
   `malformedBody` became package-private). A body Serde rejects is Micronaut's
   `ConversionErrorException`; the handler finds a `RecordViolationException` in its cause chain
   (a record constructor) or a `SerdeException` with a path (a bad value), and answers with the same
   400 `Invalid request` problem body as the Jackson handlers. It builds the violation with
   recordbuf's own `ViolationCollector`/`RecordPath`, the way `JsonViolations` does for Jackson.
   This is what a `SerdeViolations` in recordbuf would replace (see "What remains").
3. **`ProtoEnumSerdes`**: a `Serde` per enum that writes the name and reads a name or a number.
4. **`JsonNodeSerde`**: a `Serde<tools.jackson.databind.JsonNode>`, because `jsonExtras` is a
   `Map<String, JsonNode>` and Serde does not know Jackson trees. It goes through plain Java values.
5. `JsonConfig` got `@Requires(notEnv = "serde")`, `RestExceptionHandler.malformedBody` lost its
   `private`. Neither changes the default build.

## The generated annotations against Serde's supported-annotation table

Micronaut Serde documents which Jackson annotations it accepts
([Jackson annotations](https://docs.micronaut.io/4.10.x/serde/#serde-jacksonAnnotations); that page
is for Micronaut 4.10.x, but the blockers below reproduce on the Serde version this sample
uses). Counted over the fixtures' generated output with the switch **off**, and what `micronaut_serde=on` does about it:

| Annotation in the default output | Count | Serde | `micronaut_serde=on` |
|---|---|---|---|
| `@JsonProperty`, `@JsonCreator`, `@JsonAlias` | 1466 / 109 / 4 | Supported | kept |
| `@JsonInclude(NON_NULL)` | 112 | Supported (only `contentFilter`/`valueFilter` are not) | kept |
| `@JsonAnyGetter` / `@JsonAnySetter`, `@JsonUnwrapped` | 112 / 221, 10 | Supported except the `enabled` member, which recordbuf does not use | kept, except `@JsonUnwrapped` on a oneof (below) |
| `@JsonIgnore` | 240 | `value` is not read, so it also hides the any-getter on `jsonExtras` | left off `jsonExtras`, kept elsewhere |
| `@JsonSerialize` / `@JsonDeserialize` with `using=`, `contentUsing=`, `keyUsing=` | 57 / 51 / 36 / 36 / 6 / 5 | **Compile error**: only `as` is supported | omitted |
| `@JsonSetter(nulls = …)` | 106 | **Compile error**: `nulls`/`contentNulls` are not supported | omitted |

recordbuf emits none of the annotations Serde rejects outright (`@JsonFormat(shape)`,
`@JsonRawValue`, `@JsonIdentityInfo`, `@JsonKey`, `@JsonEnumDefaultValue`). A `@SerdeImport` mixin
cannot replace the omission: a mixin adds annotations, the originals still go through the processor.

## The `micronaut_serde=on` switch

Plugin parameter `micronaut_serde=on` (CLI `--micronaut-serde`; default off; no file option, since the codec is a build
decision; it changes nothing for a file with `recordbuf.jackson = false`). With it off the generated
sources are byte-identical to before (checked by diffing the fixtures' generated trees). With it on,
the Jackson surface changes in six places, all in `RecordSourceMapping`:

1. **No serializer attributes.** No `@JsonSerialize`/`@JsonDeserialize` with `using`, `contentUsing` or
   `keyUsing` (temporals, `bytes`, `FieldMask`, `Empty`, `uint32`/`uint64` wrappers, `java_type`
   formats, map keys and values, oneof members), and no `@JsonSetter(nulls = AS_EMPTY)` on primitives.
   Those formats are then whatever Serde does by default; the proto3 JSON rules are item 5 below.
2. **`@JsonClassDescription` on every message record** (nested ones too): the first sentence of the
   proto comment, or "The <Name> message." Serde treats a type carrying it as serializable, so no
   `@Serdeable` (a Micronaut type on the generated code's classpath) and no `@SerdeImport` list is needed. It
   needs `micronaut-serde-processor` to run over the generated sources, as in this sample.
3. **`jsonExtras` without `@JsonIgnore`.** Serde reads `@JsonIgnore` as "ignore this property" and
   drops the any-getter with it. The shape chosen: the component keeps `@JsonAnyGetter @JsonAnySetter
   @Nullable` and nothing else, no extra getter. Jackson itself is fine with it: with the old
   `@JsonIgnore` the annotation only kept the component from also being a regular property, and the
   any-getter/any-setter annotations already do that (probed with Jackson 3 and `RecordbufJsonModule`
   on a serde-shaped `Order`: the extras are written flat, no `jsonExtras` key appears, and the JSON
   round-trips). The `unknownFields` carrier keeps its `@JsonIgnore`.
4. **`@Nullable` on the JSON creator's repeated and map parameters.** Serde treats an unmarked
   creator parameter as non-null, so `"tags": null` was a 400. The record components stay non-null
   (the compact constructor turns null into an empty collection); the creator gets
   `@SuppressWarnings("NullAway")`, as it already does for `not_null` fields.
5. **Oneofs are written through member getters.** Not on the original list, found while probing a
   oneof of scalars: an unwrapped oneof component has a sealed interface for its type, which Serde cannot
   introspect (`No serializable introspection present for type LabelValue`). Under `micronaut_serde=on` every oneof
   is handled the way identity oneofs already are: the component is `@JsonIgnore`, and each member
   gets its own `@JsonProperty` getter, with the discriminator and creator unchanged. The probe then
   round-tripped `{"name":"n","choice":"label","label":"L"}`. The pet store's oneof already was an identity
   oneof, so no scenario covers the new shape; the generator test does.
6. The wrapper records inside a oneof carry no `@JsonClassDescription`: they are not bound by Serde.

## What remains

Not done by the switch, in order of how much each blocks:

1. **A Serde counterpart of the module: a `recordbuf-json`-sibling artifact of `Serde` beans** (a
   Micronaut library, built with the Micronaut annotation processors so the beans are discovered).
   With the serializer attributes gone, every format below is whatever Serde does by default, which is not
   proto3 JSON: enums by name or number, `bytes` as base64 (the generated type is recordbuf's `Bytes`
   in a oneof, which Serde cannot introspect), 64-bit and unsigned integers as strings (read as string
   or number), `Duration` (`"1.5s"`), `FieldMask`, `Struct`/`Value`/`ListValue`/`Any`/`Empty`,
   `NaN`/`Infinity` floats, the `FormatRegistry` formats (a user-registered format would otherwise be
   bypassed), and the unknown-property policy. The Jackson module is the reference for each; the golden
   matrix would need a Serde adapter next to the five `GoldenFormat`s. The sample hand-writes the two
   it needs (`ProtoEnumSerdes`, `JsonNodeSerde`).
2. **A `SerdeViolations.from(SerdeException)`** next to `JsonViolations`, so every framework answers
   a bad field with the same violation. `SerdeException.getPath()` carries the property and the
   collection index, so the path translation is feasible; the exception text is different. The sample
   hand-writes it in `SerdeExceptionHandler`.
3. **`Map<String, tools.jackson.databind.JsonNode>` for `jsonExtras`** ties the records to Jackson 3
   even when Jackson is not the codec (hence `JsonNodeSerde`). A `Map<String, Object>` or a recordbuf
   type would do for both.
4. **Decide what "same JSON" means** where Micronaut's Jackson defaults are wider than Serde
   (a single value for an array property) and where Serde is looser (a property named
   `unknownFields`).
5. **Oneofs with inline members** (`recordbuf.json_oneof_style`). A creator can only read the set member once it
   knows the discriminator, and Serde gives it no mapper to do that with, so the JSON of such a message fails with an
   error. The pet store uses the default style. A [sealed message](https://bijnagte.github.io/recordbuf/features/sealed/)
   has the same JSON and does work, because Serde picks its record by the discriminator. `SealedSerdeTest`, part of
   the `-Pserde` build, covers it. Its GraphQL inputs cannot be read by recordbuf's `Inputs` in this mode.

## Recommendation

Keep Jackson databind as the sample's default. It is the only codec that carries the full proto3 JSON
contract today (`bytes`, 64-bit and unsigned integers, `Duration`, `FieldMask`, `Struct`, …) and it
needs none of the glue above.

Serde is worth the feature only if a user wants Micronaut without reflection (native
image, or Micronaut's `micronaut-serde` stack). The spike shows the shape is viable, and `micronaut_serde=on`
now covers the generator half of it (the old items 1 to 4, plus oneofs). What is left is item 1 under
"What remains": a second implementation of every proto3 JSON rule plus a second set of goldens, and
recordbuf's `json` module would not be reused. Build it per type as users need it, starting with the
enum and `bytes` serdes; `SerdeViolations` is small and can go first.
