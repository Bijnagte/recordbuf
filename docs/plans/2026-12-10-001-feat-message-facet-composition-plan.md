---
title: Message View Composition - Plan
type: feat
date: 2026-12-10
topic: message-facet-composition
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Message View Composition - Plan

## Goal Capsule

- **Objective:** Let a message compose other messages ("views") so its record exposes their fields flat, implements a generated view interface per required view, and still hands back each view as its own typed record. Restructure the petstore sample around it to remove nullable id/metadata cases and give identifiers their own types.
- **Product authority:** the repo owner; `STRATEGY.md` track *Domain-model ergonomics*, bounded by the *Wire compatibility vs. reference* and *Round-trip fidelity* metrics. The Product Contract below is the what; the Planning Contract is the how.
- **Stop conditions:** a change to the content of an existing golden; lowering a JaCoCo minimum; any diff in generated output for a schema that declares no view and flattens no field (R30). Each is surfaced, not worked around (root `AGENTS.md`).
- **Execution profile:** Deep, phased (A core → B JSON → C GraphQL → D id views → E fixtures → F samples → G docs). Phases A–E land before the petstore changes.
- **Tail ownership:** the executor runs `./gradlew build` green (it builds every sample) and the R30 diff before declaring done.
- **Open blockers:** none.
- **Product Contract preservation:** changed R10, R19 and the Summary. A composite implements a view's interface only when that view is `not_null`, because a nullable view's flat accessors can't satisfy a non-null interface method. Added R36 (`to<View>()` on every view) and AE9. The Outstanding Questions are resolved into Key Technical Decisions. The concept was renamed from "facet" to "view" throughout.

---

## Product Contract

### Summary

A message marked as a view gets a generated `<Message>View` interface. A composite message can flatten view-typed fields: its record keeps each view as a component, exposes the view's fields as flat accessors, and implements the interface of each view it requires. The petstore sample is rebuilt on `PetId`/`PetData`/`PetMetadata` and `OrderId`-style views, with id views used for every reference, including repeated refs. Composite id keys are exercised in the fixtures.

### Problem Frame

The petstore `Pet` mixes three concerns in one message: a server-assigned id, user-supplied data and server metadata. Because `CreatePet` and `UpdatePet` take a whole `Pet`, the id and `added_at` are nullable everywhere, including in places where they are always present. Identifiers are raw `UUID` strings repeated across `GetPetRequest`, `DeletePetRequest`, `Order.pet_ids`, `AdvanceOrderRequest` and the order events. The types don't record which UUID belongs to which entity, so a method can't accept "anything that identifies a pet".

Proto has no inheritance or mixins. Today `(recordbuf.java_interface)` only adds an `implements` clause for a hand-written interface. `(recordbuf.entity)` and `(recordbuf.ref)` assume a single-field key whose Java type must match the referencing field's type, and the GraphQL bridge emits no SDL `interface`.

### Key Decisions

- **One word for the concept: view.** A *view* is a message that composites flatten (`PetId`, declared with `(recordbuf.view)`). Its *view interface* (`PetIdView`) is the contract that the view's own record, and every composite that requires the view, implements. There is no separate "facet" term.
- **The feature is opt-in.** Nothing changes unless a schema declares a view or flattens a field. Declaring a view, or flattening a field (which infers the view within the run), is the only trigger, and every message and file that uses neither generates the same output as today.
- **The view nesting is real on the wire.** A composite declares view-typed fields (`PetData data = 2`), so protoc, protobuf-java, grpc-java and the protobuf binary and proto3 JSON forms all see nested messages. Avro nests too. Only the Java record's accessors, Jackson JSON, JSON Schema and GraphQL are flat. This keeps recordbuf at zero divergence from the reference, at the cost of the Jackson and proto3 JSON shapes differing for composites.
- **Flattening exists to give types a regular shape that interfaces can describe.** Protobuf has no interfaces. In Java and in TypeScript, a method that takes an interface accepts any type that has that interface's fields. A `PetIdView` parameter accepts a `Pet`, a `PetId` or any request that carries one, and a TypeScript client typed from the JSON Schema or GraphQL gets the same structural reuse. The flat surfaces (Java accessors, Jackson JSON, JSON Schema, GraphQL) are the ones those consumers program against, so they flatten. The wire nests because protobuf has no other way to express composition.
- **Views are stored as components, and the flat accessors delegate to them.** The record holds `PetId petId, PetData data, PetMetadata metadata`, and `pet.name()` reads through `data`. Each view keeps its own unknown fields and presence, so round-trip fidelity costs nothing, and extracting a view is a plain accessor. The canonical constructor, `equals` and `toString` are nested, not flat.
- **A flattened view is nullable unless declared required.** A null view means it was absent on the wire, which keeps protobuf presence exact. A view field that carries `(recordbuf.constraints)` `not_null` is a non-null component: an absent one is a decode violation and an omitted one a construction violation, so callers never null-check it. A view's leaves keep their own nullability, and a flat leaf accessor on a nullable view returns null when the view is absent.
- **A composite implements a view's interface only when it requires that view.** A nullable view's flat accessors may return null, which a non-null interface method can't allow. Views are a promise that the fields exist.
- **The default interface name is `<Message>View`,** overridable by a global rule, a per-file rule, or an explicit name on the view.
- **A message becomes a view by declaration, or by inference within one generation run.** Explicit declaration is the only path that works when the view is generated in another module.
- **Id views replace raw ids everywhere,** including repeated refs, because ids can be composite keys, and a list of composite keys can't be flattened into scalars.

```mermaid
flowchart TB
  F[".proto: Pet { PetId pet_id; PetData data; PetMetadata metadata } (flatten)"]
  F --> W["Protobuf binary / proto3 JSON: nested"]
  F --> A["Avro: nested records"]
  F --> J["Java record: view components + flat accessors; implements PetIdView, PetDataView, PetMetadataView (required views)"]
  F --> K["Jackson JSON + JSON Schema: flat"]
  F --> G["GraphQL: flat Pet implements PetIdView & PetDataView & PetMetadataView"]
```

### Requirements

**Declaring views and composites**

- R1. A message can be declared a view by an option. A view's record implements its own generated view interface.
- R2. Within one generation run, a message whose own file is generated in that run, and that is flattened somewhere in that run but not declared a view, is treated as a view.
- R3. A field whose type is a view can be marked flattened. Flattening a message that is neither declared nor inferred as a view in the run fails generation.
- R4. Only singular message fields can be flattened. Flattening a repeated, map or oneof-member field fails generation.
- R5. A composite may mix flattened views with its own direct fields.
- R6. Generation fails when a composite would get the same accessor, JSON property or GraphQL field name twice. That covers two view leaves, a leaf and a direct field, and a leaf and a view field's own accessor or a carrier accessor (`unknownFields`, `jsonExtras`). View interfaces never declare carrier accessors.
- R30. A message or file that declares no view and flattens no field generates output identical to today on every surface.
- R31. A view may itself flatten other views. The composite exposes every leaf of the whole view tree flat, and each view interface extends the interfaces of the views it requires.
- R32. Generation fails when the view tree has a cycle, or when a composite reaches the same view through two flattened paths (a diamond).
- R35. A view may contain oneofs, and they flatten like fields. The composite exposes each oneof's sealed accessor, its Jackson discriminator and members, and its GraphQL union field, and the view's Java and SDL interfaces declare them. Oneof names join R6's collision check.

**Interface naming**

- R7. The default view interface name is the view's message name plus `View`.
- R8. A global plugin-level rule and a per-file rule can set the view interface prefix and/or suffix. Per-file overrides global.
- R9. A view can name its view interface explicitly, which overrides every rule.

**Generated Java**

- R10. A composite record holds each flattened view as a component and implements the view interface of each view field marked `not_null`.
- R11. A composite exposes each view leaf through its flat accessor, and each view whole through the view's accessor.
- R12. A flattened view component is null exactly when the view is absent, so a present-but-empty view re-encodes as present. A view field marked `not_null` is non-null, and its absence is reported as a field violation on decode and construction.
- R13. The composite builder accepts whole views and flat leaf setters. A leaf setter changes that leaf in its view.
- R14. A composite keeps its own unknown fields, and each view keeps its own, through every round trip on protobuf binary, proto3 JSON and Avro.
- R36. Every view interface declares a `to<View>()` method returning the view record. A view returns itself, and a composite returns its component, so any value of a view converts to the typed view.

**Serialization surfaces**

- R15. Protobuf binary and proto3 JSON (Interop) encode a composite with nested views, byte- and value-identical to protobuf-java.
- R16. Jackson JSON encodes a composite with the view leaves as properties of the composite, and decodes the same flat shape.
- R17. The generated JSON Schema describes the flat Jackson shape.
- R18. Avro represents each flattened view as a nested record.
- R34. Unknown data round-trips within the format it arrived in, never across formats, as today. On flat Jackson, the composite alone keeps unknown properties and writes them back, so a client can pass through and detect data it doesn't recognize. This holds on the plain Jackson shape and under `micronaut_serde=on`.

**GraphQL**

- R19. Each view that some generated output type requires gets an SDL `interface`, named like its Java view interface.
- R20. A composite output type is flat and declares that it implements the interface of each view it requires. A view's own output type, when it has one, implements its interface too.
- R21. A composite input type is flat. GraphQL input types have no interfaces, so none are declared.

**Identity views, entity keys and refs**

- R22. An entity can name a flattened id view as its key. The key is then all of that view's leaves, which may be more than one, and the federation `@key` lists them flat.
- R23. A ref field can be typed as an id view, singular or repeated. The ref matches the target entity by view type instead of by key field Java type, and its GraphQL edge resolves through the target's loader for that key.
- R24. Composite (multi-field) id views work for entity keys, refs and edges, and the fixtures exercise them.
- R25. The existing single-field `(recordbuf.entity)` key and `(recordbuf.ref)` forms keep working.

**Petstore sample**

- R26. `Pet` composes `PetId`, `PetData` and `PetMetadata`, and `Order` composes an `OrderId` view with its data and metadata.
- R27. `CreatePet` takes `PetData`. `UpdatePet` takes a request that flattens `PetId` and `PetData`.
- R28. Every request, event and ref that carries a pet or order id uses the id view, including `Order.pet_ids` as a repeated `PetId`, and the order-id fields that are plain strings today.
- R29. Every sample (Spring, DGS, Micronaut, Quarkus) and the shared scenario suite pass on the restructured proto, with the Quarkus copy kept identical in shape.
- R33. In the petstore, every composite's id and metadata views are `not_null`, and so are the id leaves (`PetId.id`, `OrderId.id`) and the server-set metadata leaves (`added_at`, `placed_at`). A `Pet` or `Order` read from any rpc has a non-null `id()` and timestamp. Data-only inputs such as `CreatePet(PetData)` carry neither.

### Acceptance Examples

- AE1. **Covers R12, R14.** **Given** a protobuf-encoded `Pet` whose `metadata` is optional, **when** it is decoded with no `metadata` sub-message, **then** `pet.metadata()` and `pet.addedAt()` are null and re-encoding writes no `metadata`. When it is decoded with an empty `metadata`, re-encoding writes the empty sub-message, as protobuf-java does. When `pet_id` is `not_null` and absent, decode reports a field violation. Unknown fields of `data` survive every case.
- AE2. **Covers R11, R13.** **Given** `Pet.builder().name("Rex").petId(id)`, **when** built, **then** `pet.data().name()` is `"Rex"` and `pet.petId()` equals `id`.
- AE3. **Covers R15, R16.** **Given** one `Pet` value, **when** it is written as Jackson JSON, **then** `id`, `name` and `addedAt` are top-level properties. When written as proto3 JSON, they sit under `petId`, `data` and `metadata`.
- AE4. **Covers R6.** **Given** a composite that flattens two views that each have a `name` field, **when** generating, **then** generation fails and names both views and the field.
- AE5. **Covers R3, R2.** **Given** a file that flattens a message from an imported file that is not in the run and not declared a view, **when** generating, **then** generation fails and asks for the view declaration.
- AE6. **Covers R22, R24.** **Given** an entity keyed by an id view with two fields, **when** the GraphQL bridge runs, **then** the federation key lists both flat fields and a repeated ref to that entity resolves through its loader.
- AE7. **Covers R31, R32.** **Given** `OrderLineId` flattens a required `OrderId` and adds `line`, and `OrderLine` flattens `OrderLineId`, **when** generating, **then** `orderLine.orderId()`, `orderLine.line()` and `orderLine.orderLineId().orderId()` all work, and `OrderLineIdView` extends `OrderIdView`. A composite that flattens two views that both flatten `OrderId` fails generation.
- AE8. **Covers R35.** **Given** `PetData` holds `oneof kind { Dog; Cat; Bird }` and `Pet` flattens `PetData`, **when** a dog `Pet` is written, **then** `pet.kind()` returns the sealed `Dog` case. The Jackson JSON has the same `kind` discriminator and flat members as today's `Pet`, and GraphQL `Pet` and `PetDataView` both expose the `kind` union field.
- AE9. **Covers R10, R36.** **Given** `Pet` requires `pet_id` and `data` but `metadata` is nullable, **when** generating, **then** `Pet` implements `PetIdView` and `PetDataView` but not `PetMetadataView`, `pet.addedAt()` is `@Nullable`, and `pet.toPetId()` returns the `petId` component while `petId.toPetId()` returns `petId` itself.

### Scope Boundaries

- Flattening repeated, map or oneof-member fields (rejected by R4).
- A flat Avro mode, or any option to choose Avro's composite shape.
- Changing the shape of a non-composite message on any surface, other than a view implementing its generated view interface in Java and GraphQL (R1, R20).
- Migrating existing persisted petstore data. The sample's wire break is accepted.

### Deferred to Follow-Up Work

- Closing the `docs/known-findings.md` entry "SmallRye GraphQL cannot take `Pet` as an input type". `CreatePet(PetData)` may close it, but this plan only re-tests and updates the entry.
- A docs-site view guide beyond the reference updates in U13.

### Dependencies / Assumptions

- Quarkus/SmallRye code-first GraphQL builds its schema from Java types. The composite's flat accessors are record-body methods, not interface defaults, which gives SmallRye the best chance of seeing them. A residual failure is logged in `docs/known-findings.md` with a disabled scenario in `QuarkusGaps`, as for the existing ones. R29 then holds with that logged gap.
- Inferring views within a run means one view file can produce a view interface in one build and not in another, depending on which files share the run. This is accepted. Explicit declaration avoids it.

### Sources / Research

- `samples/proto/petstore/v1/petstore.proto`: the current Pet, Order and request messages.
- `options/src/main/proto/recordbuf_options.proto`: `java_interface`, `entity` (`EntityKey`, single key field), `ref` (key type must match the id field's type), `graphql_usage`. Extension tags end at 50024.
- `docs/solutions/design-patterns/jackson-oneof-discriminator-naming.md`, `recordbuf-jackson-json-surface.md`, `unknown-field-capture-reemit.md`, `oneof-identity-subtypes.md`, `graphql-format-bridge-opt-in-design.md`, `json-schema-bridge-design.md`, `builder-carrier-chunked-decode-for-wide-messages.md`, `generated-java-through-the-codegen-source-ast.md`; `docs/solutions/logic-errors/generated-imports-shadowed-by-declared-member-types.md`; `docs/solutions/tooling-decisions/enable-nullaway-null-checks.md`.
- `docs/known-findings.md`: the Quarkus/SmallRye `Pet` input entry and the "message named like its own oneof" finding.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **Option shapes.** Three new extensions, appended after tag 50024 in `options/src/main/proto/recordbuf_options.proto`:
  - `(recordbuf.view)`, a MessageOptions message (`ViewOptions { optional string name = 1; }`), declares a view. An empty `{}` takes the naming rules.
  - `(recordbuf.flatten)`, a FieldOptions bool, flattens a field.
  - `(recordbuf.view_naming)`, a FileOptions message (`ViewNaming { optional string prefix; optional string suffix; }`), sets the per-file rule.
  - The global rule is two plugin parameters, `view_prefix` and `view_suffix`, in `PluginParameters`. Precedence: explicit `name` > file rule > plugin parameters > `""`/`"View"`.
  - `(recordbuf.entity)` and `(recordbuf.ref)` gain no new members: `entity {key: "pet_id"}` may name a flattened id view field, and a `ref` may sit on a field typed as an id view. The options and error messages use proto field names, as today.
- KTD2. **One request-wide view index, computed once per run.** A new `model/Views` is built in `GenerationRun` beside `IdentityCases` and `GraphQlInputs`, from `plainModels` plus `FileTable` descriptors for imported files. It owns inference (R2), the undeclared-view error (R3), cycle and diamond checks (R32), the collision check (R6, R35) and view interface name resolution (R7–R9). It collects every conflict into one `IllegalStateException`, and records its results on the model (new `Message`/`Field` components), so every writer reads stored facts and none re-derives them. This is the `IdentityCases` precedent.
- KTD3. **Flat accessors are methods in the composite record body,** not interface defaults. Each delegates to the component, and a nullable view guards for null and is `@Nullable` (NullAway). A transitive leaf delegates to the inner view's own flat accessor, so nesting needs no special case. Body methods also keep SmallRye's reflection on the record class.
- KTD4. **View interface contents and placement.**
  - A view interface declares the view's leaf accessors, its oneof accessors and `to<View>()`. It extends the interfaces of the views it requires, and declares nullable flat accessors for the views it doesn't require.
  - A top-level view's interface is its own top-level file in the view's Java package. A nested view's interface is a nested interface beside the nested record.
  - Every view interface gets a `GeneratedDocs` Javadoc and is built only through `J`.
  - A required leaf is non-null in the view interface. Leaf nullability follows the existing `isComponentNullable` / `isRequired` rules.
- KTD5. **The builder keeps a lazy sub-builder per view.** A flat leaf setter creates the view's sub-builder on first use, and a whole-view setter replaces it. `build()` builds the sub-builders and leaves a never-touched view null, so a `not_null` view that was never set still reports its construction violation. The wide-message chunked decode keeps calling whole-view setters, and view leaves are not counted as codec slots.
- KTD6. **Flat Jackson uses one composite creator plus flat getters, not `@JsonUnwrapped`.**
  - The composite's `fromJson` takes the flat leaves (and the views' oneof members and discriminators) and builds each view through its builder.
  - View components are `@JsonIgnore` and the flat accessors carry `@JsonProperty`. View oneofs reuse the per-member getter path that identity oneofs and Serde use today.
  - A view is present when any of its properties is present. A `not_null` view with none present is a violation.
  - Only the composite's `jsonExtras` captures unknown properties (R34). The views' own extras stay empty when read through a composite.
  - The same shape is generated under `micronaut_serde=on`. View holders and carriers stay out of the creator parameters, which is the SmallRye rule in `docs/known-findings.md`.
- KTD7. **JSON Schema composes required views by reference and inlines nullable ones.** A composite's definition is `allOf: [{$ref: <view def>}…]` for each `not_null` view, so TypeScript generators produce types built from the view types. A nullable view's properties are inlined without `required`, because the view's own `required` list would wrongly apply. The schema stays open, and the flat Jackson goldens validate against it.
- KTD8. **GraphQL.**
  - `GraphQlModel` gains an `InterfaceDecl` per required view and an implements list on `ObjectDecl`.
  - View slots expand into `PlainSlot`/`UnionSlot` entries that read the flat accessors, and input slots expand the same way.
  - The interface's TypeResolver is generated like `unionWiring`, as an `instanceof` chain over the implementing records.
  - Flat inputs work through the existing `Inputs` → Jackson `convertValue` path because of KTD6.
- KTD9. **Id-view keys.**
  - `Relations` accepts an entity key naming a flattened singular view field, and a ref field typed as the same view message as the target's key. The single-field rules are unchanged (R25).
  - `EntityDecl` becomes a list of key leaves, and `@key(fields:)` joins them with spaces.
  - Loaders are keyed by the view record with its unknown fields and `jsonExtras` cleared. A generated key-normalizing step runs before every `loadOne`/`loadMany`, and the `_entities` path builds the key with Jackson `convertValue` from the representation into the view record.
  - The default loader name stays `DataLoaders.name(Target.class)`.
  - `EdgeSlot` holds a message id field, and `unsetCheck` treats null as unset.
- KTD10. **The codec, Interop, Avro and gRPC need no change.** Views are ordinary nested message fields to `MessageCodec`, `InteropSourceMapping`, `AvroConverterSourceMapping` and the gRPC marshallers. Their tests are verification only.
- KTD11. **R30 is proven by a diff, not argued.** The generated trees of the fixtures and every sample are captured before U1 and compared after each phase. Any difference in a file that has no view or flatten option is a stop condition.

### High-Level Technical Design

Generation flow with the new pass:

```mermaid
flowchart TB
  D["CodeGeneratorRequest"] --> FT["FileTable (all files)"]
  D --> ML["ModelLoader per generated file\nreads view / flatten / view_naming"]
  ML --> PM["plainModels"]
  PM --> IC["IdentityCases (existing)"]
  PM --> FX["Views (new): infer, validate, name views,\ncycles, diamonds, collisions"]
  FT --> FX
  PM --> GI["GraphQlInputs (existing)"]
  FX --> M["Model with view facts"]
  IC --> M
  M --> R["RecordSourceMapping: components, flat accessors,\nimplements views, to-View, builder, Jackson creator"]
  M --> V["View interface files (new)"]
  M --> JS["JSON Schema: allOf views"]
  M --> GQ["GraphQL: interfaces, flat slots, id-view keys"]
  M --> AV["Avro / Interop / codec: unchanged"]
```

Directional shape of the generated Java (a sketch for review, not the emitted text):

```text
interface PetIdView      { UUID id();  PetId toPetId(); }
interface PetDataView    { String name(); Kind kind(); ...; PetData toPetData(); }
record PetId(UUID id, UnknownFields unknownFields) implements PetIdView { toPetId() -> this }
record Pet(PetId petId /*not_null*/, PetData data /*not_null*/, @Nullable PetMetadata metadata,
           Map jsonExtras, UnknownFields unknownFields)
    implements PetIdView, PetDataView {
  UUID id()               -> petId.id()
  String name()           -> data.name()
  @Nullable Instant addedAt() -> metadata == null ? null : metadata.addedAt()
  PetId toPetId()         -> petId
}
```

Directional proto usage:

```text
message PetId  { option (recordbuf.view) = {}; string id = 1 [java_type UUID, constraints {not_null}]; }
message Pet    { option (recordbuf.entity) = {key: "pet_id"};
                 PetId pet_id = 1 [(recordbuf.flatten) = true, (recordbuf.constraints) = {not_null: true}];
                 PetData data = 2 [(recordbuf.flatten) = true, (recordbuf.constraints) = {not_null: true}];
                 PetMetadata metadata = 3 [(recordbuf.flatten) = true, (recordbuf.constraints) = {not_null: true}]; }
message Order  { ...; repeated PetId pet_ids = 2 [(recordbuf.ref) = {type: "Pet", edge: "pets"}]; }
```

### Sequencing

```mermaid
flowchart LR
  U1 --> U2 --> U3 --> U4
  U3 --> U5 --> U6
  U5 --> U7
  U2 --> U8 --> U9
  U7 --> U9
  U4 --> U10
  U6 --> U10
  U9 --> U10
  U10 --> U11 --> U12 --> U13
```

---

## Implementation Units

| U-ID | Title | Key files | Depends on |
|---|---|---|---|
| U1 | View options and model | `options/.../recordbuf_options.proto`, `model/ProtoOptions`, `model/ModelLoader`, `model/Message`, `model/Field`, `bridge/PluginParameters` | none |
| U2 | Request-wide view index | `model/Views` (new), `GenerationRun` | U1 |
| U3 | View interfaces and composite record surface | `core/RecordSourceMapping`, `core/ViewSourceMapping` (new), `GenerationRun` | U2 |
| U4 | Composite builder | `core/RecordSourceMapping` (builder) | U3 |
| U5 | Flat Jackson read and write | `core/RecordSourceMapping` (Jackson, Serde) | U3 |
| U6 | JSON Schema composition | `jsonschema/JsonSchemaGenerator` | U5 |
| U7 | GraphQL interfaces and flat types | `graphql/GraphQlModel`, `GraphQlSchemaGenerator`, `GraphQlWiringSourceMapping` | U5 |
| U8 | Id-view entity and ref validation | `model/Relations` | U2 |
| U9 | Id-view federation, edges and loaders | `graphql/*`, `graphql/` runtime module | U7, U8 |
| U10 | View fixtures and goldens | `fixtures/src/main/proto/view*.proto`, `fixtures/src/test/proto/graphql_views.proto`, `fixture/view/` | U4, U6, U9 |
| U11 | Petstore proto and Spring sample | `samples/proto/...`, `samples/petstore/`, `samples/scenarios/` | U10 |
| U12 | DGS, Micronaut and Quarkus samples | `samples/petstore-dgs/`, `samples/petstore-micronaut/`, `samples/petstore-quarkus/` | U11 |
| U13 | Documentation | `site/docs/reference/*`, `site/docs/guides/petstore.md`, `README.md`, `CONCEPTS.md` | U12 |

Paths under `generator/src/main/java/bijnagte/recordbuf/plugin/` are abbreviated as `<area>/<Class>`.

### Phase A: Core

### U1. View options and model

- **Goal:** Declare and read `(recordbuf.view)`, `(recordbuf.flatten)`, `(recordbuf.view_naming)` and the `view_prefix`/`view_suffix` plugin parameters.
- **Requirements:** R1, R3, R4, R8, R9.
- **Dependencies:** none.
- **Files:** `options/src/main/proto/recordbuf_options.proto`; `generator/src/main/java/bijnagte/recordbuf/plugin/model/{ProtoOptions,ModelLoader,Message,Field,ProtoFile}.java`; `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/PluginParameters.java`; tests `generator/src/test/java/bijnagte/recordbuf/plugin/model/ViewOptionTest.java`, `.../bridge/PluginParametersTest.java`.
- **Approach:**
  - Add the extensions per KTD1, with the same comment style as their neighbours.
  - Add `ProtoOptions` accessors using the `hasExtension ? get : null` pattern.
  - Add new `@RecordBuilder` components with `@param` docs: a view declaration with an optional interface name on `Message`, a flatten flag on `Field`, and the file naming rule on `ProtoFile`.
  - `ModelLoader` rejects flatten on a non-message, repeated, map or oneof-member field (R4), in the existing `recordbuf.<option> is set on field "<name>" but …` style.
- **Patterns to follow:** `ProtoOptions.entity`/`graphqlUsage`; `ModelLoader.requireApplicableConstraints`; `PluginParameters.knownKeys`.
- **Test scenarios:**
  - A message with `view {}` loads with a view declaration and no interface name. `view {name: "Identified"}` keeps the name.
  - Flatten on a singular message field loads. On a string, repeated message, map or oneof member, it fails and names the field.
  - `view_naming {suffix: "Shape"}` is read onto the file model. `view_prefix=I` and `view_suffix=` parse, and an unknown parameter still fails.
  - A schema with none of the options loads a model equal to today's (new components at their defaults).
- **Verification:** generator unit tests pass. `options` still has no Java sources and publishes the proto.

### U2. Request-wide view index

- **Goal:** Compute view facts once per run and fail fast on invalid view graphs.
- **Requirements:** R2, R3, R6, R7–R9, R31, R32, R35.
- **Dependencies:** U1.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/model/Views.java` (new), `generator/src/main/java/bijnagte/recordbuf/plugin/GenerationRun.java`, `model/Message.java`/`Field.java` (stored results); test `generator/src/test/java/bijnagte/recordbuf/plugin/model/ViewsTest.java`.
- **Approach:**
  - Build the index from `plainModels` (generated files) and `FileTable` descriptors (imports) per KTD2.
  - A flattened message is a view when it is declared (read from its descriptor if it is imported), or when it is undeclared and its file is in `file_to_generate` (R2). Otherwise the index records an error (R3).
  - Walk each composite's flatten tree. Detect cycles and diamonds by view type along the paths.
  - Compute the flat name set (accessor, JSON name, GraphQL name), including oneofs, discriminators, view accessors, `to<View>` and the reserved carriers. Report clashes.
  - Resolve view interface names by KTD1 precedence. A view interface name that equals a type the file declares, or the view's own oneof interface name, is a clash too (known finding: a message named like its own oneof).
  - Store the results on the model. Collect all errors and throw once.
- **Patterns to follow:** `model/IdentityCases.java` (run-wide pass, stored results, same-run rule); `GraphQlInputs` clash collection.
- **Test scenarios:**
  - Covers AE5: a flatten of an undeclared imported view fails with the declaration hint. A declared imported view passes. An undeclared same-run view is inferred.
  - Covers AE4: two views with `name` fail, naming both. A leaf named `metadata` beside a `metadata` view fails. A leaf named `unknownFields` fails.
  - Covers AE7: nested flattening resolves leaves transitively. A diamond through two views fails. A direct and an indirect cycle fail.
  - A oneof in a view whose name collides with a composite field fails.
  - Naming precedence: explicit name, then file rule, then plugin parameter, then the default, each overriding the next.
  - A run without view options produces an empty index and unchanged models.
- **Verification:** unit tests pass. Errors read like the existing load errors.

### U3. View interfaces and composite record surface

- **Goal:** Emit view interfaces and give composites flat accessors, view `implements`, and `to<View>()`.
- **Requirements:** R1, R10, R11, R12, R31, R35 (Java), R36.
- **Dependencies:** U2.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/core/ViewSourceMapping.java` (new), `core/RecordSourceMapping.java`, `core/GeneratedDocs.java`, `GenerationRun.java` (view file emission), `config/checkstyle/checkstyle.xml` (only if a new codegen node record needs IllegalInstantiation coverage); tests `generator/src/test/java/bijnagte/recordbuf/plugin/core/{ViewEmissionTest,CompositeRecordEmissionTest}.java`.
- **Approach:**
  - View interfaces follow KTD4. Composite accessors follow KTD3.
  - A view record implements its own view and returns `this` from `to<View>()`. A composite implements the interfaces of its `not_null` views after the user's `java_interface` entries and returns the component from `to<View>()`.
  - View oneofs: the composite exposes the view's sealed accessor by delegation and does not re-declare the oneof types.
  - Every type reference goes through `TypeRef`/`recordRef.sub(...)`, never through simple names.
- **Execution note:** Capture the R30 baseline trees (KTD11) before changing any emission code.
- **Patterns to follow:** `ImplementsClauseEmissionTest`; `GeneratedDocs.generated`; `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`.
- **Test scenarios:**
  - Covers AE9: `Pet` implements `PetIdView` and `PetDataView` but not `PetMetadataView`; `addedAt()` is `@Nullable`; `toPetId()` returns the component, and on `PetId` returns itself.
  - Covers AE7: `OrderLineIdView extends OrderIdView`, and `orderLine.orderId()` delegates through two levels.
  - Covers AE8: `pet.kind()` returns the `PetData` oneof value.
  - A nested view message gets a nested view interface. A top-level one gets its own file with a Javadoc.
  - A composite with `java_interface` lists the user interface first.
  - The output compiles under NullAway in the fixtures (U10).
- **Verification:** unit tests pass, and the R30 diff is clean for non-view schemas.

### U4. Composite builder

- **Goal:** Flat leaf setters and whole-view setters on composite builders.
- **Requirements:** R12, R13.
- **Dependencies:** U3.
- **Files:** `core/RecordSourceMapping.java` (`emitBuilder`, copy constructor); test `generator/src/test/java/bijnagte/recordbuf/plugin/BuilderEmissionTest.java` (extend), `.../core/NullRejectionEmissionTest.java` (extend).
- **Approach:** Use lazy sub-builders per KTD5. The copy constructor seeds sub-builders from the view values, and `toBuilder()` round-trips. Leaf setters delegate through nested views.
- **Patterns to follow:** existing `emitBuilder`; `builder-carrier-chunked-decode-for-wide-messages.md`.
- **Test scenarios:**
  - Covers AE2: `Pet.builder().name("Rex").petId(id)` builds `data.name == "Rex"`.
  - Setting a whole view and then a leaf edits a copy of that view, and the original is unchanged.
  - A builder that never touches a `not_null` view fails construction with a field violation. A nullable view left untouched stays null.
  - `toBuilder().build()` equals the original, including the views' unknown fields.
  - A wide composite (more than 16 slots) still decodes through the chunked builder path.
- **Verification:** unit tests pass. The fixture composites in U10 build and round-trip.

### Phase B: JSON

### U5. Flat Jackson read and write

- **Goal:** Flat Jackson JSON for composites on the plain and Serde shapes.
- **Requirements:** R16, R34, R35 (Jackson).
- **Dependencies:** U3.
- **Files:** `core/RecordSourceMapping.java` (`jsonCreatorSurface`, Jackson annotations, Serde branch); tests `generator/src/test/java/bijnagte/recordbuf/plugin/core/{JacksonSurfaceMappingTest,JsonAnySurfaceTest}.java`, `.../MicronautSerdeSurfaceTest.java`.
- **Approach:** Follow KTD6. View components are not creator parameters, which keeps SmallRye input shapes free of holders. Run the "spike first" check: a minimal composite round-trips through plain Jackson and Serde before the full emission.
- **Execution note:** Start with a failing fixture-level round trip (a composite with a view oneof and an unknown property) on both shapes, then implement.
- **Patterns to follow:** identity-oneof per-member getters (`RecordSourceMapping.emitOneof`); `jackson-oneof-discriminator-naming.md`; `recordbuf-jackson-json-surface.md`.
- **Test scenarios:**
  - Covers AE3: a `Pet` writes `id`, `name` and `addedAt` top-level, and reads back equal.
  - Covers AE8: a dog `Pet` writes `kind` plus the dog members flat, as today's `Pet` does.
  - An unknown top-level property is kept in the composite's `jsonExtras` and re-emitted. The views' `jsonExtras` stay empty.
  - A nullable view with no properties reads as null. A `not_null` view with no properties reports a violation.
  - Under `micronaut_serde=on` the same JSON is produced and read.
- **Verification:** unit tests pass. The Jackson goldens in U10 round-trip.

### U6. JSON Schema composition

- **Goal:** The JSON Schema describes composites per KTD7.
- **Requirements:** R17.
- **Dependencies:** U5.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGenerator.java`; test `generator/src/test/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGeneratorTest.java`.
- **Approach:** Required views use `allOf` with `$ref` (local or cross-file, using the existing pointer rules). Nullable views have their properties inlined and are not required. View oneofs keep their existing `allOf` if/then shape.
- **Patterns to follow:** `addMessage`, `addOneof`, the `$ref` pointer logic; `json-schema-bridge-design.md`.
- **Test scenarios:**
  - A `Pet` def has `allOf` refs to `PetId` and `PetData`, and its inlined `metadata` properties are not required.
  - A cross-file view `$ref` resolves, and one to a file with no schema fails, as today.
  - The flat Jackson `Pet` golden validates, and a `Pet` missing `id` fails validation when `PetId.id` is `not_null`.
- **Verification:** unit tests pass. `JsonSchemaGoldenValidationTest` passes over the view goldens.

### Phase C: GraphQL

### U7. GraphQL interfaces and flat types

- **Goal:** SDL interfaces, flat outputs and inputs for composites.
- **Requirements:** R19, R20, R21, R35 (GraphQL).
- **Dependencies:** U5.
- **Files:** `graphql/{GraphQlModel,GraphQlSchemaGenerator,GraphQlWiringSourceMapping}.java`; tests `generator/src/test/java/bijnagte/recordbuf/plugin/graphql/{GraphQlSchemaGeneratorTest,GraphQlWiringSourceMappingTest,GraphQlWiringExecutionTest}.java`.
- **Approach:**
  - Follow KTD8. Interface field nullability follows the view's.
  - Name clashes go through the existing `requireSlotNames`/`requireInputSlotNames` and `TypeNames.claim`.
  - A view that is only ever an input gets no interface.
- **Patterns to follow:** `unionType`/`unionWiring`; `graphql-format-bridge-opt-in-design.md`.
- **Test scenarios:**
  - Covers AE8: SDL `type Pet implements PetIdView & PetDataView` with flat fields and the `kind` union. `interface PetDataView` declares `kind`.
  - A query through the interface (a fragment on `PetIdView`) resolves `Pet` via the TypeResolver.
  - `PetData` used as an output type implements `PetDataView`.
  - `CreatePet(PetData)` gives `input PetDataInput` with flat fields, and a mutation reads through `Inputs`.
  - A composite with a nullable view has the view's fields nullable and no implements for it.
- **Verification:** unit and wiring execution tests pass.

### Phase D: Id views

### U8. Id-view entity and ref validation

- **Goal:** `Relations` accepts id-view keys and refs.
- **Requirements:** R22, R23, R25.
- **Dependencies:** U2.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/model/Relations.java`; test `generator/src/test/java/bijnagte/recordbuf/plugin/model/{EntityKeyOptionTest,RelationOptionTest}.java`.
- **Approach:**
  - An entity key may name a singular flattened view field. Its key leaves are the view's flat leaves, which must all be keyable scalars.
  - A ref field may be singular or repeated, typed as the view message of the target's key. Its type check compares message types instead of `elementType`.
  - A non-resolvable stub entity may hold just the id view.
  - All existing branches stay as they are.
- **Test scenarios:**
  - An `entity {key: "pet_id"}` over a flattened `PetId` passes, and so does `repeated PetId pet_ids [ref {type: "Pet"}]`.
  - A ref typed `OrderId` to `Pet` fails with a type-mismatch message.
  - A key naming a non-flattened message field fails.
  - A view key with a non-keyable leaf (e.g. bytes) fails.
  - Every existing `EntityKeyOptionTest`/`RelationOptionTest` case passes unchanged.
- **Verification:** unit tests pass.

### U9. Id-view federation, edges and loaders

- **Goal:** Federation keys, edges and loaders over id views, including composite ones.
- **Requirements:** R22, R23, R24.
- **Dependencies:** U7, U8.
- **Files:** `graphql/{GraphQlModel,GraphQlSchemaGenerator,GraphQlWiringSourceMapping}.java`; runtime `graphql/src/main/java/bijnagte/recordbuf/graphql/{EntityHandler,Edges,DataLoaders}.java`; tests generator `graphql/` tests, runtime `graphql/src/test/java/bijnagte/recordbuf/graphql/{EntityHandlerTest,EdgesTest,FederationTest}.java`.
- **Approach:**
  - Follow KTD9. `EntityHandler` gets a view-keyed variant that converts the representation into the key record, and keeps the scalar variant.
  - Key normalization clears the carriers before the loader call.
  - The runtime module stays NullAway-clean, and new public API gets Javadoc.
- **Patterns to follow:** `EntityHandler.loaded/stub`, `entitiesMethod`, `edgeFetcher`.
- **Test scenarios:**
  - Covers AE6: `@key(fields: "tenantId id")` for a two-leaf id view. An `_entities` representation with both fields loads the entity, and a repeated ref of composite ids resolves through `loadMany`.
  - A decoded key with unknown fields still hits the loader entry.
  - A stub entity keyed by an id view builds from the representation.
  - Scalar-keyed entities and refs behave as before.
- **Verification:** generator and runtime tests pass, and the graphql module's coverage stays within its gate.

### Phase E: Fixtures

### U10. View fixtures and goldens

- **Goal:** Prove the wire, JSON, Avro, schema and GraphQL behaviour end to end.
- **Requirements:** R14, R15, R16, R17, R18, R24, R30, R34, R35.
- **Dependencies:** U4, U6, U9.
- **Files:**
  - Protos: `fixtures/src/main/proto/view.proto` and `view_far.proto` (the second is imported and declares its view, for cross-file; reference interop via protobuf-java); `fixtures/src/test/proto/graphql_views.proto` (interfaces, composite-key entity, refs).
  - Tests: `fixtures/src/test/java/bijnagte/recordbuf/fixture/view/{ViewCases,ViewTest,ViewStructureTest}.java`, `fixtures/src/test/java/bijnagte/recordbuf/fixture/graphql/GraphQlViewTest.java`, registration in `fixture/golden/GoldenCaseRegistry.java`.
  - Goldens: `fixtures/src/test/resources/golden/view/`.
- **Approach:**
  - Cases: required and nullable views, a present-empty view, nested views, a view with a oneof, unknown fields in a view, a cross-file declared view.
  - Seed missing goldens with `seedGoldens`, and review every Jackson golden by hand before committing.
  - Reflection checks for views and `implements` go in `ViewStructureTest`, not in goldens.
- **Execution note:** No existing golden may change. Any diff in a non-view golden is a stop condition.
- **Test scenarios:**
  - Covers AE1: present-empty versus absent `metadata` gives protobuf-java-identical bytes and proto3 JSON. A missing `not_null` `pet_id` reports a violation.
  - Covers AE3: the Jackson golden is flat while the proto3 JSON golden is nested, for the same value.
  - Avro binary and JSON goldens are nested, and the views' unknown fields survive the Avro round trip.
  - The flat Jackson goldens validate against the generated schema.
  - Covers AE6: GraphQL federation and edge queries over the composite-key entity.
  - `CliParityTest` stays byte-exact.
- **Verification:** `./gradlew :recordbuf-fixtures:check` passes, including the coverage gate. The R30 diff is clean.

### Phase F: Samples

### U11. Petstore proto and Spring sample

- **Goal:** Restructure the petstore schema and update the Spring sample and the shared scenarios.
- **Requirements:** R26, R27, R28, R29, R33.
- **Dependencies:** U10.
- **Files:**
  - Protos: `samples/proto/petstore/v1/petstore.proto`; `samples/petstore-quarkus/src/main/recordbuf-proto/petstore/v1/petstore.proto` (the same shape, so `PetStoreProtoShapeTest` passes); `samples/petstore/src/test/proto/petstore/legacy/v1/legacy_pet.proto`.
  - Spring sample: `samples/petstore/src/main/java/io/github/bijnagte/petstore/**`; `samples/petstore/src/test/java/io/github/bijnagte/petstore/**`.
  - Scenarios: `samples/scenarios/src/**`.
- **Approach:**
  - Shape the protos per R26–R28 and R33. `Order.pet_ids` becomes `repeated PetId` with the ref, and `WatchOrderRequest`, `OrderStatusUpdate` and `OrderEvent` take `OrderId`.
  - Spring code: repositories key by `PetId`/`OrderId`, the services take `PetData`, the batch loader becomes `forTypePair(PetId.class, Pet.class)`, and `SeedData` uses views.
  - Scenarios: REST bodies stay flat, and the scenario fixtures move to the new rpc and request types.
  - `legacy_pet.proto` mirrors the new nesting, so the unknown-fields evolution test still decodes a `Pet` into an older shape.
- **Test scenarios:**
  - A `Pet` from GetPet has non-null `id()` and `addedAt()`.
  - CreatePet with a `PetData` returns a `Pet` with a server id.
  - UpdatePet changes data and keeps the id and `addedAt`.
  - The `Order.pets` edge resolves through `PetId` keys.
  - The evolution test passes the legacy shape through and back without loss.
  - The REST, gRPC and GraphQL scenario suites pass.
- **Verification:** `./gradlew petstoreSample` passes.

### U12. DGS, Micronaut and Quarkus samples

- **Goal:** Port the remaining samples.
- **Requirements:** R29.
- **Dependencies:** U11.
- **Files:** `samples/petstore-dgs/src/**`, `samples/petstore-micronaut/src/**` (including `src/serde/java`), `samples/petstore-quarkus/src/**` (the `@Key` FieldSet on `Pet` and `Order`, `scenarios/QuarkusGaps.java`), `docs/known-findings.md`.
- **Approach:**
  - DGS: `PetLoader` is keyed by `PetId`.
  - Micronaut: run the build with and without `-Pserde`.
  - Quarkus: SmallRye builds the schema from the record. Check that the flat accessors appear, and log any gap per the Dependencies/Assumptions. Re-test the Pet-input finding and update its entry.
- **Test scenarios:** each sample's scenario suite and its own tests pass. A Micronaut `-Pserde` build round-trips the flat `Pet` JSON. Quarkus `createPet` is attempted with `PetData`, and the outcome is recorded.
- **Verification:** `./gradlew petstoreDgsSample petstoreMicronautSample petstoreQuarkusSample` passes, and `./gradlew check -Pserde` passes in `samples/petstore-micronaut`.

### Phase G: Docs

### U13. Documentation

- **Goal:** Document views for adopters and maintainers.
- **Requirements:** all (the user-facing surface).
- **Dependencies:** U12.
- **Files:**
  - Reference pages: `site/docs/reference/{options,plugin-parameters,generated-output,graphql,json-schema}.md`.
  - Guides: `site/docs/guides/petstore.md`, `site/docs/tutorial.md` (re-verify against a release, as `AGENTS.md` requires).
  - Repository docs: `README.md`, `samples/*/README.md`, `samples/scenarios/README.md`, `CONCEPTS.md`, root `AGENTS.md` (the package and option notes), a `docs/solutions/` entry.
- **Approach:**
  - Add the options table rows and a views section.
  - Generated-output: views, flat accessors and `to<View>()`.
  - GraphQL: interfaces, id-view keys, and loader keys by view.
  - JSON Schema: `allOf` composition.
  - Use Mermaid for any diagram, and hard-code no versions.
- **Test expectation:** none (docs only). The MkDocs build must succeed in `.github/workflows/docs.yml`.
- **Verification:** the site builds, and the samples' READMEs match the code.

---

## Verification Contract

| Gate | Command / check | Applies to |
|---|---|---|
| Format | `./gradlew spotlessApply` then `./gradlew spotlessCheck` | every unit |
| Unit tests | `./gradlew :recordbuf-generator:test :recordbuf-graphql:test` | U1–U9 |
| Fixtures + coverage | `./gradlew :recordbuf-fixtures:check` (JaCoCo gates, `CliParityTest`, golden matrix) | U10 onward |
| Missing goldens | `./gradlew :recordbuf-fixtures:seedGoldens`, with the new Jackson goldens reviewed by hand | U10 |
| Opt-in proof (R30) | Capture `fixtures/build/generated/sources/proto/` and each sample's generated sources before U1, rebuild after each phase, and `diff -r` them. Only files from view protos may differ | after U3, U5, U7, U9, U10 |
| Samples | `./gradlew petstoreSample petstoreDgsSample petstoreMicronautSample petstoreQuarkusSample`; `./gradlew check -Pserde` in `samples/petstore-micronaut` | U11, U12 |
| Plugin launcher | `./gradlew :recordbuf-generator:installDist`, then generate a sample proto with protoc and compile it (root `AGENTS.md`) | before done |
| Full | `./gradlew build` | before done |

## Definition of Done

- Every unit's verification holds and `./gradlew build` is green.
- No existing golden changed, no JaCoCo minimum lowered, and the R30 diff shows changes only in output from view-using protos.
- AE1–AE9 each have a passing test that names them.
- The Quarkus outcome is either passing or logged in `docs/known-findings.md` with a disabled scenario.
- The docs-site pages, READMEs, `CONCEPTS.md` and `AGENTS.md` describe the shipped options.
- No abandoned-attempt code, temporary debug output or unused option remains in the diff.
