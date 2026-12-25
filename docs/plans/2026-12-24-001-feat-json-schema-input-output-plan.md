---
title: JSON Schema Input and Output Definitions - Plan
type: feat
date: 2026-12-24
topic: json-schema-input-output
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-plan-bootstrap
execution: code
---

# JSON Schema Input and Output Definitions - Plan

## Goal Capsule

- **Objective:** Make the JSON Schema of a file describe both directions: `Pet` is the JSON a record writes, `PetInput` the JSON it reads. The names and the rules for which messages are inputs match the GraphQL bridge.
- **Product authority:** This Product Contract, confirmed by the repository owner, then the Planning Contract. `STRATEGY.md` bounds scope: Java is the only target language.
- **Stop conditions:** Stop and surface the change instead of making it if:
  - the content of an existing golden would change;
  - a coverage minimum would need lowering;
  - the vendored `fixtures/src/main/proto/test_messages_proto3.proto` would need an edit;
  - a generated record, or the JSON it reads or writes, would change.
- **Execution profile:** Standard depth, six units, one pull request with a commit per unit. Each unit passes the repo's gates.
- **Tail ownership:** Ends with `./gradlew build` green, the docs updated and a pull request open. It ships in 0.7.0.
- **Open blockers:** None.

---

## Revision after the first implementation

The owner simplified the design after seeing it. Where the text below differs, this section holds:

- **Limits are in both definitions** (changes R12, AE5, KTD5 and KTD8 in part). They are declared on the message, a message that is only returned would lose them otherwise, and TypeScript cannot express them. `required` in an output therefore also follows `not_blank` and `not_empty`. A declared `default` stays in inputs only.
- **A value has one form** (changes R10, R14 and R15). The `jackson_format` option and the other forms of a timestamp and duration were removed from the records first, in a pull request of their own. A duration has a `pattern`, because the `duration` format rejects fractions and signs. Quoted 64-bit wrappers still read, but the schema does not offer them.
- **An input oneof has the shape of an output one** (changes R11 and KTD6), except that the discriminator may be left out and the other members may be `null`.

So an input differs from its output in what a client may leave out, and in nothing else.

---

## Product Contract

### Summary

The JSON Schema bridge writes two kinds of definition into the same `pet.schema.json`.
An output definition, `Pet`, is exact about what a record writes.
An input definition, `PetInput`, accepts what a record reads and carries the constraints.
A message gets an input definition when it is used as an input, by the rules GraphQL already has, and the option that declares the use gets a format-neutral name.
The REST samples use the matching definition for request and response bodies.

### Problem Frame

Today one definition describes everything a record can read.
A client that reads responses gets a weak type from it.
`priceCents` looks optional although every response has it, `addedAt` is a string or a number although a string is written, and checking `kind` does not tell a TypeScript compiler that `dog` is set.
An OpenAPI document built from the schema has the same weaknesses.

One definition cannot serve both directions.
A client may leave out `priceCents`, because absence means the default, but the server always sends it.
Marking it required would force every sender to fill in every field, and a new field would break their builds.

The change renames definitions and an option, so it belongs before 0.7.0, while there are no adopters.

### Requirements

**Which definitions exist**

- R1. Every message has an output definition under its proto name, except a message whose usage is `INPUT`.
- R2. A message has an input definition, named `<Name>Input`, when it is an input root or an input root reaches it.
- R3. An input root is a message whose usage is `INPUT` or `BOTH`, or the request type of an rpc in a `service`. Well-known request types are skipped.
- R4. GraphQL and JSON Schema use the same usage option and root rules, and each applies them to the files it is enabled for.
- R5. The option is `(recordbuf.usage)`, with `RECORDBUF_USAGE_DEFAULT`, `_OUTPUT`, `_INPUT` and `_BOTH`. The old name is gone.
- R6. Both kinds of definition are in the file's one schema document. No new plugin parameter controls them.
- R7. Enums have one definition, used in both directions.

**Output definitions**

- R8. A property is `required` when every record writes it: the record component is never null, or the field is `not_null`. A singular `java_type` field without `not_null` is therefore optional, although its proto field has no presence.
- R9. No property accepts `null`, except where the proto type itself can be JSON null (`google.protobuf.Value`).
- R10. Each value has only the form the record writes, following `jackson_format` where it applies.
- R11. A oneof is one alternative per member, each requiring the discriminator with that member's name and the member, plus one alternative with neither.
- R12. Limits such as `min`, `size` and `pattern` are absent, because a record does not enforce them.
- R13. Objects stay open, because records write unknown JSON properties back.

**Input definitions**

- R14. An input definition keeps the leniency and the constraints of today's definition.
- R15. It accepts exactly the temporal and field mask forms that read. Today it allows a field mask as one string and a decimal number of seconds, which both fail to read, and lacks the timestamp object, which reads. A temporal map value has its own forms, because the record puts no deserializer on it.
- R16. Every reference in it leads to an input definition that exists, or to an enum, never to an output definition.

**Failures**

- R17. A name that would be used twice in one document fails generation and names both sources, for example a message `PetInput` beside an input `Pet`.
- R18. A usage conflict fails generation with one error that lists every conflict, as in GraphQL.

**Use**

- R19. In the OpenAPI documents of the Spring, Micronaut and Quarkus samples, request bodies refer to input definitions and responses to output definitions, and no unused component is left.
- R20. The docs explain both kinds, how to declare usage, and how to get TypeScript types for REST and for GraphQL, including the `int64` precision limit.

### Acceptance Examples

- AE1. **Covers R8, R14.** Given `PetData` with `name` (`not_blank`) and `price_cents`, `{"name":"Rex"}` is valid against `PetDataInput` and invalid against `PetData`.
- AE2. **Covers R11.** Given the oneof `kind` and payloads that hold every other required property of `PetData`, one with `"kind":"dog"` and a `dog` and one with neither are valid against `PetData`. One with `dog` and no `kind`, or with `kind` and no `dog`, is not.
- AE3. **Covers R2, R3.** Given `rpc AdvanceOrder(AdvanceOrderRequest)`, whose request flattens the view `OrderStatusChange`, the document has `OrderStatusChangeInput`.
- AE4. **Covers R1.** Given `PlaceOrderRequest` with usage `INPUT`, the document has `PlaceOrderRequestInput` and no `PlaceOrderRequest`.
- AE5. **Covers R12.** Given a record built in Java with `price_cents = -1`, its JSON is valid against the output definition and invalid against the input definition.
- AE6. **Covers R2, R3.** Given a file with no service and no usage option, whose messages no input root of another file reaches, the document has output definitions only.

### Scope Boundaries

- No change to records, the codec, Avro, or the JSON records read and write.
- No generated TypeScript or other language, by `STRATEGY.md`.
- No library helper for OpenAPI. Each sample keeps its own small class.
- No CI job that runs Node. The TypeScript recipe is checked by hand.

#### Deferred to Follow-Up Work

- A closed or stricter input definition, and numeric enum values in it.
- A shared OpenAPI helper, if the three sample classes turn out nearly the same.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **One index class, built once per format.** `GraphQlInputs` becomes `InputTypes` in `plugin.model`, with a policy that names the format for its errors and says how to treat views. `GenerationRun` builds one for GraphQL and one for JSON Schema, and `BridgeContext` carries both. Sharing one instance would make the schema depend on whether GraphQL is on, which `JsonSchemaBridgeTest` forbids.
- KTD2. **The JSON Schema walk enters required views.** JSON Schema composes a required view with a `$ref`, so the composite's input definition needs the view's. GraphQL copies a view's fields and keeps skipping it. A nullable view is inlined in both formats, so its fields are walked as the composite's own.
- KTD3. **A required view without a definition in that direction is inlined.** GraphQL allows an output composite to flatten an `INPUT` view, and an input to flatten an `OUTPUT` view. The same schema must not fail for JSON Schema, so the view's properties go into the composite with their `required` entries. Its fields are then walked and checked as the composite's own, as for a nullable view, so that every reference has a definition. For a view generated elsewhere, its declared usage decides: an input refers to it when it is `INPUT` or `BOTH`, an output when it is anything but `INPUT`, and it is inlined otherwise. A view whose file has no schema still fails, as today.
- KTD4. **An input definition that no other run is sure to write goes into the referring document.** A run cannot see which input definitions another run wrote. When an input reaches a message generated elsewhere through a field, map value or oneof member, it refers to that message's own document if the message declares `INPUT` or `BOTH`, and the walk ends there. Otherwise the definition, and those it reaches by the same rule, are written into the document that refers to it. This works for protos the user cannot edit, at the cost of a definition that may exist in several documents. Enums and output definitions still refer to the declaring file. Flattened views follow KTD3. GraphQL keeps its stricter same-run rule.
- KTD5. **`required` in an output follows the record component.** It holds when `Field.isNullable()` is false or the field is `not_null`, which is what decides whether the record writes the property. Proto presence alone is wrong for a singular `java_type` field, which is null when unset. `not_blank` and `not_empty` on an `optional` field are not enforced by the constructor, so such a field can be absent. Input definitions keep treating all three as required.
- KTD6. **Oneofs use `oneOf` with a `const` discriminator.** An earlier trial with `openapi-typescript` narrowed this form, and did not narrow today's `if`/`then` rules. The alternative without a member forbids the discriminator and the members with the boolean schema `false`.
- KTD7. **Enums keep one definition that lists aliases too.** GraphQL shares its enums in the same way. The output is then slightly wide, because a record writes only the primary name. The docs say so.
- KTD8. **A declared default appears only in input definitions.** On an output it describes a property that is absent, and code generators may read `default` as "always present". `openapi-typescript` is said to do so for inputs too unless told otherwise, so the recipe in U6 checks its `--default-non-nullable` flag.
- KTD9. **Rename in place.** The option keeps extension number 50019 and the enum values keep their numbers. A `.proto` with the old name fails in `protoc` with an unknown-option error, which is enough without adopters.
- KTD10. **The frozen Jackson goldens are the oracle for outputs.** Every golden must match its output definition, and its input definition where there is one, since a record can read what it writes. Goldens cannot show that a definition is too loose, so U4 also builds minimal instances and removes and nulls properties.
- KTD11. **An rpc request type is skipped when its file has JSON Schema off or is generated elsewhere.** No document refers to a request type, so nothing dangles, and a file without the Jackson surface could not turn the schema on. Reaching a file with JSON Schema off through a field still fails, as today.

### High-Level Technical Design

```mermaid
flowchart TB
  opt["(recordbuf.usage)"] --> idx["InputTypes"]
  svc["rpc request types"] --> idx
  idx -->|"GraphQL policy: views inlined"| gql["GraphQL bridge"]
  idx -->|"JSON Schema policy: required views followed"| js["JSON Schema bridge"]
  js --> out["Output definitions: Pet"]
  js --> inp["Input definitions: PetInput"]
  out --> doc["pet.schema.json"]
  inp --> doc
  doc -->|"request bodies use Input, responses the plain name"| api["OpenAPI documents of the samples"]
```

How each construct differs by direction:

| Construct | Output | Input |
|---|---|---|
| Component that is never null | required | optional |
| Singular `java_type` field | optional, never null; required when `not_null` | optional, may be null |
| `not_null` field | required, never null | required, never null |
| `not_blank`, `not_empty` | no effect | required, with their limits |
| Other nullable component | optional, never null | optional, may be null |
| Timestamp | date-time string, or the `{seconds, nanos}` object for `canonical` | every form that reads |
| Duration | string, or the `{seconds, nanos}` object for `canonical` | every form that reads |
| Timestamp or Duration as a map value | string: `jackson_format` does not apply there | the forms Jackson's own readers take, without the `{seconds, nanos}` object |
| `Int64Value`, `UInt64Value` | integer | integer or digits string |
| `FieldMask` | array of paths | array of paths |
| `float`, `double` | number, `"NaN"`, `"Infinity"` or `"-Infinity"` | the same, with limits |
| `Value` | any JSON, null included | any JSON |
| `Any` | the object `DynamicWkt` writes: `typeUrl` required, `value` optional and any JSON | any JSON |
| Oneof | `oneOf` alternatives | flat properties with today's rules |
| Required view | `$ref` to the view's output, or inlined (KTD3) | `$ref` to the view's input, or inlined |
| Nullable view | inlined, nothing required | inlined, nothing required |
| Limits, `default` | absent | present |

The shape of a pet's data in each direction, abridged; directional, not a specification:

```json
"PetData": {
  "type": "object",
  "properties": {"name": {"type": "string"}, "priceCents": {"type": "integer"}},
  "required": ["name", "priceCents"],
  "allOf": [{"oneOf": [
    {"properties": {"kind": {"const": "dog"}, "dog": {"$ref": "#/$defs/Dog"}}, "required": ["kind", "dog"]},
    {"properties": {"kind": false, "dog": false}}
  ]}]
},
"PetDataInput": {
  "type": "object",
  "properties": {"name": {"type": "string", "minLength": 1}, "priceCents": {"type": "integer", "minimum": 0}},
  "required": ["name"]
}
```

### Assumptions

- A plain `JsonMapper` writes the JSON. `KeepUnknownEnums` can write an enum name or number the definition does not list, `JsonFieldMaskFilter` drops required properties, and `micronaut_serde` omits the serializers. The docs name these as exceptions.
- A list or map that was read with null elements writes them back. Input definitions reject such elements, so output definitions do not allow for them.

### Risks and Dependencies

| Risk | Mitigation |
|---|---|
| swagger-models or SmallRye drops `const`, `oneOf` or a boolean schema when a definition passes through its model | `OpenApiScenarios.everyComponentIsTheGeneratedSchema` compares the served document with the generated one in all three samples. Check Spring and Quarkus before the rest of U5; Micronaut serves the raw JSON. If `false` is lost, use `{"not": {}}` in the generator and repeat U3's TypeScript check |
| An output definition is wrong for a construct no golden covers | A minimal-instance check per record class (U4), and a unit test per row of the table above |
| A REST-only schema loses its request validation, because nothing marks its inputs | Document the option first on the reference page. AE6 pins the behavior |
| Two messages of the same name from different imported files both need a local input definition (KTD4) | R17 fails generation, and the error suggests declaring the usage on one of them |

### Sources and Research

- `docs/plans/2026-11-29-002-feat-json-schema-bridge-plan.md` decided one lenient definition per message. This plan narrows that decision to inputs. Its choices to keep objects open and to freeze no schemas still hold.
- `docs/plans/2026-11-29-004-feat-graphql-input-types-plan.md` scoped the usage option to GraphQL. This plan reverses that.
- `docs/solutions/design-patterns/message-view-composition.md` and `json-schema-bridge-design.md` describe the view and schema rules the change builds on.
- What records write: `json/src/main/java/bijnagte/recordbuf/json/JavaTimeTemporal.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/core/JacksonLeafSurface.java`, and the goldens under `fixtures/src/test/resources/golden`.

---

## Implementation Units

### U1. Rename the usage option

- **Goal:** `(recordbuf.usage)` and `RECORDBUF_USAGE_*` replace the GraphQL-named option everywhere, with no change in output.
- **Requirements:** R5
- **Dependencies:** none
- **Files:**
  - `options/src/main/proto/recordbuf_options.proto`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/GraphQlUsage.java` (becomes `MessageUsage.java`), `Message.java`, `ModelLoader.java`, `ProtoOptions.java`, `GraphQlInputs.java`
  - `generator/src/main/java/bijnagte/recordbuf/plugin/graphql/GraphQlViews.java`
  - `fixtures/src/test/proto/graphql_inputs.proto`, `fixtures/src/test/proto/graphql_views.proto`
  - `samples/proto/petstore/v1/petstore.proto`, `samples/petstore-quarkus/src/main/recordbuf-proto/petstore/v1/petstore.proto`, and the nine proto copies under `site/docs/snippets/`
  - For the name only: `site/docs/reference/options.md`, `site/docs/reference/graphql.md`, `samples/petstore/README.md`, `CONCEPTS.md`, `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md`
  - Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/model/GraphQlUsageOptionTest.java` (becomes `MessageUsageOptionTest.java`), `GraphQlInputsTest.java`, `graphql/GraphQlFixtures.java`
- **Approach:** Rename in place (KTD9). The proto comment states that the option applies to GraphQL and JSON Schema.
- **Test scenarios:**
  - Each of the four values loads into the model, and no option loads as undeclared.
  - The option on a file with GraphQL off is accepted.
  - The generated Java and `.graphqls` of the fixtures and samples are the same before and after, apart from the comments and embedded descriptors that carry the proto source.
- **Verification:** No use of the old name is left outside dated plans, and `SnippetDriftTest` passes.

### U2. Share the input index between formats

- **Goal:** One class decides which messages are inputs, for either format.
- **Requirements:** R2, R3, R4, R18; KTD1 to KTD4, KTD11
- **Dependencies:** U1
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/model/GraphQlInputs.java` (becomes `InputTypes.java`)
  - `generator/src/main/java/bijnagte/recordbuf/plugin/GenerationRun.java`, `bridge/BridgeContext.java`
  - The users in `generator/src/main/java/bijnagte/recordbuf/plugin/graphql/`
  - Test: `generator/src/test/java/bijnagte/recordbuf/plugin/model/GraphQlInputsTest.java` (becomes `InputTypesTest.java`)
- **Approach:** The policy of KTD1 covers the format name, whether required views are followed (KTD2), whether `ref` edges count, and what happens at a file generated elsewhere (KTD4). A view that is only `INPUT` or `OUTPUT` is never a conflict (KTD3). The index is built from models without view facts, so whether a view is required comes from the implied `not_null` constraint.
- **Execution note:** The existing GraphQL index tests must pass with only names changed before the JSON Schema policy is added.
- **Test scenarios:**
  - GraphQL policy: a view reached only through a flattened field gets no input type.
  - Covers AE3. JSON Schema policy: the same view is an input, and a nullable view is not, while a message in the nullable view's fields is.
  - An rpc request type, a usage of `INPUT`, a usage of `BOTH`, and what each reaches through message fields, map values and oneof members are inputs.
  - A recursive message ends the walk.
  - A file with JSON Schema off adds no roots to the JSON Schema index, whatever GraphQL is set to, and the reverse.
  - An input that reaches an `OUTPUT` message through a normal field fails, and one that flattens it does not.
  - An output that references an `INPUT` message through a normal field fails, and one that only has a `ref` to it does not fail for JSON Schema.
  - An input that reaches an imported message that declares `BOTH` refers to it, and the walk ends there. For an undeclared one, that message and what it reaches are listed as local to the referring file.
  - An input that flattens an `OUTPUT` view with a message field gives that field's message an input definition.
  - An imported required view with default, `INPUT` and `OUTPUT` usage never fails, in either direction.
  - An rpc request type in a generated file with JSON Schema off, or in a file generated elsewhere, is skipped. A message in such a file that an input reaches through a field fails.
  - Two conflicts are reported in one error that names the format.
- **Verification:** GraphQL output of the fixtures and samples is unchanged.

### U3. Write output and input definitions

- **Goal:** The generator writes both kinds of definition, each correct for its direction.
- **Requirements:** R1, R2, R6 to R18
- **Dependencies:** U2
- **Files:**
  - `generator/src/main/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGenerator.java`, `JsonSchemaBridge.java`, `JsonSchemaNames.java`, `JsonSchemaConstraints.java`
  - Tests: `JsonSchemaGeneratorTest.java`, `JsonSchemaViewTest.java`, `JsonSchemaBridgeTest.java`, `JsonSchemaFormatHintsTest.java` in `generator/src/test/java/bijnagte/recordbuf/plugin/jsonschema/`
- **Approach:** Add a direction to the walk that already exists, and let it decide each row of the table above. An input definition follows the output definition of its message. Format hints such as `uuid` describe the text a type renders, so both directions have them. Definition names are claimed in one registry per document, nested names included.
- **Test scenarios:**
  - Covers AE1, AE2, AE4 and AE6, each by validating payloads or listing definitions.
  - One case per table row and direction, asserting the schema form.
  - An `optional` string with `not_blank` is not required in the output and is required in the input.
  - A `string` with `java_type` and no `optional` is not required in the output, and is with `not_null`.
  - A oneof member of type `google.protobuf.Value` set to null is valid against the output.
  - Two oneofs in one message are independent of each other.
  - A `canonical` timestamp and duration, singular and repeated, take the object form in the output, with `seconds` as a string.
  - The input accepts a timestamp object. It rejects a field mask given as one string, `1.5` as a timestamp, and the object form as a map value.
  - A reference in an input definition, in the same file and across files, ends in `Input`, except to an enum.
  - An output composite that flattens an `INPUT` view has the view's properties inlined, with the always-present ones required. The same holds for an imported one.
  - A request with a field of an undeclared imported message validates against its definition in the same document, nested messages included, without the other build's document having any input definition.
  - A message `PetInput` beside an input `Pet` fails and names both, and so does the nested pair `Outer.Inner` and `Outer.InnerInput`. Without the input, `PetInput` is an ordinary message.
  - `deprecated` appears in both directions, and a declared default only in the input.
- **Verification:** Every document validates against the 2020-12 metaschema. Before U4 starts, the pet store's definitions go through `openapi-typescript` and `tsc --strict` by hand: `kind` narrows, and always-present properties are not optional.

### U4. Prove the definitions against real records

- **Goal:** The definitions agree with what the fixture records write and read.
- **Requirements:** R8 to R16
- **Dependencies:** U3
- **Files:**
  - Create `fixtures/src/main/proto/schema_inputs.proto`, and a test-scope counterpart if test-only records need one
  - Tests: `JsonSchemaRegistry.java`, `JsonSchemaGoldenValidationTest.java`, `JsonSchemaConstraintTest.java`, `JsonSchemaMetaschemaTest.java` in `fixtures/src/test/java/bijnagte/recordbuf/fixture/jsonschema/`
- **Approach:** The new proto holds only a `service` whose request types are the messages to cover, with GraphQL and gRPC off. The index covers the whole run, so the input definitions land in the declaring files' documents and the vendored corpus needs no edit. It imports nothing from `fixtures/src/main/proto-editions`, which `-Pcompat` runs leave out.
- **Test scenarios:**
  - Every applicable golden, and the live JSON of its record, validates against the output definition.
  - The same JSON validates against the input definition where one exists.
  - For each record class, a minimal instance has only its `not_null` components set, and a required view set to its own minimal instance. The JSON keys it writes are exactly the `required` properties of its output definition, following `allOf`. A class that cannot be built this way fails the test unless it is on a short, explained exclusion list.
  - For a populated golden, removing any required property fails against the output, and so does setting it to null.
  - Covers AE5. A record that breaks a limit validates against its output and not its input.
  - Each form the input allows for timestamps and durations is read by Jackson into the expected value, and each form it rejects fails to read. This covers fields and map values.
  - The existing constraint cases pass against the input definitions.
- **Verification:** All three fixture modules pass, no golden changed, and the coverage minimums hold.

### U5. Use the right definition in the samples' OpenAPI documents

- **Goal:** Requests and responses refer to the matching definitions in all three REST samples.
- **Requirements:** R19
- **Dependencies:** U3
- **Files:**
  - `samples/petstore/src/main/java/io/github/bijnagte/petstore/openapi/OpenApiConfig.java`
  - `samples/petstore-micronaut/src/main/java/io/github/bijnagte/petstore/openapi/OpenApiController.java`
  - `samples/petstore-quarkus/src/main/java/io/github/bijnagte/petstore/openapi/RecordbufSchemaFilter.java`
  - `site/docs/snippets/json/petstore.schema.json`, `site/docs/snippets/json/OpenApiConfig.java`
  - Test: `samples/scenarios/src/rest/java/io/github/bijnagte/petstore/scenarios/OpenApiScenarios.java`
- **Approach:** Point each request body's reference to a generated message at its input definition. Then rebuild the components as everything the paths reach, taking the generated definition when there is one and keeping the inferred schema otherwise. A request body of a generated message without an input definition fails with a message that names the usage option, so a missing declaration is not silent.
- **Execution note:** Settle the risk about the OpenAPI models in Spring and Quarkus first.
- **Test scenarios:**
  - The bodies of `POST /pets`, `PUT /pets/{id}`, `POST /orders` and `POST /orders/{id}/status` are `PetDataInput`, `PetDataInput`, `PlaceOrderRequestInput` and `OrderStatusChangeInput`.
  - Every response still refers to `Pet`, `Order` or `OrderEvent`.
  - Each component equals the generated definition, and the components are exactly the referenced ones.
  - Real request bodies validate against the inputs and real responses against the outputs.
  - A minimal `{"name":"Rex"}` is accepted by the input definition and by the app.
  - Bodies the app rejects are rejected by the input definitions.
- **Verification:** The scenarios pass in all three samples, `SnippetDriftTest` passes, and Swagger UI still loads.

### U6. Document it and check the TypeScript recipe

- **Goal:** A reader can tell the two definitions apart, declare usage, and get good TypeScript types.
- **Requirements:** R20
- **Dependencies:** U4, U5
- **Files:**
  - `site/docs/reference/json-schema.md`, `site/docs/reference/options.md`, `site/docs/reference/graphql.md`
  - `site/docs/features/json.md`, `site/docs/features/graphql.md`, `site/docs/features/validation.md`, `site/docs/guides/petstore.md`
  - `samples/petstore/README.md`, `samples/petstore-micronaut/README.md`, `samples/petstore-quarkus/README.md`, `samples/scenarios/README.md`
  - `CONCEPTS.md`, `AGENTS.md`, `docs/solutions/design-patterns/json-schema-bridge-design.md`, `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md`
- **Approach:** The reference page opens with which messages get which definition, because a REST-only schema has to declare its inputs. The recipe covers `openapi-typescript` for REST and GraphQL Code Generator with its scalar mapping for GraphQL. It says the two sets of types are not interchangeable, and that JavaScript loses precision above 2^53. `CONCEPTS.md` generalizes *GraphQL input root* to *Input root*.
- **Execution note:** Run both tools on the pet store and compile a small client with `tsc --strict`. The docs show only what was observed, with the tool versions.
- **Test scenarios:** Test expectation: none -- documentation. The snippet drift test covers the copied files. The manual check confirms that:
  - checking `kind` narrows to its member;
  - always-present properties are not optional;
  - a `Pet` from a response is accepted where a request takes `PetDataInput`;
  - an input property with a declared default stays optional, checked on a proto that declares one.
- **Verification:** The strict site build passes, and the pull request records the TypeScript results.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Generator tests | `./gradlew :recordbuf-generator:check` | U1, U2, U3 |
| Fixture suites and coverage | `./gradlew :recordbuf-fixtures-direct:check :recordbuf-fixtures-native:check :recordbuf-fixtures-both:check` | U4 |
| Spring and Micronaut samples | `./gradlew check` in `samples/petstore` and `samples/petstore-micronaut` | U1, U5 |
| Quarkus sample | `./gradlew petstoreQuarkusSample` | U1, U5 |
| Docs site | `zensical build --strict` in `site` | U6 |
| Everything | `./gradlew build` | before the pull request |

---

## Definition of Done

- Every requirement is met, and AE1 to AE6 each have a test.
- `./gradlew build` passes. Goldens, vendored protos and coverage minimums are unchanged.
- For the samples and fixtures, the generated Java and `.graphqls` differ from `main` only by the option's new name.
- The TypeScript checks of U6 pass, and their results are in the pull request.
- No abandoned code from approaches that did not work is left in the diff.
