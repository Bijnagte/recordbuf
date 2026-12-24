---
title: GraphQL Bridge - Plan
type: feat
date: 2026-11-28
topic: graphql-bridge
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# GraphQL Bridge - Plan

## Goal Capsule

- **Objective:** Add GraphQL as an opt-in bridge. For each enabled file, generate a `.graphqls` schema file of output types plus Java wiring that serves recordbuf records to graphql-java. Add graph edges declared by proto relationship options, and Apollo Federation v2 entity keys. Add a GraphQL transport to the petstore sample on top of it.
- **Product authority:** This Product Contract, then the Planning Contract. `STRATEGY.md` bounds scope: recordbuf generates models and their bindings, not servers or clients. Relationship and entity-key options are allowed in because they describe the model.
- **Stop conditions:** Stop and surface the change instead of making it if any of these happen:
  - an existing golden would change;
  - the JaCoCo minimums in `fixtures/build.gradle` would need lowering;
  - the vendored `test_messages_proto3.proto` would need an edit;
  - a GraphQL construct can't meet a requirement without changing product behavior.
- **Execution profile:** Generator and runtime work first (U1–U4), then fixtures integration (U5), the petstore transport (U6) and docs (U7). Code passes Spotless, Checkstyle, Error Prone/NullAway and `-Werror` at every unit.
- **Tail ownership:** Implementation ends with `./gradlew build` green from the repo root (this includes `petstoreSample`) and docs updated (U7). Commit and PR follow the repo's git workflow.
- **Open blockers:** None.

---

## Product Contract

Product Contract changed at plan time, at the user's direction:
- R3, R12 and R18 were revised: schema files are the deliverable, relationship keys default to entity keys, and federation joins the runtime dependencies.
- R26–R34 and AE5–AE7 were added: Jackson is required, and Federation v2 entity keys are supported.
- The Jackson-off assumptions and the three planning-level Outstanding Questions are resolved in place.

### Summary

The generator gets an opt-in GraphQL bridge that requires the Jackson surface. For each enabled file it emits a `.graphqls` schema file of output types, plus generated Java wiring backed by a small runtime module.
- **Relationships:** new proto relationship options declare id references between messages (`Order.pet_ids` → `Pet`). Each one becomes a schema edge that resolves through a batch loader the app supplies.
- **Federation:** entity-key options make messages Apollo Federation v2 entities. Entity lookups use the same batch loader, and stub messages model entities owned by other subgraphs.
- **Petstore:** gets a third transport next to REST and gRPC:
  - hand-written queries and a `watchOrder` subscription;
  - `Order.pets` generated from the proto;
  - Pet and Order served as federation entities.

### Problem Frame

The Avro bridge plan (`docs/plans/2026-11-05-001-feat-avro-bridge-plan.md`) set up bridges as a family and named GraphQL as a planned member. The STRATEGY pitch is "one schema, every wire": REST, gRPC and Avro already run off the same records in petstore. A GraphQL user today hand-writes a schema that mirrors the proto, plus scalar coercers, union type resolvers, id-to-object resolvers and federation entity resolvers. That is exactly the drift-prone adapter layer recordbuf exists to remove. No consumer is asking for this yet. The goal is to complete the planned family and make the pitch visible in the sample.

### Key Decisions

- **Off by default.** This is unlike Avro and Jackson. The generated wiring references graphql-java, so default-on would break every existing user's compile on upgrade. Enablement uses the bridge pattern: a plugin flag and a per-file option.
- **GraphQL requires Jackson.** A GraphQL-enabled file with the Jackson surface off fails generation. Leaf rendering, `json_name`/`json_ignored` and dynamic well-known types then come from one surface with no fallback path.
- **`.graphqls` files are the schema deliverable.** Apps load them the way they load hand-written schema files. The generated wiring is code only and never embeds or rebuilds the schema.
- **Output types only in v1.** GraphQL input types and mutations are deferred.
- **Generated wiring, not reflection.** The generator already knows the exact union members, wrapper cases, renames and map shapes, so it emits explicit wiring. A shared runtime module holds only the reusable pieces.
- **Oneofs become unions.** Scalar and enum cases get small generated wrapper object types, because union members must be object types.
- **Maps become entry lists.** A `map<K,V>` field is a list of key/value entry objects.
- **int64 is a `Long` scalar serialized as a JSON number.** This matches how the Jackson surface renders int64.
- **Leaf values render the way Jackson renders them.**
- **The `json_*` options carry over.** One naming knob covers every JSON-shaped surface.
- **Relationships are model metadata.** GraphQL is the first surface to read them.
- **Edges are batch-only.** The app supplies one batch loader per referenced type, and the generated wiring routes edges through graphql-java's DataLoader.
- **Federation keys are optional and separate from relationships.** An entity-key option makes a message a federation entity. Relationships work with or without one, and in-app edges never need an entity key.
- **Stubs are real proto messages.** An entity owned by another subgraph is modeled as a key-only message with the same name in this service's own proto package. The generator never synthesizes one.

```mermaid
flowchart TB
  proto["petstore.proto<br/>(+ relationship and entity-key options)"] -->|"protoc + recordbuf, graphql enabled"| sdl["Generated .graphqls<br/>(output types, unions, edges, @key)"]
  proto --> wiring["Generated wiring<br/>(fetchers, type resolvers, edges, entity lookups)"]
  wiring --> rt["recordbuf GraphQL runtime<br/>(scalars, edge + entity helpers)"]
  app["App: Query / Subscription SDL + controllers<br/>+ one batch loader per referenced type"] --> wiring
  sdl --> engine["graphql-java<br/>(+ federation transform when entities exist)"]
  wiring --> engine
```

### Requirements

**Enablement**

- R1. The GraphQL bridge is off by default. A plugin flag turns it on for the whole invocation, and a file option overrides the flag for a single file, following the precedence the Avro bridge uses.
- R2. A file without the bridge enabled generates exactly what it generates today.
- R26. A file with the bridge enabled and the Jackson surface off fails generation with an error naming both options.

**Schema shape**

- R3. Each enabled file yields a `.graphqls` schema file of object types for its messages and enum types for its enums.
- R27. The `.graphqls` files are the schema deliverable, written where a build can package them as classpath resources. The generated wiring does not embed or rebuild the schema.
- R4. Field names are the proto3 JSON lowerCamel names unless `(recordbuf.json_name)` overrides them. Fields marked `(recordbuf.json_ignored)` are left out of the schema.
- R5. A oneof is a union field on its message. Message cases are union members directly. Scalar and enum cases are represented by generated wrapper object types.
- R6. A `map<K,V>` field is a non-null list of non-null entry objects with `key` and `value` fields.
- R7. Nullability follows proto presence. Proto3 scalars, enums, repeated fields and maps are non-null, and repeated elements are non-null. Message fields, `optional` fields, singular format fields and oneof unions are nullable, matching the record. Validation constraints do not change nullability in v1.
- R8. int64-family fields use a `Long` scalar serialized as a JSON number.
- R9. Other leaf values use the rendering the Jackson surface uses on the same file: native well-known types, bytes, format fields (as `String`) and dynamic WKTs (as a JSON scalar).
- R10. Unknown fields do not appear in the schema.
- R11. The schema has output types only. No input types are generated.

**Relationships and edges**

- R12. A proto option declares that a field holds the id of another message, for both singular and repeated id fields. The option names the edge field. The referenced message's key defaults to its entity key when it declares one, otherwise to its `id` field, and can be overridden.
- R13. Each declared relationship adds an edge field next to the raw id field, which stays in the schema. A singular id gives a to-one edge and a repeated id gives a to-many edge.
- R14. Edges resolve through a batch loader the app registers for each referenced message type. The contract is "a set of ids → the records found for them". The generated wiring batches all edge lookups in one request.
- R15. An id the loader does not return resolves to null and adds a GraphQL error naming the missing id. To-one edges are nullable. To-many edges are a non-null list with nullable elements.
- R16. A relationship that names a type or key field that doesn't exist fails generation with a clear error.

**Federation**

- R33. Federation support targets Apollo Federation v2. A file without entity keys has no federation markup.
- R28. A message option declares the message an entity with a single-field key. The schema marks the type with `@key`, and the generated wiring answers the router's entity lookups for it.
- R29. Entity lookups resolve through the same batch loader as edges to that type. A key the loader does not return resolves to null with a GraphQL error.
- R30. A relationship to an entity uses the entity's key unless the relationship overrides it (see R12).
- R31. An entity key marked non-resolvable makes its message a stub for an entity owned by another subgraph. The stub carries the owning subgraph's type name as its own message name and holds only its key field. Its schema type is marked as non-resolvable, and edges to it resolve to the stub built from the id without a loader.
- R32. Relationships never require the target to declare an entity key.

**Runtime wiring**

- R17. Each enabled file gets generated Java wiring that makes its generated schema executable over the records. It covers union type resolution (including wrapper cases), map-to-entry adaptation, renamed fields, edge resolution and entity lookups.
- R18. The shared scalars and the edge and entity helpers live in a new runtime module. Generated code depends only on that module, graphql-java and the existing recordbuf runtime modules. Apollo's federation library is needed only by apps that serve entities.
- R19. Generated GraphQL code passes the same gates as other generated output: Spotless, Checkstyle, NullAway and `-Werror` in `:recordbuf-fixtures`.

**Verification**

- R20. `:recordbuf-fixtures` builds an executable schema from the generated `.graphqls` files and wiring for every fixture file with the bridge enabled, including the vendored conformance proto. Wiring tests execute queries over built records covering:
  - unions, including wrapper cases;
  - maps and scalars;
  - edges, including a missing id;
  - entity lookups and stub edges.
- R21. No GraphQL goldens: no SDL goldens and no sixth golden format. The structural tests above and the petstore tests are the gate.

**Petstore sample**

- R22. Petstore serves GraphQL from the same app and the same `PetService`/`OrderService` as REST and gRPC.
- R23. The sample loads the generated `.graphqls` files. The app writes only the `Query` and `Subscription` roots and their controllers: `pets`, `pet(id)`, `order(id)` and `watchOrder(orderId)`, which mirrors the gRPC server stream.
- R24. `Order.pets` comes from a relationship option on `Order.pet_ids` in `petstore.proto`. The sample supplies the `Pet` batch loader and no hand-written edge.
- R34. Pet and Order are federation entities keyed by `id`, and the sample's tests cover entity lookups and the subgraph's schema query.
- R25. Petstore's README covers the GraphQL transport the same way it covers REST and gRPC: what's generated, what's hand-written, and how to run a query and a subscription.

### Acceptance Examples

- AE1. **Covers R5.** Given `Pet.kind` with message cases `dog`, `cat` and `bird`, the schema has a `kind` union of `Dog | Cat | Bird`, and a query with `... on Cat { indoor }` returns the cat's fields for a cat pet. Given a oneof with a `string sku` case, that case appears as a wrapper object type with a single value field.
- AE2. **Covers R14, R15.** Given two orders that reference three pets in total, one of them deleted, a query for both orders' `pets { name }` calls the `Pet` batch loader once with the three ids. It returns the two found pets in place, null for the deleted one, and one error naming its id.
- AE3. **Covers R1, R2.** Given a file with the bridge flag off and no file option, the output matches today's output. Given the flag on and the file option set to off, that file gets no GraphQL output.
- AE4. **Covers R4.** Given `json_name: "displayName"` on `Pet.name`, both the Jackson property and the GraphQL field are `displayName`.
- AE5. **Covers R28, R29.** Given Pet as an entity keyed by `id`, an entity lookup with two Pet representations calls the same Pet batch loader `Order.pets` uses, once. A representation whose id has no pet resolves to null with an error.
- AE6. **Covers R31.** Given a stub message `Customer` holding only `id` with a non-resolvable entity key, and `Order.customer_id` related to it, `order { customer { id } }` returns the id without any Customer loader registered. The schema's Customer type is marked non-resolvable.
- AE7. **Covers R26.** Given a file with the GraphQL option on and `recordbuf.jackson = false`, generation fails with an error naming both options.

### Scope Boundaries

**Deferred for later**

- GraphQL input types, and mutations that bind arguments into records.
- Constraint-driven nullability (`not_null` tightening a field to non-null). Done since, for input types and for output types.
- A GraphQL-specific override of the `json_*` options.
- Compound entity keys, multiple keys per entity, and contributing fields to entities owned by other subgraphs (`@external`, `@shareable`, `@requires`, `@provides`).
- A GraphQL type-name override (stubs share their message name).
- Relationships on oneof members and map fields.
- Pet create/update and a stub-entity demo in the sample.

**Outside this product's identity**

- Generating `Query`/`Mutation`/`Subscription` operations from proto `service` definitions. That is server generation, which STRATEGY excludes (gRPC stubs are its one exception; see `docs/plans/2026-11-30-002-feat-grpc-stubs-plan.md`).
- Integrations with GraphQL servers or frameworks. The wiring targets graphql-java, and the sample's Spring for GraphQL setup is hand-written app code.

### Dependencies / Assumptions

- graphql-java's DataLoader is the batching mechanism behind edges and entity lookups.
- Apollo's federation library for graphql-java (`federation-graphql-java-support`) provides the `_entities`/`_service` plumbing.
- `json_name`/`json_ignored` can already only be set on Jackson-enabled files (generation fails otherwise), and R26 makes Jackson mandatory for GraphQL. So GraphQL always reads the resolved Jackson names.

### Sources / Research

- `docs/plans/2026-11-05-001-feat-avro-bridge-plan.md`: the bridge-family seam and GraphQL as a named future bridge.
- `options/src/main/proto/recordbuf_options.proto`: precedent for the `(recordbuf.avro)` tri-state and plugin flag, plus `json_name`/`json_ignored`.
- `samples/petstore/`: the REST and gRPC transports this one parallels.
- `fixtures/src/test/resources/golden/*/*.jackson.json`: Jackson's leaf rendering. int64 and unsigned values are signed JSON numbers (`uint64` max is `-1`), Duration is ISO-8601, bytes are base64, FieldMask is a list of camelCase paths, Empty is `{}`.
- `CONCEPTS.md`: *Identity subtype*, *Format field*, *Dynamic WKT*, *Relationship*, *Edge*.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **GraphQL is a second `FormatBridge`.** `GraphQlBridge` registers in `BridgeRegistry.defaultRegistry()` after `AvroBridge`. `BridgeContext` gains `graphqlEnabled(file)` with resolution `file option > graphql flag > default off`. The existing `bridgeFlagOn` defaults to on, so it gains a default parameter. The Jackson check (R26) runs inside the bridge when enabled and throws `IllegalStateException`, which `Main` already turns into a protoc error.
- KTD2. **Three new options in `recordbuf_options.proto`, tags 50014–50016:**
  - a file option `optional bool graphql`;
  - a message option `optional EntityKey entity` with `key` and `resolvable`;
  - a field option `optional Ref ref` with `type`, `edge` and an optional `key`.

  A bool has presence on an extension, so an absent `graphql` falls through to the flag without Avro's tri-state enum. `ref.type` resolves like a proto type name (relative to the file's package, or fully qualified with a leading dot).
- KTD3. **Relationship validation lives in the model layer, whether or not GraphQL is on.** `ModelLoader` reads `ref` and `entity` into new `Field`/`Message` components and validates them through a new `Relations` helper against the `FileTable`. Validation fails generation when:
  - the target or key doesn't exist;
  - the key isn't a singular scalar or format field;
  - the id field's record element type differs from the key's (both after `java_type`);
  - the id field is a oneof member or map;
  - the edge name collides with an existing JSON name.

  It also enforces R31's stub shape. Relationships are model metadata, so a bad one is an error even on a GraphQL-off file.
- KTD4. **Schema file location: `graphql/<java package path>/<FileStem>.graphqls` inside the plugin output dir.** Spring for GraphQL scans `graphql/**`, and builds add only `**/*.graphqls` from the generated dir to their resources. The Avro `.avsc` sits next to the Java sources; this file deliberately doesn't, so a resources filter can pick it up cleanly.
- KTD5. **Shared definitions ship once, in the runtime jar, not in every generated file.** Repeating `scalar Long`, `scalar DateTime`, `scalar Duration`, `scalar Bytes` and `scalar JSON` in each file would make graphql-java reject the merged registry as redefined types. So they live in the runtime resource `recordbuf/graphql/scalars.graphqls`. The Federation `extend schema @link(url: "https://specs.apollo.dev/federation/v2.5", import: ["@key"])` lives in a separate resource, `recordbuf/graphql/federation.graphqls`, because loading it without the federation transform would fail. The runtime exposes both as resources for the app to add.
- KTD6. **GraphQL type naming:**
  - a top-level message or enum keeps its proto name;
  - a nested type joins its outer names in PascalCase (`Outer.Inner` → `OuterInner`);
  - a oneof union is `<Message><Oneof>` (`PetKind`);
  - a wrapper case is `<Message><Oneof><Case>` (`PetKindSku`);
  - a map entry is `<Message><Field>Entry` (`OrderAttributesEntry`).

  Collisions within a file, or invalid GraphQL names (a leading `__`, an enum value `true`/`false`/`null`), fail generation. Cross-file collisions surface when graphql-java builds the schema.
- KTD7. **Leaf mapping:**

  | Proto | GraphQL |
  |---|---|
  | int32 family | `Int`, unsigned as the signed bit pattern, like Jackson |
  | int64 family | `Long`, same rule |
  | float, double | `Float` |
  | bool | `Boolean` |
  | string, and format fields via the format registry | `String` |
  | bytes and `BytesValue` | `Bytes` (base64) |
  | `Timestamp` | `DateTime` (ISO-8601) |
  | `Duration` | `Duration` (ISO-8601) |
  | wrappers | nullable base scalar |
  | `FieldMask` | `[String!]` of camelCase paths |
  | `Empty` and dynamic WKTs | `JSON` |
  | enum | GraphQL enum of the canonical value names; aliases excluded |

  These are Jackson's default renderings. Per-field `jackson_format` is not reflected: each temporal type has exactly one scalar.
- KTD8. **An empty message gets a placeholder field.** GraphQL object types need at least one field, so a message with no visible fields (none declared, or all `json_ignored`) gets `_: Boolean`, which always resolves to null.
- KTD9. **Every field gets an explicit generated data fetcher.** The wiring never falls back to graphql-java's reflective `PropertyDataFetcher`. Each fetcher reads the record accessor, so renames, format conversion, map entries and oneof unwrapping are all deterministic. A runtime helper reads the non-null source. graphql-java 26 is JSpecify-annotated, and `env.getSource()` is `@Nullable` under NullAway.
- KTD10. **Wiring shape:** each enabled file gets a generated class `<FileStem>GraphQlWiring` in the file's Java package. It implements a runtime interface with two members:
  - `configure(RuntimeWiring.Builder)`, which registers type wirings, union type resolvers and enum value providers;
  - an entity map from GraphQL type name to an entity handler (record class, key parser, stub-or-loader).

  A runtime `RecordbufGraphQl` helper applies the shared scalars and any number of file wirings, and merges their entity maps into one `_entities` fetcher and type resolver.
- KTD11. **DataLoader name = the referenced record's `Class#getName()`.** This is Spring for GraphQL's `BatchLoaderRegistry.forTypePair` default, so a Spring app's mapped batch loader works with no recordbuf glue. The runtime provides a registration helper for plain graphql-java. Edge and entity fetchers use `load`/`loadMany` and turn missing results into null plus a `GraphQLError` naming the type and id.
- KTD12. **Federation stays optional at the dependency level.** The runtime compiles against `federation-graphql-java-support` as `compileOnly`, and only `RecordbufGraphQl.federated(...)` touches it. Apps that serve entities add the library themselves (documented). Generated wiring references only graphql-java and recordbuf runtime types.
- KTD13. **Runtime module `:recordbuf-graphql` in `graphql/`, package `bijnagte.recordbuf.graphql`, published.** It depends on:
  - `api(graphql-java 26.1)`, the version Spring Boot 4.2 manages;
  - `api(project(":recordbuf-json"))` for the Jackson node → JSON conversion, since Jackson is mandatory;
  - `api(project(":recordbuf-runtime"))` for format and holder types.

  Same Error Prone + NullAway wiring as `:recordbuf-json`.
- KTD14. **Fixtures turn the flag on for every fixture file.** Both generate tasks pass `graphql=on`. `jackson_off.proto` (test set, not vendored) sets `(recordbuf.graphql) = false`. The vendored corpus needs no edit because the flag, not a file option, enables it.
- KTD15. **The petstore subscription runs over SSE on the existing `/graphql` HTTP endpoint**, which Spring for GraphQL's WebMVC transport serves for `text/event-stream` requests. WebSocket stays out of the sample.
- KTD16. **Petstore pet ids become UUIDs in the record** (`java_type` on `Order.pet_ids` and `PlaceOrderRequest.pet_ids`), as KTD3's type-match rule requires. Wire and JSON shapes don't change. `OrderService.place` drops its `UUID.fromString` parsing.

### High-Level Technical Design

Generation flow inside the plugin:

```mermaid
flowchart TB
  req["CodeGeneratorRequest"] --> ml["ModelLoader<br/>reads graphql / entity / ref options"]
  ml --> rel["Relations<br/>validates refs + entity keys against FileTable"]
  rel --> pf["ProtoFile model"]
  pf --> reg["BridgeRegistry"]
  reg --> avro["AvroBridge (unchanged)"]
  reg --> gql["GraphQlBridge<br/>enabled? (file > flag > off)<br/>jackson on? else fail"]
  gql --> names["GraphQlNames<br/>type names, collisions"]
  names --> sdl["GraphQlSchemaGenerator<br/>graphql/<pkg>/<Stem>.graphqls"]
  names --> wire["GraphQlWiringSourceMapping<br/><Stem>GraphQlWiring.java"]
```

Runtime request flow for an edge and an entity lookup:

```mermaid
sequenceDiagram
  participant Client as Client / Router
  participant GJ as graphql-java
  participant W as Generated wiring
  participant DL as DataLoader (name = Pet class name)
  participant App as App batch loader
  Client->>GJ: { order(id) { pets { name } } }
  GJ->>W: Order.pets fetcher (per order)
  W->>DL: loadMany(order.petIds())
  Client->>GJ: _entities(representations: [{__typename: "Pet", id}])
  GJ->>W: entity fetcher -> handler for "Pet" parses id
  W->>DL: load(id)
  DL->>App: one batch: ids -> Map<id, Pet>
  App-->>DL: found pets
  DL-->>W: Pet or null
  W-->>GJ: value, or null + GraphQLError("no Pet for id ...")
```

Directional SDL for the petstore file (not exact output):

```graphql
type Pet @key(fields: "id") {
  id: String
  name: String!
  kind: PetKind
  status: PetStatus!
  addedAt: DateTime
  tags: [String!]!
  priceCents: Long!
}
union PetKind = Dog | Cat | Bird
type Order @key(fields: "id") {
  id: String
  petIds: [String!]!
  pets: [Pet]!
  attributes: [OrderAttributesEntry!]!
}
```

### Output Structure

```text
graphql/                                  # new :recordbuf-graphql module
  build.gradle.kts
  src/main/java/bijnagte/recordbuf/graphql/
    package-info.java                     # @NullMarked
    RecordbufGraphQl.java                 # applies scalars + file wirings; federated(...)
    GraphQlFileWiring.java                # interface the generated wiring implements
    EntityHandler.java                    # type -> record class, key parser, stub/loader
    Scalars.java                          # Long, DateTime, Duration, Bytes, JSON
    Edges.java                            # DataLoader lookups, missing -> null + error
    Sources.java                          # non-null source access for generated fetchers
    DataLoaders.java                      # plain graphql-java registration helper
  src/main/resources/recordbuf/graphql/
    scalars.graphqls
    federation.graphqls
  src/test/java/bijnagte/recordbuf/graphql/...
```

### Assumptions

- Spring for GraphQL 2.1 (Boot 4.2) serves subscriptions over SSE on the WebMVC HTTP endpoint without extra starters. If it doesn't, the sample adds the WebSocket transport, the README documents that, and the product requirements still hold.
- `federation-graphql-java-support` 7.1.1 builds against graphql-java 26.0 and runs on the 26.1 that Boot and this plan pin.

---

## Implementation Units

### U1. Options and model: GraphQL toggle, entity keys, relationships

**Goal:** Declare the three options and load them into the model with full validation, plus the bridge enablement resolution.

**Requirements:** R1, R12, R16, R28, R30, R31, R32, R33 (option side).

**Dependencies:** None.

**Files:**
- Modify: `options/src/main/proto/recordbuf_options.proto` (file `graphql` 50014, message `entity` 50015, field `ref` 50016, messages `EntityKey`, `Ref`)
- Modify: `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoFile.java`, `Message.java`, `Field.java`, `ModelLoader.java`
- Create: `generator/src/main/java/bijnagte/recordbuf/plugin/model/Relations.java`, `EntityKey.java`, `Ref.java` (model records, `@RecordBuilder` as the convention requires)
- Modify: `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/BridgeContext.java`
- Test: `generator/src/test/java/bijnagte/recordbuf/plugin/model/RelationOptionTest.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/model/EntityKeyOptionTest.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/AvroToggleTest.java` (extend with GraphQL resolution, or add `GraphQlToggleTest.java`)

**Approach:**
- Read options through both paths (unknown fields and uninterpreted options), as `json_name` and `java_type` do.
- `ProtoFile` gains a nullable Boolean GraphQL toggle. `Message` gains a nullable `EntityKey` (`field`, `resolvable`). `Field` gains a nullable `Ref` (resolved target fqn, edge name, key field name).
- `Relations` resolves `ref.type` through the `FileTable`. It finds the key (explicit, then the target's entity key, then `id`), compares record element types and checks edge-name collisions. It also validates entity keys: the key must be a singular scalar or format field, and a non-resolvable entity's message must hold only the key field.
- `BridgeContext.graphqlEnabled`: an explicit file option wins, then the `graphql` param, then off.

**Patterns to follow:** `ModelLoader`'s `jsonNameFor`/`javaTypeFor` option readers and fail-loud messages; `BridgeContext.avroEnabled`; `model/JavaTypeOptionTest`.

**Test scenarios:**
- Happy path: `ref` on a repeated `string` field with `java_type` UUID targeting a message whose `id` is UUID. The model carries the resolved target fqn, edge `pets` and key `id`.
- Happy path: the target declares `entity {key: "sku"}` and the `ref` omits `key`. The resolved key is `sku`.
- Happy path: the target has no entity key and no `id`, and the `ref` gives `key: "code"`. That key resolves.
- Error: `ref.type` names a missing message, and generation fails naming the field and type.
- Error: an explicit `key` names a missing field, and generation fails.
- Error: the id field is `List<String>` and the key is `UUID`. Generation fails naming both types.
- Error: `ref` on a oneof member, and `ref` on a map field, each fail.
- Error: the edge name equals an existing field's JSON name, and generation fails.
- Error: `entity {key: "tags"}` where `tags` is repeated fails.
- Error: a `resolvable: false` entity with a second field fails.
- Edge: a `ref` on a GraphQL-off file still validates. A bad ref fails generation even though no GraphQL output would be written.
- Toggle: no option and no flag → off. Flag `graphql=on` → on. Flag on plus file `graphql = false` → off. Flag absent plus file `graphql = true` → on. Covers AE3.

**Verification:** Model tests pass, and existing model and toggle tests are unchanged.

---

### U2. Runtime module `:recordbuf-graphql`

**Goal:** The shared runtime that generated wiring calls into: scalars, the wiring interface, edge and entity helpers, federation assembly and shared schema resources.

**Requirements:** R8, R9, R14, R15, R18, R28, R29, R33.

**Dependencies:** None.

**Files:**
- Create: `graphql/build.gradle.kts`, plus the `graphql/src/main/java/bijnagte/recordbuf/graphql/*` and `graphql/src/main/resources/recordbuf/graphql/*` files listed in Output Structure
- Modify: `settings.gradle.kts` (include `:recordbuf-graphql` → `graphql/`), `build.gradle.kts` (add to `publishedModules`; add `:recordbuf-graphql:jar` to `petstoreSample.dependsOn`), `gradle/libs.versions.toml` (`graphql-java = "26.1"`, `federation-jvm = "7.1.1"`, libraries `graphql-java`, `federation-graphql-java-support`)
- Test: `graphql/src/test/java/bijnagte/recordbuf/graphql/ScalarsTest.java`, `EdgesTest.java`, `RecordbufGraphQlTest.java`, `FederationTest.java`

**Approach:**
- Scalars serialize as Jackson's default renderings:
  - `Long` is a JSON number;
  - `DateTime` is `Instant#toString`;
  - `Duration` is `Duration#toString`;
  - `Bytes` is standard base64;
  - `JSON` passes maps, lists and primitives through, and converts Jackson nodes through `:recordbuf-json`'s mapper.

  Output only. Parsing literals and variables is unsupported in v1 and throws a coercing error.
- `Edges` loads one id or many through a named DataLoader. It wraps a missing result in `DataFetcherResult` with a `GraphQLError` carrying the type and id, so graphql-java sets the path. It keeps the order of a to-many result.
- `RecordbufGraphQl` adds the scalars to a `RuntimeWiring.Builder` and applies each `GraphQlFileWiring`. It exposes the two shared schema resources as Spring-free `URL`/`InputStream` accessors. `federated(registry, wiring, fileWirings...)` calls `Federation.transform(...)` with a merged entities fetcher and type resolver.
- An `EntityHandler` turns a representation's key value (a String or number) into the key's Java type. It uses a format-registry parse for format fields and a numeric parse for numbers.
- `DataLoaders.register(registry, Pet.class, mappedBatchLoader)` registers under the class name.
- The federation library is `compileOnly`. A missing class at `federated(...)` throws an error that says to add the dependency.

**Patterns to follow:** `json/build.gradle.kts` (toolchain, Error Prone/NullAway block, `api` exposure); `json/src/main/java/bijnagte/recordbuf/json/package-info.java`.

**Test scenarios:**
- Scalars: `Long` serializes `Long.MIN_VALUE` as a number. `DateTime` serializes `Instant.EPOCH` as `1970-01-01T00:00:00Z`. `Duration` serializes −3.5s as `PT-3.5S`. `Bytes` serializes `{0,1,127,128,255}` as `AAF/gP8=`. `JSON` serializes an `ObjectNode` to a map.
- Scalars error path: parsing a `Long` from a variable throws a coercing exception.
- Edges: with a mapped loader returning 2 of 3 ids, a to-many load gives `[a, null, c]` in id order and one error naming the missing id. A to-one load of a missing id gives null and one error.
- Edges: within one request, two fetches of overlapping ids hit the loader once (with dispatch).
- Entities: a representation `{__typename: "Pet", id: "<uuid string>"}` resolves through the handler's UUID parse and the `Pet` loader. An unknown `__typename` gives an error result. A stub handler returns the built stub without touching any loader.
- Federation: `federated(...)` over a small schema with `@key` produces `_entities` and `_service`, and `_service { sdl }` contains `@key(fields: "id")`.
- Registration: `DataLoaders.register` registers under `Pet.class.getName()`.

**Verification:** `:recordbuf-graphql:build` is green, including javadoc doclint, Spotless, Checkstyle and NullAway.

---

### U3. Schema generator and the GraphQL bridge

**Goal:** Emit each enabled file's `.graphqls` and enforce the Jackson requirement.

**Requirements:** R1, R2, R3, R4, R5, R6, R7, R8, R9, R10, R11, R13, R15, R26, R27, R28, R31, R33.

**Dependencies:** U1.

**Files:**
- Create: `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/GraphQlBridge.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/writer/GraphQlNames.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/writer/GraphQlSchemaGenerator.java`
- Modify: `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/BridgeRegistry.java`, `generator/build.gradle.kts` (`testImplementation` graphql-java, to parse and validate emitted SDL in tests)
- Test: `generator/src/test/java/bijnagte/recordbuf/plugin/writer/GraphQlSchemaGeneratorTest.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/writer/GraphQlNamesTest.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/GraphQlBridgeTest.java`

**Approach:**
- Build the SDL text directly; it's not Java, so no codegen AST. Use deterministic order: enums, then messages in declaration order with nested types after their parent, then unions, wrapper types and entry types. Field order follows record component order, with the edge right after its id field.
- Emit `@key(fields: "<jsonName of key>")`, plus `resolvable: false` for stubs. The `@link` is not emitted per file (KTD5).
- Map leaves per KTD7, nullability per R7, the placeholder per KTD8, and names per KTD6.
- Carry field and message comments over as SDL descriptions.

**Patterns to follow:** `AvroBridge` (enablement gate, per-file emission, output naming); `AvroSchemaGenerator` (a non-Java schema writer driven by the model).

**Test scenarios:**
- Happy path: a file with the petstore shapes emits SDL that graphql-java's `SchemaParser` parses. Combined with the runtime `scalars.graphqls`, it builds a `TypeDefinitionRegistry` without errors.
- Covers AE1: `Pet.kind` yields `union PetKind = Dog | Cat | Bird`, and a oneof with a `string sku` case yields `PetKindSku { value: String! }` as a union member.
- Edge: a oneof with the same message type in two cases wraps both cases.
- Maps: `map<string,string> attributes` yields `attributes: [OrderAttributesEntry!]!` with `key: String!` and `value: String!`. A map with message values gives a nullable entry value type.
- Nullability: a proto3 scalar is `String!`, an `optional` scalar is `String`, a message field is nullable, a repeated field is `[T!]!`.
- Leaves: `int64` → `Long!`, `uint32` → `Int!`, `Timestamp` → `DateTime`, `Int32Value` → `Int`, `FieldMask` → `[String!]`, `Struct` → `JSON`, a `java_type` UUID field → `String`.
- Covers AE4: `json_name: "displayName"` yields the field `displayName`. A `json_ignored` field is absent, and a message whose only field is ignored gets `_: Boolean`.
- Edges: a repeated `ref` yields `pets: [Pet]!` right after `petIds`. A singular `ref` yields a nullable `pet: Pet`.
- Federation: `entity {key: "id"}` yields `type Pet @key(fields: "id")`. A stub yields `@key(fields: "id", resolvable: false)`. A file without entities has no federation markup.
- Naming errors: a nested `Outer.Inner` next to a top-level `OuterInner` fails generation. A `json_name` starting with `__` fails. An enum value named `null` fails.
- Covers AE3 (bridge): flag off → no `.graphqls` in the response, and the output is identical to a run without the bridge registered. Flag on → `graphql/<pkg path>/<Stem>.graphqls` is present.
- Covers AE7: flag on, file `recordbuf.jackson = false` → the response carries an error naming `recordbuf.graphql` and `recordbuf.jackson`.

**Verification:** Generator tests pass. `installDist` plus a manual `protoc` run on `samples/petstore/src/main/proto/petstore/v1/petstore.proto` with `graphql=on` writes a parseable `.graphqls`.

---

### U4. Wiring generator

**Goal:** Emit `<FileStem>GraphQlWiring.java` per enabled file. It makes the file's schema executable over its records, including edges, entities and stubs.

**Requirements:** R5, R6, R9, R13, R14, R15, R17, R19, R28, R29, R31.

**Dependencies:** U1, U2 (API shape), U3.

**Files:**
- Create: `generator/src/main/java/bijnagte/recordbuf/plugin/writer/GraphQlWiringSourceMapping.java`
- Modify: `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/GraphQlBridge.java` (emit the wiring file through the formatter)
- Test: `generator/src/test/java/bijnagte/recordbuf/plugin/writer/GraphQlWiringSourceMappingTest.java`

**Approach:**
- Use the codegen AST (`ClassSpec`, `Method`, `RawExpr` templates for lambdas), formatted through the passed `Formatter`. Give the class a `GeneratedDocs` Javadoc and make it final, implementing the runtime file-wiring interface.
- One type wiring per object type, with a fetcher per field:
  - accessor read;
  - format field → registry format to String (element-wise for lists, key-wise for map keys);
  - map → entry records adapted to the entry type, through a small generated entry record or a runtime entry holder;
  - oneof → the sealed component;
  - wrapper object type → `value` from the `Unwrapable` wrapper;
  - placeholder `_` → null.
- Union type resolvers pattern-match the sealed interface's permitted types. Identity subtypes map to their own type name, and wrappers holding messages are unwrapped first. Enums get an enum values provider mapping canonical names to Java constants.
- An edge fetcher calls `Edges` with the target record's class name, or for a stub target builds the stub from the id.
- The entity map carries one handler per entity message in the file.

**Execution note:** Generator tests check the emitted structure. Compile-and-run proof comes in U5, where the fixtures compile the output under the full gates. Start U5's compile loop as soon as one shape renders.

**Patterns to follow:** `AvroConverterSourceMapping` (per-field source mapping with `RawExpr` lambda templates, format-registry calls); `GeneratedDocs`; `docs/solutions/tooling-decisions/enable-unnecessarily-fully-qualified-codegen-short-names.md` for import resolution.

**Test scenarios:**
- Happy path: the petstore model's wiring registers `Pet`, `Order`, `Dog`, `Cat`, `Bird`, `OrderAttributesEntry`, a `PetKind` type resolver, and `PetStatus`/`OrderStatus` enum providers.
- Edge: a wrapper-case union (a `string sku` case) emits a `PetKindSku` type wiring and resolver arm. A non-identity message case unwraps before resolving.
- Edge: a repeated format-field fetcher formats each element. A map with a `key_java_type` formats keys.
- Edge fetchers: a relationship emits a loader lookup keyed by the target class name. A stub target emits a stub build with no loader reference.
- Entities: one handler per entity message, none for a file without entities.
- Rendering: the output is formatter-idempotent (`format(format(x)) == format(x)`) and carries no `System.out`, reflection or `PropertyDataFetcher` use.

**Verification:** Generator tests pass, and U5's fixture compile is clean under NullAway, Error Prone and `-Werror`.

---

### U5. Fixtures integration and verification

**Goal:** Compile and exercise the GraphQL output for every fixture file, including edges, federation and Jackson parity.

**Requirements:** R19, R20, R21, R26, plus AE1, AE2, AE5 and AE6 end to end.

**Dependencies:** U2, U3, U4.

**Files:**
- Modify: `fixtures/build.gradle` (pass `graphql=on` to both `generateProto` tasks; `implementation project(':recordbuf-graphql')`; `testImplementation` federation library; add the generated `**/*.graphqls` to main/test resources; add `:recordbuf-graphql` classes to the JaCoCo scope)
- Modify: `fixtures/src/test/proto/jackson_off.proto` (`option (.recordbuf.graphql) = false;`)
- Create: `fixtures/src/test/proto/graphql_edges.proto` (scalar and enum oneof cases, duplicate-message oneof, maps with message values and keyed formats, singular and repeated relationships, an entity, a stub with a relationship to it, an empty message, a `json_name`/`json_ignored` field)
- Test: `fixtures/src/test/java/bijnagte/recordbuf/fixture/graphql/GraphQlSchemaBuildTest.java`, `GraphQlQueryTest.java`, `GraphQlFederationTest.java`, `GraphQlJacksonParityTest.java`

**Approach:**
- `GraphQlSchemaBuildTest` finds every generated `.graphqls` on the test classpath. It loads each file's wiring class by naming convention, builds an executable schema per file together with its cross-file dependencies and the runtime scalars, and asserts that it validates.
- Query and federation tests use plain graphql-java with a `DataLoaderRegistry` and counting batch loaders.
- The parity test runs a select-all query over records from existing fixture cases (well-known, scalar, bytes and format families). It compares each leaf to the same record's Jackson output.

**Patterns to follow:** existing family tests (`avrooneof/AvroOneofTest`, `jackson/JacksonInvarianceTest`); the `fixtures/build.gradle` generate-task option wiring (`package_suffix=.rec`).

**Test scenarios:**
- Schema build: every fixture `.graphqls`, including the vendored conformance proto's, builds an executable schema with its wiring. A deliberately missing wiring makes the test fail by naming the file.
- Covers AE1: a `pets { kind { __typename ... on Cat { indoor } } }`-style query over the edge fixture returns the cat fields. The sku wrapper case returns `{ value }`.
- Maps: entry lists keep insertion order and render formatted keys as strings.
- Covers AE2: two parents referencing three ids, one missing, call the batch loader once with three ids. The result is `[x, null, z]` in place with one error naming the missing id. A to-one missing id gives null plus an error.
- Covers AE5: `_entities` with two representations of the entity type calls the same loader once. An unknown id gives null plus an error.
- Covers AE6: a relationship to the stub returns `{ id }` with no stub loader registered, and the stub type's `@key` is non-resolvable in `_service { sdl }`.
- Parity: for each sampled record, GraphQL leaf values equal the Jackson rendering. This covers int64 min, `uint64` max as `-1`, ISO durations, base64 bytes, FieldMask paths, `Empty` as `{}` and a `Struct`.
- Placeholder: querying the empty message's `_` returns null.
- Gates: generated wiring compiles under NullAway, Error Prone, Checkstyle, Spotless and `-Werror`. The coverage gate passes at unchanged thresholds.

**Verification:** `./gradlew :recordbuf-fixtures:build` is green. No golden file changes (`git status` shows none under `golden/`).

---

### U6. Petstore GraphQL transport

**Goal:** Serve petstore over GraphQL with generated types, the `Order.pets` edge, federation entities and the SSE subscription.

**Requirements:** R22, R23, R24, R25, R34.

**Dependencies:** U2, U3, U4. U5 should be green first, so generator issues surface in fixtures.

**Files:**
- Modify: `samples/petstore/src/main/proto/petstore/v1/petstore.proto`. Add:
  - `option (recordbuf.graphql) = true;`
  - `entity` on Pet and Order;
  - `java_type` UUID plus `ref` (edge `pets`) on `Order.pet_ids`;
  - `java_type` UUID on `PlaceOrderRequest.pet_ids`.
- Modify: `samples/petstore/build.gradle` (graphql starter, `recordbuf-graphql`, federation library, graphql test starter; copy generated `**/*.graphqls` into resources), `samples/petstore/gradle/libs.versions.toml`, `samples/petstore/src/main/resources/application.properties` (if a schema-location or SSE property turns out to be needed)
- Modify: `samples/petstore/src/main/java/io/github/bijnagte/petstore/domain/OrderService.java` (UUID pet ids)
- Create: `samples/petstore/src/main/resources/graphql/schema.graphqls` (`Query`, `Subscription`), `samples/petstore/src/main/java/io/github/bijnagte/petstore/graphql/GraphQlConfig.java`, `PetGraphQlController.java`, `OrderGraphQlController.java`
- Modify: tests that build `PlaceOrderRequest` with string ids (`grpc/GrpcApiTest.java`, `domain/ServiceTest.java`, `rest/RestApiTest.java`)
- Test: `samples/petstore/src/test/java/io/github/bijnagte/petstore/graphql/GraphQlApiTest.java`
- Modify: `samples/petstore/README.md`

**Approach:**
- `GraphQlConfig` provides:
  - a `RuntimeWiringConfigurer` that applies `RecordbufGraphQl` with the generated wiring;
  - a `GraphQlSourceBuilderCustomizer` that adds the two shared runtime schema resources and sets the schema factory to `RecordbufGraphQl.federated(...)`;
  - Pet and Order mapped batch loaders on Spring's `BatchLoaderRegistry`, reading from the repositories.
- Controllers use `@QueryMapping` for `pets`/`pet`/`order` and `@SubscriptionMapping` for `watchOrder`. The subscription adapts `OrderService.watch` to a `Flux` that completes on `ORDER_STATUS_DELIVERED` and unregisters on cancel.
- README: update the mermaid diagram, the "What it demonstrates" rows, a "How the GraphQL side works" section (generated vs hand-written, loader naming, federation), and curl examples for a query and an SSE subscription.

**Patterns to follow:** `grpc/OrderGrpcService` (watch-to-stream adaptation, cancel handling); `rest/` controllers; the README's gRPC section structure.

**Test scenarios:**
- Happy path: `{ pets { id name priceCents addedAt kind { __typename ... on Dog { breed } } } }` returns the three seeded pets. `priceCents` is a number and `addedAt` is ISO-8601.
- Covers AE2: place an order for two pets, delete one, then `order(id) { pets { name } }` returns one name and one null, plus an error naming the deleted id.
- Covers AE5: `_entities(representations: [{__typename: "Pet", id}, {__typename: "Order", id}])` returns both. `_service { sdl }` contains `@key(fields: "id")` for Pet and Order.
- Subscription: subscribing to `watchOrder` and advancing the order emits status updates, and the stream completes on delivered. A cancelled subscription leaves `watcherCount` at 0.
- Integration: one HTTP-level request with `Accept: text/event-stream` receives at least one subscription event, which proves the SSE transport.
- Regression: the existing REST, gRPC, unknown-fields and service tests pass with UUID pet ids, and REST JSON for orders still shows string ids.

**Verification:** `./gradlew build` in `samples/petstore` is green, and the root `petstoreSample` task passes.

---

### U7. Project docs

**Goal:** Document the bridge, the new module and the vocabulary.

**Requirements:** R25 (root side). Supports the publishing contract.

**Dependencies:** U1–U6.

**Files:**
- Modify: `README.md` (GraphQL bridge section: enabling, Jackson requirement, schema-file location, wiring usage, relationships, federation, the optional federation dependency)
- Modify: `AGENTS.md` (`:recordbuf-graphql` in the module list, the Error Prone/NullAway list, published modules; the fixtures `graphql=on` flag)
- Modify: `CONCEPTS.md` (refine *Relationship* and *Edge* as built; add *Entity key* and *Stub entity*)

**Approach:** Match the existing README bridge sections' depth, with a Mermaid diagram for the schema/wiring/runtime split. Doc examples must not include generated output, so goldens and the "frozen" rule are untouched.

**Test expectation:** none. Docs only. `./gradlew publishToMavenLocal` exercises the new module's javadoc.

**Verification:** The README and AGENTS.md describe the module, options and flags exactly as built.

---

## System-Wide Impact

- **Generator output:** No change for GraphQL-off files. The bridge is off by default and existing files don't set the new options. Relationship validation is new and can fail generation, but only for files that use `ref` or `entity`.
- **Published modules:** The new `recordbuf-graphql` artifact joins the single Central deployment and needs a POM description in the root `publishedModules` block. Its javadoc must pass doclint.
- **Petstore record shape:** `Order.petIds()` and `PlaceOrderRequest.petIds()` become `List<UUID>`. Wire and JSON shapes don't change.
- **Build time:** Fixtures generate one more file pair per proto and compile it under full Error Prone.

## Risks & Dependencies

- **NullAway on graphql-java's JSpecify annotations.** Fetcher sources and DataLoader results are `@Nullable`, so generated code goes through runtime helpers (KTD9). The first U5 compile will show any gap.
- **Federation library drift.** federation-jvm 7.1.1 targets graphql-java 26.0. A Boot upgrade to a newer graphql-java could break it. The pins sit together in the catalog with a comment.
- **Vendored-corpus GraphQL validity.** An unexpected name or shape in `test_messages_proto3.proto` would fail the whole fixtures build once `graphql=on` is set. A construct that can't map is a stop condition, not something to edit.
- **SSE transport assumption** (see Assumptions). The fallback is WebSocket in the sample only.

## Sources & Research

- `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/{FormatBridge,BridgeRegistry,BridgeContext,AvroBridge}.java`: the bridge seam and enablement resolution.
- `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`: option readers, and the existing rule that `json_name`/`json_ignored` fail on Jackson-off files.
- Spring for GraphQL batch loading: `BatchLoaderRegistry` names a DataLoader after the value type's class name (docs.spring.io/spring-graphql/reference/request-execution.html, *Batch Loading*).
- Maven Central: Spring Boot 4.2.0 manages graphql-java 26.1 and Spring for GraphQL 2.1.0. `federation-graphql-java-support` 7.1.1 is current and depends on graphql-java 26.0.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Format | `./gradlew spotlessApply`, then `./gradlew spotlessCheck` | all units |
| Generator tests | `./gradlew :recordbuf-generator:test` | U1, U3, U4 |
| Runtime module | `./gradlew :recordbuf-graphql:build` | U2 |
| Launcher | `./gradlew :recordbuf-generator:installDist` | before U5, U6 |
| Fixtures (compile under gates, tests, coverage) | `./gradlew :recordbuf-fixtures:build` | U5 |
| Petstore | `./gradlew petstoreSample`, or `./gradlew build` in `samples/petstore` | U6 |
| Full build | `./gradlew build` | final |
| Publishing smoke (javadoc doclint, POMs) | `./gradlew publishToMavenLocal` | U2, final |

## Definition of Done

- Every unit's verification holds and `./gradlew build` from the repo root is green, including `petstoreSample`.
- AE1–AE7 each have a passing test that names them.
- No golden content changed, the JaCoCo thresholds are unchanged, and the vendored corpus is unedited.
- `recordbuf-graphql` publishes to Maven Local with sources and javadoc jars.
- The README, petstore README, AGENTS.md and CONCEPTS.md describe the feature as built.
- No experimental or abandoned code remains: no unused helpers, commented-out attempts or debug output.
