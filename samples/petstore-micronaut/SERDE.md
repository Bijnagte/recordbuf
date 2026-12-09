# Micronaut Serde instead of Jackson databind (spike)

Can the Micronaut sample serve the generated records through
[Micronaut Serde](https://micronaut-projects.github.io/micronaut-serde/latest/guide/) (compile-time
bean introspection, no reflection) instead of `micronaut-jackson-databind` plus recordbuf's
`RecordbufJsonModule`? **Mostly yes, today, without touching recordbuf** for the REST and GraphQL
surface the pet store uses, but only with a source rewrite step and three small recordbuf changes
that stand in for it. It is not yet a replacement for the Jackson module: the pet store proto
happens to avoid every type the module has special serializers for.

The default build is unchanged. Serde is an opt-in variant, `-Pserde`. Findings are from Micronaut
platform 5.2.9 (Micronaut Serde 3.2.6) against the recordbuf in this repository, 2026-12.

## Run it

```bash
# REST and event scenarios (the shared suite), with Serde as the server's JSON codec
./gradlew -Pserde test --tests '*RestScenariosTest' --tests '*EventScenariosTest' --console=plain

# Every test in the sample (REST, events, gRPC, GraphQL incl. federation and subscriptions)
./gradlew -Pserde test --console=plain

# Run the app on Serde
./gradlew -Pserde run

# The same, without the two edits that simulate recordbuf changes (see "Glue")
./gradlew -Pserde -PserdeAsIs test --console=plain
```

`-Pserde` test runs set `ignoreFailures = true`, so the build is green and the report
(`build/reports/tests/test/index.html`) lists every failure. Without `-Pserde` nothing changes:
`./gradlew spotlessApply build` is the default Jackson build, 41 tests, green.

What `-Pserde` switches (all in `build.gradle`, plus `src/serde/java`):

| | default | `-Pserde` |
|---|---|---|
| JSON codec | `micronaut-jackson-databind` (Jackson 3) | `micronaut-serde-jackson` + `micronaut-serde-processor` |
| `RecordbufJsonModule` bean (`config/JsonConfig`) | registered | left out (`@Requires(notEnv = "serde")`; tests and `run` get `micronaut.environments=serde`) |
| generated records | compiled as generated | compiled from a copy with some annotations removed (see Glue) |
| extra sources | none | `src/serde/java` |

The scenario *client* is unaffected: `ScenarioJson` in the test JVM is its own Jackson mapper with
`RecordbufJsonModule`, so every scenario also checks that Serde's output is readable by recordbuf's
Jackson module and the reverse.

## Result

Full test run in `-Pserde` mode:

| Variant | Passed | Failed |
|---|---|---|
| `-Pserde` (with the two simulated recordbuf edits) | 41 of 41 | none |
| `-Pserde -PserdeAsIs` (only changes that need no recordbuf change in principle) | 40 of 41 | `unknownJsonPropertiesAreAcceptedAndKept` |

The other 27 tests pass unchanged in both variants: 11 gRPC scenarios, 13 GraphQL scenarios
(queries, mutations, federation, the graphql-ws subscription) and the sample's own
`GraphQlSubscriptionWatcherTest` (2) and `GrpcReflectionTest`. gRPC
never touches Micronaut's JSON. GraphQL reads and writes only the request and response envelope
(maps and lists) through Micronaut's `JsonMapper`; the records themselves reach graphql-java
through the data fetchers, so Serde is not involved in them. App startup is fine (about 0.4 s).

### REST and event scenarios

"Serde (as is)" is the `-PserdeAsIs` variant; "Serde (+ simulated recordbuf edits)" is plain `-Pserde`.

| Scenario | Serde (as is) | Serde (+ simulated recordbuf edits) | Why |
|---|---|---|---|
| `RestScenarios.createdPetComesBackAsJsonWithDiscriminatorAndIsoTimestamp` | pass | pass | The oneof is written and read through the generated `@JsonCreator` and `@JsonProperty` accessors, `Instant` is ISO (`ISO_INSTANT` prints 0/3/6/9 digits like proto3 JSON), `UUID` is its text form. |
| `listUpdateAndDelete` | pass | pass | Round trip of a `Pet` with a `Cat` oneof. |
| `malformedBodyIsABadRequest` | pass | pass | `JsonSyntaxException`, handled by the existing handler. |
| `blankNameIsRejectedWithItsFieldName` | pass | pass | Hibernate Validator, same as Jackson. |
| `negativePriceIsRejectedWithItsFieldName` | pass | pass | Same. |
| `unparseableValueIsRejectedWithItsFieldName` | pass | pass | Needs `SerdeExceptionHandler`: a Serde failure is a `ConversionErrorException`, not a `JacksonException`. The field comes from `SerdeException.getPath()`. |
| `orderWithoutPetsIsRejected` | pass | pass | Validator on `petIds`. |
| `orderWithAPetIdThatIsNotAUuidIsRejectedWithItsFieldName` | pass | pass | Same handler; `petIds` is in the exception path. |
| `advancingAnOrderReturnsItWithTheNewStatus` | pass | pass | The enum is read by name. |
| `advancingAnUnknownOrderIsNotFound` | pass | pass | |
| `orderPetIdsAreStringsInJson` | pass | pass | `List<UUID>` is written as strings. |
| `unknownJsonPropertiesAreAcceptedAndKept` | **fail** | pass | `jsonExtras` is `@JsonIgnore @JsonAnyGetter @JsonAnySetter` on one component. Serde reads the extras through the creator parameter (it needs a `Serde<JsonNode>`, see Glue) but never writes them: it treats `@JsonIgnore` as "ignore this property" and drops the any-getter with it. The "simulated edit" removes the `@JsonIgnore`. A mixin cannot do it (below). |
| `EventScenarios.placedOrderShowsUpAsADecodedEvent` | pass | pass | `OrderEvent` with a nested `Order`. |
| `EventScenarios.rejectedOrdersAreNotLogged` | pass | pass | |

### Behaviour the scenarios do not cover

Found by probing the running app in both modes with the same requests (`curl`, diffed). Only the
rows marked "differs" matter; the rest were identical.

| Input | Jackson + `RecordbufJsonModule` | Serde |
|---|---|---|
| missing or `null` name, bad `size`/`min` | 400 `Invalid request` | same |
| `priceCents` as `"123"` or `12.0` | accepted | same |
| oneof: two members, discriminator naming an absent or unknown member | 400 "Malformed request body" | same (through the creator's `IllegalArgumentException`) |
| oneof member without a discriminator | accepted | same |
| enum given by number (`"status": 1`) | accepted | **differs**: rejected. Fixed with a `Serde` bean per enum (`ProtoEnumSerdes`). |
| unknown enum name | 400, violation on `status` | 400, violation on `status`; message text differs |
| `"tags": null` | accepted (empty list) | **differs** as is: 400, the creator parameter is not `@Nullable`. Fixed by the simulated edit. |
| `"tags": "x"` (single value for an array) | accepted | **differs**: 400. Micronaut's Jackson mapper turns on `ACCEPT_SINGLE_VALUE_AS_ARRAY`; Serde has no such switch. Not fixed. |
| unparseable `Instant`/`UUID` | 400, `invalid value:` / `type mismatch:` | 400, always `type mismatch:`; message text differs |
| a JSON property named `unknownFields` | ignored (the carrier is `@JsonIgnore`) | **differs** with the simulated edit: it lands in `jsonExtras` |
| `Instant` output | ISO-8601, 3/6/9 fraction digits | identical |
| `byte[]` | base64 (`JsonBytes`) | **differs**: `[1,2,3]`, the plain array. The pet store has no `bytes` field, so no scenario sees it. |

## Glue

All of it is sample code: `build.gradle` and `src/serde/java`. Nothing in recordbuf changed.

1. **`@SerdeImport` list** (`serde/SerdeConfig`). The records carry no `@Serdeable`, so one
   `@SerdeImport(X.class)` per generated type gives Serde introspection metadata: `Pet`, `Dog`,
   `Cat`, `Bird`, `Order`, `OrderEvent`, `OrderStatusUpdate`, `PlaceOrderRequest`,
   `AdvanceOrderRequest`. The `Pet.Kind` sealed interface needs no import: the `kind` component is
   `@JsonIgnore`, and the oneof is carried by the flat `kind`/`dog`/`cat`/`bird` accessors. The
   enums are imported through their own `Serde` beans instead (item 4).
2. **Compile a copy of the generated records without three annotations**
   (`stripUnsupportedJacksonAnnotations` in `build.gradle`; `compileJava` skips the generated
   directory and compiles the copy). Serde's annotation processor does not ignore Jackson
   attributes it does not know, it fails the compile:

   ```
   error: Annotation @JsonSerialize specifies attribute 'using'. Currently supported attributes include: [as]
   error: Annotation @JsonSetter specifies attribute 'nulls'. Currently supported attributes include: [value]
   ```

   so `@JsonSerialize(using = …)`, `@JsonDeserialize(using = …)` and `@JsonSetter(nulls = …)` are
   stripped. That is a hard blocker for importing the generated records as they are, and a
   `@SerdeImport` mixin cannot help (a mixin adds annotations, the originals still go through the
   mapper). For this pet store, dropping them loses nothing: they sit on `UUID` and `Instant`
   components, which Serde writes the same way anyway.
3. **`SerdeExceptionHandler`** (`rest`, same package as `RestExceptionHandler`, whose
   `malformedBody` became package-private). A body Serde rejects is Micronaut's
   `ConversionErrorException`; the handler finds a `RecordViolationException` in its cause chain
   (a record constructor) or a `SerdeException` with a path (a bad value), and answers with the same
   400 `Invalid request` problem body as the Jackson handlers. It builds the violation with
   recordbuf's own `ViolationCollector`/`RecordPath`, the way `JsonViolations` does for Jackson.
4. **`ProtoEnumSerdes`**: a `Serde` per enum that writes the name and reads a name or a number.
5. **`JsonNodeSerde`**: a `Serde<tools.jackson.databind.JsonNode>`, because `jsonExtras` is a
   `Map<String, JsonNode>` and Serde does not know Jackson trees. It goes through plain Java values.
6. **Two edits that stand for recordbuf changes** (only without `-PserdeAsIs`): in the copied
   sources, remove `@JsonIgnore` from the `jsonExtras` component, and put `@Nullable` on the
   repeated and map parameters of the generated `fromJson` creator.
7. `JsonConfig` got `@Requires(notEnv = "serde")`, `RestExceptionHandler.malformedBody` lost its
   `private`. Neither changes the default build.

What did **not** work: a `@SerdeImport(value = Pet.class, mixin = PetMixin.class)` mixin with
`@JsonIgnore(false) @JsonAnyGetter` on `jsonExtras()` to un-ignore the component. Serde's Jackson
mapper turns any `@JsonIgnore` into its own "ignored" stereotype without reading `value` (read from
the mapper's bytecode), and the mixin merges on top of the original, so the property most likely stays
ignored. The only ways out are recordbuf
not emitting the `@JsonIgnore`, or a hand-written `Serializer` per record.

## The generated annotations against Serde's supported-annotation table

Micronaut Serde documents which Jackson annotations it accepts
([Jackson annotations](https://docs.micronaut.io/4.10.x/serde/#serde-jacksonAnnotations); that page
is for Micronaut 4.10.x, but the two blockers below reproduce on the Serde version this sample
uses). Counted over the fixtures' generated output:

| Annotation in the generated output | Count | Serde |
|---|---|---|
| `@JsonProperty`, `@JsonCreator`, `@JsonAlias` | 1466 / 109 / 4 | Supported |
| `@JsonInclude(NON_NULL)` | 112 | Supported (only `contentFilter`/`valueFilter` are not) |
| `@JsonAnyGetter` / `@JsonAnySetter`, `@JsonUnwrapped` | 112 / 221, 10 | Supported except the `enabled` member, which recordbuf does not use |
| `@JsonIgnore` | 240 | `value` is not read, so `@JsonIgnore(false)` in a mixin cannot un-ignore `jsonExtras` (the any-getter problem above) |
| `@JsonSerialize` / `@JsonDeserialize` with `using=`, `contentUsing=`, `keyUsing=` | 57 / 51 / 36 / 36 / 6 / 5 | **Compile error**: only `as` is supported |
| `@JsonSetter(nulls = …)` | 106 | **Compile error**: `nulls`/`contentNulls` are not supported |

So the `using=` serializers and `@JsonSetter(nulls)` are the only compile blockers: recordbuf emits
none of the annotations Serde rejects outright (`@JsonFormat(shape)`, `@JsonRawValue`,
`@JsonIdentityInfo`, `@JsonKey`, `@JsonEnumDefaultValue`).

The same page offers a third route for item 2 below: a type-level `@JsonClassDescription`,
`@JsonRootName` or `@JsonTypeName` makes a type serializable without `@Serdeable`. Emitting
`@JsonClassDescription` (from the proto comment) would keep the records free of Micronaut types and
replace the hand-written `@SerdeImport` list, provided the generated sources go through
`micronaut-serde-processor`.

## What recordbuf would need for Serde to be a first-class option

In order of how much each blocks:

1. **A generation switch that keeps Jackson-databind-only annotations off the records** (for example
   `json=serde`, or a per-file option). The `using = …`/`contentUsing = …` serializers
   (`FormatSerializer`, `JavaTimeTemporal.*`, `JsonBytes`, `JsonUInt64`, …) and `@JsonSetter(nulls)`
   make the Serde processor fail. Without them Serde must get every one of those formats from
   its own `Serde` beans.
2. **Introspection metadata the records do not carry.** Either `@Serdeable` on each generated
   record and enum (behind the switch; it puts `micronaut-serde-api` on the generated code's
   compile classpath, which today is only recordbuf-runtime/json and Jakarta/Jackson annotations), or
   a generated `@SerdeImport` class per file, which leaves the records untouched and is what this
   sample hand-writes. The second keeps the records framework-free.
3. **`jsonExtras` and `unknownFields` made Serde-shaped.** The any-getter has to be on a property
   that is not `@JsonIgnore`; and `Map<String, tools.jackson.databind.JsonNode>` ties the records to
   Jackson 3 even when Jackson is not the codec. A `Map<String, Object>` (or a recordbuf type) would do for both.
4. **`@Nullable` on every creator parameter that accepts a JSON `null`**, repeated and map ones
   included (Serde treats an unmarked parameter as non-null).
5. **A Serde counterpart of the module: a `recordbuf-json`-sibling artifact of `Serde` beans** (a
   Micronaut library, built with the Micronaut annotation processors so the beans are discovered).
   Needed for everything proto3 JSON defines that the pet store does not use and Serde has no
   default for: enums by name or number, `bytes` as base64, 64-bit and unsigned integers as strings
   (read as string or number), `Duration` (`"1.5s"`), `FieldMask`, `Struct`/`Value`/`ListValue`/`Any`/`Empty`,
   `NaN`/`Infinity` floats, the `FormatRegistry` formats (a user-registered format would
   otherwise be bypassed), and the unknown-property policy. The Jackson module is the reference
   for each; the golden matrix would need a Serde adapter next to the five `GoldenFormat`s.
6. **A `SerdeViolations.from(SerdeException)`** next to `JsonViolations`, so every framework answers
   a bad field with the same violation. `SerdeException.getPath()` carries the property and the
   collection index, so the path translation is feasible; the exception text is different.
7. **Decide what "same JSON" means** where Micronaut's Jackson defaults are wider than Serde
   (a single value for an array property) and where Serde is looser (a property named
   `unknownFields`).

## Recommendation

Keep Jackson databind as the sample's default. It is the only codec that carries the full proto3 JSON
contract today (`bytes`, 64-bit and unsigned integers, `Duration`, `FieldMask`, `Struct`, …) and it
needs none of the glue above.

Serde is worth a recordbuf feature only if a user wants Micronaut without reflection (native
image, or Micronaut's `micronaut-serde` stack). The spike shows the shape is viable: the oneof
and the records' creator, `@JsonProperty` and validation annotations are honoured as generated, so
items 1 to 4 above are small, mechanical generator changes. Item 5 is the real cost, since it is a
second implementation of every proto3 JSON rule plus a second set of goldens, and recordbuf's
`json` module would not be reused. Do items 1 to 4 plus a generated `@SerdeImport` class only if
there is demand; build item 5 per type as users need it, starting with the enum and `bytes` serdes.
