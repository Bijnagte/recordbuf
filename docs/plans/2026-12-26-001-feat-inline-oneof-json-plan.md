---
title: Inline Oneof JSON - Plan
type: feat
date: 2026-12-26
topic: inline-oneof-json
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Inline Oneof JSON - Plan

## Goal Capsule

- **Objective:** Let a oneof opt in to the conventional discriminated-union JSON, with the fields of the set message member beside the discriminator. Make it possible to generate without JSON, so that such a `.proto` also serves a gRPC-only client.
- **Product authority:** The Product Contract, confirmed by the repository owner, then the Planning Contract. It covers [issue #134](https://github.com/Bijnagte/recordbuf/issues/134). `STRATEGY.md` bounds scope.
- **Stop conditions:** Stop and surface the change instead of making it if:
  - the content of an existing golden would change;
  - a coverage minimum would need lowering;
  - the vendored `fixtures/src/main/proto/test_messages_proto3.proto` would need an edit;
  - generated output would change for a schema that does not use the option and a run that does not set `jackson`;
  - `apiCheck` reports a break;
  - the first proof in U3 shows that a plain `JsonMapper` cannot read this way.
- **Execution profile:** Deep, nine units. U1 stands alone. Each unit passes the repo's gates.
- **Tail ownership:** Ends with `./gradlew build` green, the docs updated and a pull request open.
- **Open blockers:** None.

---

## Product Contract

### Summary

An option on a oneof writes a message member's fields beside the discriminator, as `{"name":"Rex","kind":"dog","breed":"Lab"}`.
Only Jackson JSON, JSON Schema and the OpenAPI documents built from it change.
The nested style stays the default.
A new `jackson` build setting turns the JSON code off for a run.

### Problem Frame

recordbuf writes a oneof member under a property of its own: `{"kind":"dog","dog":{"breed":"Lab"}}`.
Hand-written JSON APIs usually put the member's fields beside the discriminator.
TypeScript developers write unions that way, and Jackson's `@JsonTypeInfo` does it by default.

A `.proto` therefore cannot describe an API that already has the conventional shape.
No concrete schema drives the feature yet.

A client may also generate from a `.proto` it does not own and want only gRPC.
Today it cannot turn the JSON code off without editing the file, because only a file option does that.
When a file does turn it off, a leftover `json_name` or `json_oneof` fails generation.

### Key Decisions

- **Separate from #136.** That issue turns the message itself into a sealed interface and reuses this JSON shape. Most of it is codec, gRPC, Avro, GraphQL and builder work that this feature does not need.
- **Another member's field is an unknown property.** A newer schema may have added the field to the set member, and an older service cannot tell that from a mistake. Rejecting it would make adding a field to one member a breaking change.
- **Member fields without a discriminator are an error.** Forgetting the discriminator is the likeliest client mistake, and accepting it would silently lose the member. The cost is that an older service rejects the JSON if a newer schema gives the parent a field of that name and no member is set.
- **Pass-through means reading, not changing.** A pass-through service reads a message to filter, route or derive other data, and sends the original on unchanged. Reading and writing back without loss comes first. Changing a message that holds unknown values only has to give JSON that reads back.
- **JSON options never stop a client that does not want JSON.** They have no effect without the Jackson code. With `micronaut_serde`, or a member whose file has Jackson off, everything else still generates and only the JSON of that message fails, when it is used. A mistake in the `.proto` itself, such as a name clash, still fails generation while its JSON is wanted.
- **Per oneof only.** The shape is decided where the oneof is declared. A file default can be added later without breaking anything.

### Requirements

**Opting in**

- R1. An option on a oneof selects the inline style, and an unset option means the nested style.
- R2. With the option unset, the generated code, JSON and schemas do not change.
- R3. The style applies to generated message members. A scalar, enum or well-known-type member keeps its own property, and one oneof can mix both kinds.
- R4. Java, the protobuf wire, proto3 JSON, Avro and the GraphQL schema are the same in both styles, and GraphQL inputs keep reading through recordbuf's own reader.

**Writing**

- R5. A set message member writes the discriminator and the member's fields as properties of the parent. A member without fields writes only the discriminator.
- R6. The discriminator's value is the member's JSON name, so `json_name` sets it. `json_oneof` still names the property.
- R7. An unset oneof writes neither a discriminator nor member fields.

**Reading**

- R8. The discriminator decides which message member is set. That member is read even when none of its fields are present, and its own validation applies.
- R9. A non-null field that only other message members have is kept as an unknown property of the parent, whatever its JSON type.
- R10. Reading fails when no member is set, there is no discriminator, and a field of a message member is present and not null. The error names the missing discriminator.
- R11. A member with its own property reads as today: it can do without the discriminator, and it fails beside a discriminator that names another member.
- R12. An unknown discriminator fails by default. A mapper with `keepUnknowns` keeps its name, and keeps the properties beside it as unknown properties.
- R13. A mapper with `keepUnknowns` does not apply R10. It leaves the oneof unset and keeps the fields as unknown properties.
- R14. A field-level error names the property where the client sent it, `breed` and not `dog.breed`.

**Unknown values**

- R15. An unknown property beside an inline member belongs to the parent, as for a flattened view.
- R16. An unknown enum value in an inline member is kept, reported and written back under `keepUnknowns`, as in a nested member.
- R17. JSON read with `keepUnknowns` and written with the same mapper, with no change in between, holds the same data.
- R18. Setting the oneof through the builder drops kept properties that are fields of any inline member, so the written JSON has no property twice and reads back.

**Names and composition**

- R19. When the inline JSON can be made, generation fails for JSON names that clash and for inline members that contain each other in a cycle. The error names both sources.
  - A field of an inline member may not have the name of a parent property, the oneof's own discriminator, a sibling member's own property, or any property of another oneof.
  - An inline member itself may not have the name of a parent property, a discriminator or a member of another oneof. It may have the name of a field of an inline member.
- R20. Two message members of one oneof may share a field name, with the same or different types.
- R21. The style works in a flattened view, in a member that flattens views, and in a member that has a oneof of its own. The checks of R19 cover the properties each of them adds.
- R22. When the inline JSON cannot be made, because of `micronaut_serde` or a member whose file has Jackson off, everything still generates. Reading or writing that message as JSON then fails with an error that says why. A run that asks for JSON Schema still fails when a schema has to refer to a file with Jackson off, as today. Under `micronaut_serde` the schema describes the inline shape.

**JSON Schema**

- R23. An inline member is one alternative of the oneof: a constant discriminator composed by reference with the member's definition, in input and output definitions alike.
- R24. An input definition requires the discriminator for an inline member, and rejects what R10 rejects.
- R25. A type generated from the schema with `openapi-typescript` narrows on the discriminator.

**Documentation**

- R26. The docs show both styles and say when to choose each. They say that switching style, or renaming a member, breaks JSON clients. The glossary entry for the oneof discriminator covers the inline style.

**Generating without JSON**

- R27. A `jackson` setting turns the Jackson code on or off for a run, in the protoc plugin, the CLI and the Gradle and Maven plugins. A file's `recordbuf.jackson` overrides it, and the default stays on.
- R28. `json_name`, `json_oneof` and the inline option have no effect in a file with Jackson off.
- R29. When the run turns Jackson off, a file's own `graphql` or `json_schema` option has no effect in a file with Jackson off. Asking for either in the run's own settings as well fails and names both settings.

### Acceptance Examples

`Pet` has `name` and an inline oneof `kind`, with `Dog dog` (`breed`), `Cat cat` (`indoor`) and `string sku`. "Default" is a plain mapper.

| ID | Covers | JSON | Default | With `keepUnknowns` |
|---|---|---|---|---|
| AE1 | R5, R8 | `{"name":"Rex","kind":"dog","breed":"Lab"}` | A dog | The same |
| AE2 | R8 | `{"kind":"dog"}` | A dog with an empty breed | The same |
| AE3 | R9 | `{"kind":"dog","breed":"Lab","indoor":"yes"}` | A dog, `indoor` kept as unknown | The same |
| AE4 | R10, R13 | `{"name":"Rex","breed":"Lab"}` | Fails, naming `kind` | No kind, `breed` kept as unknown |
| AE5 | R7, R10 | `{"name":"Rex","breed":null}` | No kind | The same |
| AE6 | R3, R11 | `{"sku":"A-1"}` | The sku | The same |
| AE7 | R11 | `{"kind":"dog","sku":"A-1"}` | Fails | Fails |
| AE8 | R12, R17 | `{"kind":"fish","scales":true}` | Fails | No kind, written back with both properties |

- AE9. **Covers R18.** Given the dog of AE3, when the builder sets a cat, the JSON has one `indoor`, the cat's. When it clears the oneof, the JSON has neither `kind` nor `indoor`.
- AE10. **Covers R19, R20.** Given `Dog` and `Cat` that both have `size`, generation succeeds. Given a `Dog` with `name` or `sku`, it fails and names both fields.
- AE11. **Covers R27, R28.** Given `Pet` in a file with a service and `jackson` off for the run, records, codec and gRPC stubs generate, and no generated class refers to Jackson.
- AE12. **Covers R22.** Given `Pet` generated with `micronaut_serde` on, it round-trips on the protobuf wire. Writing a dog as JSON fails and names the oneof and the reason.

### Scope Boundaries

- The Java and GraphQL shape of #136. Nothing here may prevent it from using this JSON.
- A file or plugin-parameter default for the style.
- Inferring the member from its fields when the discriminator is missing.
- Reading both styles for one oneof, or a migration path between them.
- Discriminator values that differ from the member's JSON name.
- Using a message with an inline oneof as a SmallRye GraphQL input type. Its schema build fails, and the docs suggest a request message in the nested style.
- Generating `Struct`, `Value`, `Any` and the other dynamic well-known types without Jackson. Their Java type is a Jackson node.

#### Deferred to Follow-Up Work

- Inline JSON under Micronaut Serde. The sealed variants of #136 may allow it, because Serde can then pick a class by its discriminator.

### Dependencies / Assumptions

- **The Jackson 3.2 finding looks out of date.** `docs/known-findings.md` says those versions skip some discriminators. Commit `8dcbcabd` changed the annotations to avoid that, but left the entry and a test skip behind. U3 checks this first and removes them.
- **Unknown handling exists.** #137 settled how unknown discriminators, enum values and properties are kept, reported and rejected. This feature uses the same mechanism.
- **The use is assumed.** No adopter has asked for it yet, so the requirements follow the conventional shape.

### Sources / Research

- `json/src/main/java/bijnagte/recordbuf/json/JsonOneof.java` has today's selection rules, and `KeepUnknowns.java` beside it the `keepUnknowns` mapper.
- `generator/src/main/java/bijnagte/recordbuf/plugin/core/CompositeJsonSourceMapping.java` flattens views into the parent's JSON, the closest existing pattern.
- `generator/src/main/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGenerator.java` writes the oneof alternatives.
- `graphql/src/main/java/bijnagte/recordbuf/graphql/Inputs.java` turns GraphQL inputs into the nested JSON style before reading them, so R4 needs work there (U7).
- `docs/solutions/design-patterns/jackson-oneof-discriminator-naming.md` explains the discriminator's name and why Jackson's polymorphic types were not used.

---

## Planning Contract

**Product Contract preservation:** Changed with the owner's agreement: R22 (no failure at generation, instead of the same shape under `micronaut_serde`), R4 and the scope list (SmallRye inputs), R19 (only when the inline JSON can be made, with the cycle and the member's own name added). Added R27 to R29, AE11 and AE12. The Jackson 3.2 dependency was corrected.

### Key Technical Decisions

- KTD1. **The option is `(recordbuf.json_oneof_style)` on the oneof, extension 50028.** Its enum has `RECORDBUF_JSON_ONEOF_STYLE_DEFAULT` and `RECORDBUF_JSON_ONEOF_STYLE_INLINE`, like the other recordbuf enums. It has no effect on a oneof without a generated message member.
- KTD2. **Reading stays in the record's own `fromJson` creator.** The creator gets the discriminator, and all unknown properties as a `@JsonAnySetter` map. It picks the set member, moves that member's properties out of the map, reads them as the member, and passes the rest on as `jsonExtras`. A class-level deserializer was rejected: Jackson offers no public way to get the default one with the mapper's modules applied, and `keepUnknowns` is such a module.
- KTD3. **The discriminator parameter carries the read context.** Its type is a small `recordbuf-json` class, made by a deserializer that also answers for an absent or null property. So the creator can read a member with the caller's own mapper settings, even for `{"kind":"dog"}` or no discriminator at all. A static mapper would lose the modules.
- KTD4. **Inline members are not creator parameters.** Two members may give one name different types, and a wrong type in a field of another member must not fail. It also makes `{"kind":"text","text":"hi"}` work, where the member `text` has a field `text`.
- KTD5. **Writing uses one unwrapped getter for the set member.** Its declared type is `Object`. One `@JsonUnwrapped` getter per member would fail since Jackson 3.2, which rejects two unwrapped properties that share a name. The nullable member accessors a record has in the nested style, such as `dog()`, stay as plain Java methods without a Jackson annotation.
- KTD6. **The property names are fixed at generation.** An index in `plugin.model` works them out over the whole request, after the views, and records them on the `Oneof`. They include aliases, the fields of flattened views and those of nested inline oneofs. All writers read the same answer, and the clash check of R19 uses it too.
- KTD7. **GraphQL marks its reads.** GraphQL puts a member into its parent under the member's name, which is why R19 still reserves that name on the parent. `Inputs` sets a mapper attribute that tells the creator to take the member from its own property, as in the nested style. The JSON of a plain mapper never has that form, so R4 holds without a second accepted JSON style. SmallRye uses its own mapper and has no such mark.
- KTD8. **JSON that cannot be made fails when used.** The creator and the discriminator method throw, naming the message, the oneof and the reason. Writing the nested style instead would put wrong JSON on the wire without anyone noticing.
- KTD9. **`jackson` becomes a `Feature`,** so it resolves as the others do: file option, then parameter, then default. The loader needs the resolved value, and it is built in four places, so the value lives where they all reach it, on the `FileTable`.

### High-Level Technical Design

How a plain read decides, inside the creator:

```mermaid
flowchart TB
  start["Discriminator and unknown properties"] --> k{"Discriminator?"}
  k -->|"inline member"| own{"Other member's own property set?"}
  own -->|yes| fail2["Fail: two members"]
  own -->|no| move["Move the member's properties out, read them as the member"]
  k -->|"member with its own property"| sel["Select as today"]
  k -->|"unknown name"| own2{"A member's own property set?"}
  own2 -->|yes| fail2
  own2 -->|no| u{"keepUnknowns?"}
  u -->|no| fail1["Fail: unknown member"]
  u -->|yes| none["Oneof unset, name kept"]
  k -->|"absent or null"| p{"A member's own property set?"}
  p -->|yes| sel
  p -->|no| f{"Non-null inline field present?"}
  f -->|no| unset["Oneof unset"]
  f -->|"yes, plain mapper"| fail3["Fail: discriminator missing"]
  f -->|"yes, keepUnknowns"| unset
  move --> rest["The rest becomes jsonExtras"]
  sel --> rest
  none --> rest
  unset --> rest
```

What the generator emits for an inline oneof:

| Jackson for the file | Inline JSON possible | Result |
|---|---|---|
| off | does not matter | No JSON code, option ignored |
| on | yes | Inline JSON |
| on | no: `micronaut_serde`, or a member's file has Jackson off | Everything generates, JSON of this message throws when used |

### Assumptions

- The names in KTD2, KTD3 and KTD5 describe roles. The implementer picks them, with the existing rule that a generated name steps aside from a field's.
- Reading the Jackson 3.2.4 sources supports KTD2 to KTD5: creator any-setters, `getAbsentValue`, errors from a creator that keep their path, and the unwrap check. The project pins 3.3.1, whose sources were not read, and nothing has been run yet. So U3 starts with that proof on 3.3.1.
- A flattened view follows the file of the composite, as its other JSON does. So a composite with Jackson on writes a view's inline oneof inline, whatever the view's own file says about Jackson.
- `RuntimeApi.LEVEL` 1 is newer than release 0.6.0. If a release has shipped it by the time this lands, generated code that needs the new classes raises the level, together with the generator's constant.

### Sequencing

U1 is independent and can be its own pull request. U2 comes before U3, and U4 to U8 build on U3. U9 is last.

### Risks

- **Creator any-setter behaviour.** Records also have the any-setter on the `jsonExtras` component, partly hidden by `@JsonIgnore`. The two may interfere. U3 proves this first, on the pinned Jackson version.
- **Lost data in `keepUnknowns`.** The rewrite sets the extras before the oneof, so the new rule of R18 would drop kept values. The same step also gives the rewriter the JSON of unknown members, which views need later. U4 splits the two and tests both.
- **Paths.** The member is read from a tree with a context of its own, so paths in messages and in the `keepUnknowns` handler can lose their outer part. U3 and U4 test nested positions such as `pets[1].breed`.

---

## Implementation Units

### U1. A build setting that turns Jackson off

- **Goal:** A run can generate without JSON code from a `.proto` it does not own.
- **Requirements:** R27, R28 (for `json_name` and `json_oneof`), R29.
- **Dependencies:** None.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/model/Feature.java`, `ModelLoader.java`, `FileTable.java` and `Views.java` beside it, `plugin/bridge/PluginParameters.java`, `plugin/GenerationRun.java`, `plugin/graphql/GraphQlModel.java`, `plugin/graphql/GraphQlBridge.java`, `plugin/jsonschema/JsonSchemaBridge.java`, `plugin/cli/GeneratorOptions.java`; `gradle-plugin/src/main/java/bijnagte/recordbuf/gradle/GeneratorSettings.java`, `RecordbufPlugin.java`; `maven-plugin/src/main/java/bijnagte/recordbuf/maven/AbstractGenerateMojo.java`, `GeneratorSettings.java`; `site/docs/reference/plugin-parameters.md`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/model/JacksonOptionsTest.java`, `bridge/PluginParametersTest.java`, `cli/GeneratorOptionsTest.java`, `jsonschema/JsonSchemaBridgeTest.java`, `gradle-plugin/src/test/java/bijnagte/recordbuf/gradle/RecordbufPluginTest.java`, `maven-plugin/src/test/java/bijnagte/recordbuf/maven/GeneratorSettingsTest.java`.
- **Approach:** Add `JACKSON` to `Feature` (KTD9) and resolve it once. In `GenerationRun`, the GraphQL input index must also require `file.jackson()`, as the JSON Schema index does, because it reports conflicts before any bridge runs. Drop the two checks that reject a JSON option in a file with Jackson off. In the bridges, tell a file's own option apart from the run's parameter, which decides between no effect and a failure (R29). Only files that end up with Jackson off are concerned. A file that itself sets `jackson = false` and `graphql = true` keeps failing as today. The dynamic well-known types keep failing, and their message names the build setting too.
- **Patterns to follow:** `grpc` in `Feature`, `GeneratorOptions` and both build plugins.
- **Test scenarios:**
  - AE11 without the inline option: a file with a message, `json_name`, `json_oneof` and a service, with `jackson=off`: records and stubs generate, and no source mentions `tools.jackson`, `com.fasterxml.jackson` or `bijnagte.recordbuf.json`.
  - `jackson=off` with a file that sets `recordbuf.jackson = true`: that file has the JSON code.
  - `jackson=off` with a file that sets `recordbuf.graphql = true`: no GraphQL output and no failure. With `graphql=on` as well: a failure that names both settings.
  - The same file with an rpc whose request type is in an imported file that is not generated: no failure.
  - The same two cases for `json_schema`.
  - A file with `recordbuf.jackson = false` and `json_name`: generates, where it failed before.
  - `jackson=off` with a `Struct` field: fails and names the field's type and the setting.
  - A composite whose view is in an imported file: both follow the setting.
  - Each build plugin passes the flag when it is set and leaves it out when it is not.
- **Verification:** With no setting, the generated fixtures are the same as before the unit.

### U2. The option and the model of an inline oneof

- **Goal:** The model knows which members are inline and which property names they have, and names that clash fail.
- **Requirements:** R1, R3, R19, R20, R21, R28, AE11.
- **Dependencies:** U1.
- **Files:** `options/src/main/proto/recordbuf_options.proto`; `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoOptions.java`, `Oneof.java`, `ModelLoader.java`, `Views.java`, a new `InlineOneofs.java`; `plugin/GenerationRun.java`; `plugin/core/CompositeJsonSourceMapping.java`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/model/InlineOneofsTest.java` (new), `OneofLoaderTest.java`, `ViewsTest.java`.
- **Approach:** Follow KTD1 and KTD6. The index runs after `Views` and collects every conflict into one error. The clash check skips files with Jackson off and oneofs that R22 covers. The parent keeps claiming the member's own name (KTD7), but fields of inline members may use it. A cycle of inline members has no finite set of names, so it is a conflict.
- **Patterns to follow:** `Views` for the index, `IdentityCases` for recording a decision on the `Oneof`.
- **Test scenarios:**
  - Covers AE10. `Dog.size` and `Cat.size` with different types: no conflict. `Dog.name` beside `Pet.name`, and `Dog.sku` beside the member `sku`: one error that names each pair.
  - A member field named as the oneof's own discriminator, and one named as a property of another oneof: conflicts.
  - A clash through `json_name`, and one with the alias a renamed field keeps: conflicts.
  - A member that flattens a view, and a member with an inline oneof of its own: their names count.
  - A view with an inline oneof, flattened beside a clashing field: conflict, naming the path.
  - A member of the parent's own type, and two messages that inline each other: conflict, no endless loop.
  - A member `text` with a field `text`: no conflict.
  - A field with the JSON name `jsonExtras` in a member: conflict, as for a parent field.
  - An inline member with the JSON name of a parent field: conflict.
  - The option on a oneof of scalars only: no effect. A clash in a file with Jackson off, or under `micronaut_serde`: generates.
  - Covers AE11. `Pet` with its inline oneof and a service, with `jackson=off`: records, codec and stubs generate, and no source mentions Jackson.
- **Verification:** A schema without the option has the same model and output as before.

### U3. Read and write inline JSON

- **Goal:** A plain `JsonMapper` reads and writes the inline shape of a message.
- **Requirements:** R2, R4 to R11, R14, R15, R20, R23.
- **Dependencies:** U2.
- **Files:** `json/src/main/java/bijnagte/recordbuf/json/JsonOneof.java` and, if it helps, a new class beside it; `json/src/main/resources/META-INF/native-image/io.github.bijnagte.recordbuf/recordbuf-json/reachability-metadata.json`; `generator/src/main/java/bijnagte/recordbuf/plugin/core/JacksonLeafSurface.java`, `RecordSourceMapping.java`, `plugin/types/TypeRefs.java`, `plugin/jsonschema/JsonSchemaGenerator.java`; `docs/known-findings.md`; `fixtures/src/main/proto/inline_oneof.proto` (new), `schema_inputs.proto`. Tests: `json/src/test/java/bijnagte/recordbuf/json/JsonOneofTest.java`, `NativeImageMetadataTest.java`; `generator/src/test/java/bijnagte/recordbuf/plugin/OneofJsonSurfaceTest.java`; `fixtures/src/test/java/bijnagte/recordbuf/fixture/inline/InlineOneofCases.java` and `InlineOneofTest.java` (new), `golden/GoldenCaseRegistry.java`, `all/AllCasesOneofTest.java`.
- **Approach:** Follow KTD2 to KTD5 and the flowchart. The schema's alternative for an inline member (R23) belongs to this unit, because the fixtures validate every Jackson golden against the schemas. Only records with an inline oneof get the new creator shape. All inline oneofs of one message share one map of unknown properties. When a member that was built in Java has a kept property whose name the parent uses, the getter leaves that one out, so no name is written twice.
- **Execution note:** First remove the version skip in `AllCasesOneofTest`. When it passes on the pinned Jackson, remove the finding too. If it fails, keep both and update the finding. Then, before touching the generator, prove the read and the write on a hand-written record in the `json` tests: the any-setter on both creator and component, an absent and a null discriminator, two members that share a name, a hidden component with the discriminator's name, and an error path. Compile it with and without `-parameters`, because the fixtures are compiled without. Stop if a plain mapper cannot do it.
- **Test scenarios:**
  - Covers AE1, AE2, AE3 (default mapper), AE5, AE6, AE7: the reads of the table, with the discriminator first, in the middle and last.
  - Covers AE4. The error of `{"name":"Rex","breed":"Lab"}` names `kind`.
  - AE1 and AE6 written back give the same JSON. An unset oneof writes no `kind`.
  - `{"kind":"text","text":"hi"}` round-trips. With `"kind":"dog"`, the stray `text` is a kept property.
  - `"kind": null` reads as absent, and `{"kind":"dog","sku":null}` as a dog.
  - A wrong type in the set member, a missing `not_null` field in it, and an unparseable `java_type` value: `JsonViolations` gives the path `breed`, and `pets[1].breed` in a list.
  - A renamed member writes its `json_name` as the discriminator. A renamed field reads by its alias.
  - A member from another package, which needs a wrapper record, reads and writes as an identity member does.
  - AE8 with the default mapper fails and names the members the schema has.
  - A mapper that accepts property names in any case reads `{"kind":"dog","Breed":"Lab"}` as a Lab, as it would in the nested style.
  - A message with two inline oneofs, and one with an inline and a nested oneof.
  - Goldens in every applicable format. The protobuf, proto3 JSON and Avro goldens of an inline message match those of the same message in the nested style.
- **Verification:** New goldens are reviewed by hand, existing ones are untouched, and all three fixture modules pass.

### U4. Unknown values and changes in Java

- **Goal:** Nothing a pass-through service reads is lost, and a changed oneof gives JSON that reads back.
- **Requirements:** R12, R13, R16, R17, R18.
- **Dependencies:** U3.
- **Files:** `json/src/main/java/bijnagte/recordbuf/json/KeepUnknowns.java`, `JsonOneof.java`; `generator/src/main/java/bijnagte/recordbuf/plugin/core/RecordSourceMapping.java`, `Unrecognized.java`. Tests: `fixtures/src/test/java/bijnagte/recordbuf/fixture/inline/InlineUnknownsTest.java` (new), `json/src/test/java/bijnagte/recordbuf/json/JsonModuleTest.java`.
- **Approach:** `keepUnknowns` leaves unknown values out when a record is unwrapped, because their place is the app's to say. For the getter of KTD5 the place is known, so that case writes them. A mark on the getter tells the two apart. The handler's path continues from the parent record when the member's tree ends. The builder's setter for the oneof drops the inline names from `jsonExtras`. For that reason `rewriteUnknowns` still calls `rewriter.extras(jsonExtras)` first, but keeps the result in a local and sets it on the builder after the oneof and the views. Both changes apply only to records with an inline oneof, their own or a flattened view's. Other records keep today's code (R2).
- **Test scenarios:**
  - Covers AE1 to AE8 with `keepUnknowns`: each read as the table says, and those that read are written back and compared as trees.
  - `{"kind":"fish","sku":"A-1"}` fails with `keepUnknowns` too, as in the nested style.
  - An unknown enum name and an unknown number in an inline member survive the round trip, are reported by `unknowns()`, and reach the handler with the path `pets[1].size`.
  - `"kind":"fish"` beside `breed`, which only `Dog` has: both are kept.
  - Covers AE9. A cat replaces the dog, and a cleared oneof.
  - A property that no member has survives a change of the oneof.
  - `requireNoUnknowns()` rejects the stray `indoor` of AE3.
  - A record of the app's own that unwraps a recordbuf record writes the same as before.
- **Verification:** The existing `KeepUnknownsTest` and `RejectUnknownsTest` pass unchanged.

### U5. Views and members with structure

- **Goal:** The style works wherever views and oneofs combine.
- **Requirements:** R18, R21.
- **Dependencies:** U4.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/core/CompositeJsonSourceMapping.java`, `ViewSourceMapping.java`; `fixtures/src/main/proto/inline_oneof.proto`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/core/CompositeJsonTest.java`, `CompositeBuilderTest.java`; `fixtures/src/test/java/bijnagte/recordbuf/fixture/inline/InlineViewTest.java` (new).
- **Approach:** The composite's creator holds the unknown properties for the whole view tree and passes them to each view's inline oneof in turn. A nullable view is present when its discriminator is. A non-null inline field without the discriminator fails as in R10 there too, and is kept under `keepUnknowns`. The composite's flat setter for the oneof also drops the inline names from the composite's own extras, because those are kept there and not on the view.
- **Test scenarios:**
  - A composite that requires a view with an inline oneof: the cases of AE1, AE3, AE4 and AE9 on the composite.
  - A nullable view: absent without any of its properties, present with only `kind`, and present with only an unknown `kind` under `keepUnknowns`. AE4 on it fails with the default mapper.
  - A composite of two views, one with an inline oneof and one with an unknown member of a nested oneof, round-trips under `keepUnknowns`.
  - A view whose own file has Jackson off, in a composite with Jackson on: inline.
  - A view two levels deep.
  - An inline member that flattens a view, required and nullable.
  - An inline member with an inline oneof: a round trip with both set, and a missing inner discriminator that fails and names it.
- **Verification:** The Avro and protobuf goldens of the composite are nested as before.

### U6. JSON Schema

- **Goal:** Input definitions accept what a record reads, also for views and nested oneofs.
- **Requirements:** R24, R25.
- **Dependencies:** U5.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGenerator.java`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGeneratorTest.java`, `JsonSchemaDirectionTest.java`; `fixtures/src/test/java/bijnagte/recordbuf/fixture/jsonschema/JsonSchemaReadFormsTest.java`, `JsonSchemaMinimalRecordTest.java`.
- **Approach:** An inline member's alternative also forbids the sibling members that have their own property. The alternative with nothing set forbids the discriminator, and in an input every inline name as well. In an input, to forbid means to allow only null, as in the nested style.
- **Test scenarios:**
  - Every new golden is valid against both definitions, through the existing golden validation.
  - AE1 to AE8 without `keepUnknowns`: an input payload is valid exactly when Jackson reads it.
  - `{"kind":null}` and `{"kind":"dog","sku":null}` are valid inputs.
  - `{"kind":"dog"}` is valid when `Dog` has no required field, and invalid when it has one.
  - A member that is only an input, and one generated in another run: the reference resolves by the existing rules.
  - The metaschema test covers the new document.
- **Verification:** `openapi-typescript` narrows the output type on `kind`, checked by hand. The result goes in the pull request.

### U7. GraphQL inputs

- **Goal:** A GraphQL input reads into a message with an inline oneof.
- **Requirements:** R4.
- **Dependencies:** U5.
- **Files:** `graphql/src/main/java/bijnagte/recordbuf/graphql/Inputs.java`, `json/src/main/java/bijnagte/recordbuf/json/JsonOneof.java`. Tests: `graphql/src/test/java/bijnagte/recordbuf/graphql/InputsTest.java`, `fixtures/src/test/java/bijnagte/recordbuf/fixture/graphql/GraphQlInputTest.java`, `GraphQlJacksonParityTest.java`.
- **Approach:** Follow KTD7. The attribute applies to the whole read, because every message in a GraphQL input is in the nested form.
- **Test scenarios:**
  - `kind: {dog: {breed: "Lab"}}` reads as a dog, at the top level, in a list and through a flattened view.
  - An error in the member keeps the documented path, `input.dog.breed`.
  - Two members set, and no member set: as in the nested style.
  - A member `text` with a field `text`.
  - The `.graphqls` and wiring of an inline message equal those of the nested style.
- **Verification:** No generated GraphQL file changes for an existing fixture.

### U8. Records whose inline JSON cannot be made

- **Goal:** The rest of the output works, and the JSON says why it does not.
- **Requirements:** R22.
- **Dependencies:** U5.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/core/JacksonLeafSurface.java`, `RecordSourceMapping.java`, `CompositeJsonSourceMapping.java`; `json/src/main/java/bijnagte/recordbuf/json/JsonOneof.java`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/MicronautSerdeSurfaceTest.java`, `OneofJsonSurfaceTest.java`; `json/src/test/java/bijnagte/recordbuf/json/JsonOneofTest.java`.
- **Approach:** Follow KTD8. Reading and writing always throw, whether or not a member is set, so the problem shows on first use. A composite that flattens such a view behaves the same.
- **Test scenarios:**
  - Covers AE12. With `micronaut_serde`, the generated source has no annotation Serde rejects, and both JSON directions call the failing helper.
  - A member whose file has Jackson off: the same, with that file named in the message.
  - Writing a message with the oneof unset throws too.
  - With JSON Schema on: a member whose file has Jackson off fails generation with today's error, and under `micronaut_serde` the schema has the inline shape.
  - The helper's message names the message, the oneof and the reason.
  - With `micronaut_serde` and a oneof that has no message member, the output is as today.
- **Verification:** The generated sources of both cases compile.

### U9. Docs and glossary

- **Goal:** Users can choose a style and know its limits.
- **Requirements:** R26, R27.
- **Dependencies:** U1 to U8.
- **Files:** `site/docs/features/json.md`, `features/evolution.md`, `features/graphql.md`, `reference/options.md`, `reference/json-schema.md`, `reference/bindings.md`, `reference/plugin-parameters.md`; `CONCEPTS.md`; `AGENTS.md`; `docs/solutions/design-patterns/jackson-oneof-discriminator-naming.md`; `samples/petstore-micronaut/SERDE.md`.
- **Approach:** Show both styles side by side with one example. Say when to choose each, that switching breaks JSON clients, and what the default mapper and `keepUnknowns` do with a missing discriminator. State the limits of Serde and SmallRye. Show how a gRPC-only client turns Jackson off. `AGENTS.md` gets the option and the next free tag, 50029.
- **Test scenarios:** Test expectation: none -- documentation only.
- **Verification:** The docs site builds, and its snippets match generated output.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Module tests while working | `./gradlew :recordbuf-generator:test :recordbuf-json:test :recordbuf-graphql:test` | U1 to U8 |
| Fixtures in every proto mode | `./gradlew :recordbuf-fixtures-direct:check :recordbuf-fixtures-native:check :recordbuf-fixtures-both:check` | U3 to U7 |
| New goldens only | `./gradlew :recordbuf-fixtures-native:seedGoldens`, then no change to an existing golden | U3, U5 |
| Build plugins | `./gradlew -p gradle-plugin check`, `./gradlew -p gradle-plugin/smoke check`, `./gradlew mavenPluginBuild` | U1 |
| Unchanged output | Diff the generated sources and schemas of the existing fixtures before and after | U1 to U8 |
| Public API | `./gradlew apiCheck` | U3, U4, U7, U8 |
| Oldest libraries | `./gradlew compatTest -Pcompat=oldest` | Before the pull request |
| Everything | `./gradlew spotlessApply build` | Before the pull request |

---

## Definition of Done

- Every requirement R1 to R29 is met, and each acceptance example has a test. R25 is checked by hand.
- `./gradlew build` is green, with no lowered coverage minimum and no changed golden.
- A schema without the option, in a run without the `jackson` setting, generates the same files as before.
- The same `.proto` with an inline oneof generates with Jackson on, with Jackson off and with `micronaut_serde`.
- The docs, the glossary and `AGENTS.md` describe the option and the setting.
- Code from abandoned attempts is removed.
- A pull request is open that closes #134.
