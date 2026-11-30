---
title: GraphQL Input Types - Plan
type: feat
date: 2026-11-29
topic: graphql-input-types
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# GraphQL Input Types - Plan

## Goal Capsule

- **Objective:** Let a proto message be declared as a GraphQL output type, an input type, or both, so request-style messages can be arguments without hand-written input types.
- **Product authority:** The decisions in this Product Contract. `STRATEGY.md` bounds scope: recordbuf stays a models-and-codecs generator, with no client or server generation.
- **Open blockers:** None.
- **Done when:** `./gradlew build` and the pet store build are green; the pet store declares its gRPC services and serves mutations whose arguments read straight into its records; a fixture pair with a declared request, a service, nested, cross-file, map and oneof cases builds every generated schema; a mutation argument round-trips through the generated converter into a record in an execution test; the GraphQL reference documents the option.

---

## Product Contract

### Summary

Each message gets a declared GraphQL usage: output only (the default), input only, or both. A message is an input root when it is declared input or both, or when it is the request type of an rpc in a `service` declaration. The bridge emits an input type for every root and for every undeclared message a root reaches, and the runtime turns a received argument back into the record.

### Problem Frame

The GraphQL bridge emits an output object type per message and nothing else, so an app that wants a mutation argument writes the input type by hand and maps the argument to a record itself. That duplicates the proto, which is the problem the bridge exists to remove. The shared scalars now parse input, so the schema side is the missing piece. GraphQL cannot reuse an output type as an input type, so a request message needs input versions of everything nested in it, and a message used both ways needs two types.

### Requirements

**Declaring usage**

- R1. A message option declares a message's GraphQL usage as output only, input only or both. An undeclared message is output only, as today, unless an input root reaches it (R5).
- R2. A message is an input root when it is declared input only or both, or when it is the request type of an rpc in a `service` declaration of a generated file.
- R3. An input-only message emits an input type and no regular type. An output-only message emits a regular type and never an input type.

**Derived input types**

- R4. For every input root, the bridge emits an input type for each message the root reaches, in any file of the request.
- R5. A reached message with no declaration keeps its regular type and also gets an input type, so it ends up used both ways.
- R6. Generation fails, naming both messages, when a regular type references an input-only message or when an input root reaches an output-only message.

**Shape of an input type**

- R7. Every input type is named `<Message>Input`, including an input-only message.
- R8. A oneof in an input becomes a `@oneOf` input object with one field per member.
- R9. An input type omits what only makes sense on output: `ref` edge fields, the federation `@key`, and `json_ignored` fields. `json_name` applies as it does on output.
- R10. A map field in an input is a list of key/value input entries, as on output. Enums and the shared scalars are used as they are.

**Reading arguments**

- R11. The runtime turns a received argument value into the matching record, so a data fetcher does not map it by hand. A value the record cannot hold fails with a GraphQL error, never a default.

### Scope Boundaries

- Generating `Mutation` or `Query` fields and resolvers stays out. The app still writes the roots, and an rpc only marks its request type as an input root.
- Reading `service` declarations is limited to naming request types. No client, server or method generation.
- Existing schemas may change where R3 or R6 applies. Breaking them is accepted.

### Key Decisions

- **Explicit declaration, implicit closure.** Declaring usage on a message is the only manual step; the roots pull in everything they reach. The alternative of marking every nested message by hand was rejected as noise.
- **Always an `Input` suffix.** Input names never change when a message later gets used both ways. Shorter names for input-only messages were rejected for that reason.
- **`@oneOf` for oneofs.** GraphQL guarantees exactly one member is set, which a plain optional-fields input can only enforce at decode time. Failing generation on oneofs in inputs was rejected as too limiting for real requests.
- **Request types of rpcs are roots.** The signal is cheap because the declaration already names them, and it makes `service` files work without marking each request message.

### Dependencies / Assumptions

- Records already have a Jackson surface, which the GraphQL bridge requires. Planning chooses how an argument value (maps, lists and the parsed scalar values) becomes a record.
- `@oneOf` input objects need a graphql-java version that supports them. Planning confirms the version the runtime module already depends on.
- A `service` declaration can name a request type in another file, so root detection follows the request's type table.

Product Contract preservation: changed R1 only, to state the undeclared default R5 already implied. The planning-deferred questions are resolved in the Planning Contract below (KTD1, KTD2, KTD7).

### Sources / Research

- `site/docs/reference/graphql.md`: states that only output types are generated; `GraphQlModel`, `GraphQlSchemaGenerator` and `GraphQlWiringSourceMapping` in `generator/src/main/java/bijnagte/recordbuf/plugin/writer/` are where the output schema and wiring are built.
- `graphql/src/main/java/bijnagte/recordbuf/graphql/Scalars.java`: the shared scalars parse variables and literals, which is what makes input types usable.
- `options/src/main/proto/recordbuf_options.proto`: where message options such as `entity` live. Services are not read anywhere in the generator today (verified by search).
- `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md`: the decisions behind the bridge, including that wiring is built from the codegen AST.

---

## Planning Contract

### Key Technical Decisions

- **KTD1. The option.** `optional recordbuf.GraphQlUsage graphql_usage = 50019;` on `MessageOptions`, with the enum `GraphQlUsage { RECORDBUF_GRAPHQL_DEFAULT = 0; RECORDBUF_GRAPHQL_OUTPUT = 1; RECORDBUF_GRAPHQL_INPUT = 2; RECORDBUF_GRAPHQL_BOTH = 3; }`, matching the `AvroControl` naming. `DEFAULT` (or absent) is undeclared: output only unless a root reaches it, then both (R5). An explicit `OUTPUT` forbids input use (R6). The loader reads it by tag like `entity`, and `Message` gains the declared usage. The usage affects only the GraphQL bridge; Jackson, JSON Schema and Avro are unchanged.
- **KTD2. Service roots.** `ProtoFile` gains the proto FQNs of every rpc request type in its `service` declarations (client-streaming included). A request type that is a well-known type (such as `google.protobuf.Empty`) is skipped: it maps to a scalar, not an input object. A request type declared `OUTPUT` fails generation (R6). No method, response type or streaming shape is modelled.
- **KTD3. One request-wide input index, built before any file is written.** Input reach crosses files, so it is computed once per request, the way `IdentityCases` is, from the models of every generated file: roots (R2), the closure over message fields, map values and oneof members (R4), and the R6 checks, including an output type in any generated file that references an input-only message. The index is handed to the GraphQL bridge through the per-request context, and each file's model asks it which of its own messages emit an input type. A message's input type is emitted in its own file's schema and wiring.
- **KTD4. Everything an input reaches is in this run with GraphQL on.** A root that reaches a message whose file is not in this request's generated files, or whose file has the GraphQL bridge off, fails generation naming the root, the message and the file. Without this, a split build could reference a `<Message>Input` that no schema defines.
- **KTD5. Input type shapes.** Every input type is `<OutputName>Input`, claimed in the same name space as output types so a clash fails (R7). A field is the same leaf as on output (scalars, `graphql_plain_types`, enums, WKT scalars, `json_name`), but every input field is nullable, so it can be omitted, unless the field carries `not_null`, which makes it `!`. A repeated field is an optional list `[T!]`. A map is an optional list of `<Owner><Field>EntryInput` with a non-null key; the entry input type carries a `@recordbufMapEntry` directive, declared once in the shared runtime SDL resource, so the runtime can tell a map from a list without guessing by name. A oneof is a field of type `<Owner><Oneof>Input`, an input object marked `@oneOf` with one nullable field per member (R8). Omitted from inputs: `ref` edges, `@key`, `json_ignored` fields (R9). Recursive messages are allowed because every path is nullable. A message with no input fields (an empty request such as `ListPetsRequest`) gets one nullable placeholder field, as empty output types already do, because GraphQL rejects an input object with no fields; the runtime drops it before reading. graphql-java ships `@oneOf` as a built-in directive, so the schema needs no declaration of it (confirm against 26.1 during U3).
- **KTD6. Input-only drops the regular type.** An input-only message emits no object type and no fetcher wiring. Its entry and union types are not emitted either; only its input-side types are.
- **KTD7. Jackson reads the argument after a schema-driven reshaping step. No separate input records, no generated converters.** An input type is a GraphQL schema type only; the argument becomes the existing record through the record's own Jackson surface, which already owns `json_name`, the format types, the temporal forms, oneof selection and constraint reporting. graphql-java has no object mapping (an input argument reaches a fetcher as a map of already-parsed values), and Spring's argument binder is Spring-only and cannot build sealed oneofs, format types or maps, so neither is used. A new runtime class in `:recordbuf-graphql` (`Inputs`) walks the argument value alongside its GraphQL input type and rewrites the two places where the GraphQL shape differs from the Jackson shape, then calls `convertValue` on the record class:
  - a `@oneOf` input field is replaced by its one set member, placed flat in the parent object, which is the discriminator-free form `JsonOneof.select` already accepts;
  - a list of `@recordbufMapEntry` inputs becomes a JSON object keyed by `key`;
  - every scalar leaf is rendered back through its own scalar's serialize, which by design produces the text the Jackson surface reads (for example `LocalDate` to `2020-02-29`); enums go by name; the empty-input placeholder field is dropped.
  The walk is driven by the schema, not by generated code, so it handles nested inputs from any file and needs nothing in the generated wiring. A Jackson read failure goes through `JsonViolations.translate` and surfaces as a GraphQL error naming the input path (R11). The one lossy step is `DateTime` into an `Instant` or `Timestamp` field: the offset sent is dropped and the instant kept, as the record could never hold it. The app reads an argument with one call, for example `Inputs.argument(env, "input", Pet.class)`.

### Sequencing

U1 (option and model) comes first. U2 (input index) needs U1. U3 (schema) needs U2. U4 (runtime reshaping) depends only on the schema shape U3 defines, so it can start once KTD5's shapes are settled and finishes against U3's output. U5 (fixtures) and U7 (pet store) need U3 and U4 and are independent of each other. U6 (docs) lands last.

```mermaid
flowchart LR
  U1[U1 option and model] --> U2[U2 input index]
  U2 --> U3[U3 input schema]
  U3 --> U4[U4 runtime reshaping]
  U3 --> U5[U5 fixtures and execution]
  U4 --> U5
  U3 --> U7[U7 pet store]
  U4 --> U7
  U5 --> U6[U6 docs]
  U7 --> U6
```

---

## Implementation Units

### U1. Option and model

- **Goal:** `graphql_usage` exists and is read onto `Message`; `ProtoFile` carries its rpc request types.
- **Requirements:** R1, R2.
- **Dependencies:** none.
- **Files:** `options/src/main/proto/recordbuf_options.proto`; `generator/src/main/java/bijnagte/recordbuf/plugin/model/{Message,ProtoFile,ModelLoader}.java` (plus a `GraphQlUsage` model enum); `generator/src/test/java/bijnagte/recordbuf/plugin/model/GraphQlUsageOptionTest.java`.
- **Approach:** KTD1 and KTD2. Follow how `entity` (50015) is read: a varint at its tag on the message options' unknown fields, or the uninterpreted-option path. Service request types resolve to proto FQNs without the leading dot, as other references are stored.
- **Patterns to follow:** `ModelLoader`'s `entity` and `avroToggleFor` reads; `AvroToggle`.
- **Test scenarios:**
  - Each of the four values loads onto `Message`; absent loads as the default.
  - An unknown enum number fails loading with a message naming the message and the option.
  - A file with a service of two rpcs records both request types, including one from an imported file and one client-streaming rpc.
  - An rpc taking `google.protobuf.Empty` records nothing.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U2. Request-wide input index

- **Goal:** One per-request index answers which messages emit an input type and fails on every R6 and KTD4 conflict.
- **Requirements:** R2, R4, R5, R6.
- **Dependencies:** U1.
- **Files:** a new `generator/src/main/java/bijnagte/recordbuf/plugin/model/GraphQlInputs.java` (name is the implementer's call); `generator/src/main/java/bijnagte/recordbuf/plugin/CodeGenerator.java` (build it next to `IdentityCases`); `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/{BridgeContext,GraphQlBridge}.java` (carry it to the bridge); `generator/src/test/java/bijnagte/recordbuf/plugin/model/GraphQlInputsTest.java`.
- **Approach:** KTD3 and KTD4. Roots come only from generated files with the GraphQL bridge on, so a file with the bridge off adds no roots and needs no input types. The closure walks message-typed fields, map values and oneof members; WKTs stop the walk. Conflicts collect into one failure that lists every pair, so a user fixes them in one pass.
- **Patterns to follow:** `IdentityCases` (built from the plain models before files are written); the JSON Schema bridge's cross-file "reference into a file without a schema" failure.
- **Test scenarios:**
  - A declared `INPUT` root reaching an undeclared nested message marks both; the nested one is both, the root input only.
  - A `BOTH` root marks itself as emitting both.
  - A service request type is a root without any declaration.
  - A root reaching a message in another generated file marks that message.
  - Fails: a root reaches an explicit `OUTPUT` message; an output field references an `INPUT` message, in the same file and across files; a service request type is declared `OUTPUT`; a root reaches a message in a file not generated in this run; a root reaches a message in a file with the bridge off.
  - A message reached by two roots and through a recursive field is visited once.
  - A file with the bridge off contributes no roots even if it declares `INPUT`.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U3. Input types in the schema

- **Goal:** Each file's `.graphqls` defines the input types of its own messages, and input-only messages lose their object type.
- **Requirements:** R3, R7, R8, R9, R10.
- **Dependencies:** U2.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/writer/{GraphQlModel,GraphQlSchemaGenerator,GraphQlNames}.java`; `generator/src/test/java/bijnagte/recordbuf/plugin/writer/GraphQlSchemaGeneratorTest.java`.
- **Approach:** KTD5 and KTD6. The model gains input declarations next to object declarations, read from the index, with names claimed through the same name registry. Input field leaves reuse `leafOf`, so scalars and `graphql_plain_types` match output. The generator renders `InputObjectTypeDefinition`s, the `@oneOf` directive on oneof inputs, and nullability per KTD5.
- **Patterns to follow:** `GraphQlModel.addMessage` and `entryOf`; `GraphQlSchemaGenerator.objectType` and `entryType`.
- **Test scenarios:**
  - An input-only message renders `CreatePetRequestInput` and no `CreatePetRequest` type.
  - A both message renders `Pet` and `PetInput` with the same field names (`json_name` applied).
  - Input fields are nullable; a `not_null` field is `!`; a repeated field is `[T!]`; a map is `[OwnerFieldEntryInput!]` with `key` non-null.
  - A oneof renders a `@oneOf` input with one nullable field per member, message members as their `Input` types.
  - The input omits `ref` edge fields and `json_ignored` fields, and carries no `@key`.
  - A `java_type` LocalDate field is `Date` on input; with `graphql_plain_types` it is `String`.
  - A message named `PetInput` next to a both `Pet` fails with a name clash.
  - An empty input-only message renders an input type with the single placeholder field, and the schema builds.
  - A recursive message's input type references itself and the schema builds.
  - The whole schema, scalars resource included, parses and builds with graphql-java, so the `@oneOf` input is valid.
- **Verification:** `./gradlew :recordbuf-generator:test`.

### U4. Runtime argument reading

- **Goal:** A data fetcher turns an argument into the record with one call, failing loud on a value the record cannot hold.
- **Requirements:** R11.
- **Dependencies:** U3.
- **Files:** `graphql/src/main/java/bijnagte/recordbuf/graphql/Inputs.java` (new); `graphql/src/main/resources/recordbuf/graphql/scalars.graphqls` (the `@recordbufMapEntry` directive declaration); `graphql/src/test/java/bijnagte/recordbuf/graphql/{InputsTest,RecordbufGraphQlTest}.java`.
- **Approach:** KTD7. The walker reads the argument's declared type from the data fetching environment and recurses through input objects, lists and non-null wrappers. Reshaping produces plain maps, lists and strings, then one shared mapper reads the record class. Keep the class NullAway-clean; graphql-java's types are JSpecify-annotated.
- **Execution note:** Start with a failing test that runs a real query with a nested input (oneof, map, temporal and format fields) against a small schema and record, then build the walker until it passes. Prove the `DateTime` to `Instant` read early: it is the leaf most likely to disagree with the Jackson surface.
- **Patterns to follow:** `Sources.source(env, X.class)` for a typed, null-checked read from the environment; `ScalarInputTest` for executing queries against the shared scalars.
- **Test scenarios:**
  - A nested input with a scalar, an enum, a `java_type` UUID, a `java_type` LocalDate, a Timestamp, a map and a oneof message member reads into an equal record.
  - Omitted fields give the record's defaults; an omitted list gives an empty list; an explicit `null` on an unconstrained field gives the default, as Jackson already does.
  - A `@oneOf` input with its scalar member set selects that oneof case.
  - A map entry list with two entries becomes a two-entry map; a duplicate key keeps the later entry, as the wire does.
  - A `DateTime` with a non-zero offset reads into an `Instant` field as the same instant.
  - A `java_type` UUID that does not parse fails with a GraphQL error naming the input path (for example `input.ownerId`).
  - A `not_null` field sent as `null` is rejected by GraphQL before the read; a constraint the schema cannot express (such as `not_empty` on a list) fails the read and names its path.
  - `JSON` input for a `Struct` field reads into the record's node type.
  - The empty-input placeholder field is ignored.
  - The shared SDL resource declares `@recordbufMapEntry`, and the existing scalar-resource test is updated for it.
- **Verification:** `./gradlew :recordbuf-graphql:test`.

### U5. Fixtures and execution

- **Goal:** Every generated fixture schema still builds, and a real query sends an input argument into a record.
- **Requirements:** R1 to R11.
- **Dependencies:** U3, U4.
- **Files:** `fixtures/src/test/proto/graphql_inputs.proto` and an imported `graphql_inputs_parts.proto`; `fixtures/src/test/java/bijnagte/recordbuf/fixture/graphql/{GraphQlInputTest,GraphQlSchemas}.java`.
- **Approach:** The fixture declares an input-only `CreatePetRequest`, a both `Pet`, an undeclared nested message from the parts file, a map, a oneof with a message and a scalar member, a recursive message, and a `service` whose rpc request type is undeclared. `GraphQlInputTest` adds a `Mutation` root in test SDL and resolves it with `Inputs.argument`. `GraphQlSchemaBuildTest` already builds every generated schema, so it covers the new file without changes beyond the harness accepting input types and the new directive.
- **Test scenarios:**
  - The mutation with a full nested input returns the read record's fields, including a nested message from the parts file.
  - The service's request type is usable as an argument without a declaration.
  - An invalid value in a nested input returns a GraphQL error naming the path, and no data for that field.
  - A `@oneOf` input with two members set is rejected by graphql-java before the read runs.
  - Every existing fixture schema still builds; no golden changes (GraphQL has no goldens).
- **Verification:** `./gradlew :recordbuf-fixtures:test`.

### U6. Docs

- **Goal:** Adopters can declare inputs and read arguments from the docs alone.
- **Requirements:** all.
- **Dependencies:** U5, U7.
- **Files:** `site/docs/reference/graphql.md` (replace "Only output types are generated" with an input types section); `site/docs/reference/options.md` (the option row); `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md` (input index, the reshaping read and why Jackson); `CONCEPTS.md` if a term such as input root earns an entry.
- **Approach:** Use the pet store's mutations as the worked example. Show the three declarations, the service rule, the naming, nullability, `@oneOf`, what inputs omit, the KTD4 same-run rule, and a fetcher calling `Inputs.argument`. Note that schemas change where input-only or output-only declarations apply.
- **Test expectation:** none, prose. Cross-check each example against the fixture.
- **Verification:** `./gradlew build`.

### U7. Pet store sample

- **Goal:** The pet store declares its gRPC services in the proto and serves GraphQL mutations whose arguments convert straight into its records.
- **Requirements:** R1, R2, R5, R8, R11.
- **Dependencies:** U3, U4.
- **Files:** `samples/petstore/src/main/proto/petstore/v1/petstore.proto`; `samples/petstore/src/main/resources/graphql/schema.graphqls`; `samples/petstore/src/main/java/io/github/bijnagte/petstore/graphql/{PetGraphQlController,OrderGraphQlController}.java`; `samples/petstore/src/test/java/io/github/bijnagte/petstore/graphql/GraphQlApiTest.java`; `samples/petstore/README.md`.
- **Approach:**
  - Declare `service PetService` (`CreatePet`, `GetPet`, `ListPets`, `UpdatePet`, `DeletePet`) and `service OrderService` (`PlaceOrder`, `GetOrder`, server-streaming `WatchOrder`) with the request and response types `PetStoreMethods` already uses. Comment that `PetStoreMethods` stays hand-written: the sample runs no gRPC code generator, so the declaration documents the API and drives input types.
  - Declare every request-only message (`GetPetRequest`, `ListPetsRequest`, `DeletePetRequest`, `PlaceOrderRequest`, `GetOrderRequest`, `WatchOrderRequest`) as input only, so their unused output types leave the schema.
  - Leave `Pet` undeclared. `CreatePet` and `UpdatePet` take it, so it becomes both: `Pet` for queries, `PetInput` for mutations, with its `kind` oneof as a `@oneOf` input of `DogInput`, `CatInput` and `BirdInput`.
  - Add `type Mutation { createPet(input: PetInput!): Pet!  updatePet(input: PetInput!): Pet!  deletePet(id: ID!): Boolean!  placeOrder(input: PlaceOrderRequestInput!): Order! }` to the hand-written schema. The controllers take the `DataFetchingEnvironment`, read the argument with `Inputs.argument`, and call the existing `PetService` and `OrderService`.
- **Patterns to follow:** the existing `@QueryMapping` controllers and `GraphQlApiTest`; `PetStoreMethods` for the rpc list.
- **Test scenarios:**
  - `createPet` with a dog input returns the stored pet, and the stored record equals what the gRPC `CreatePet` path stores for the same data.
  - `updatePet` changes a seeded pet and a following `pet(id)` query sees it.
  - `placeOrder` with pet ids and attributes returns the order with its `pets` edge resolved.
  - `placeOrder` with an empty `petIds` list fails the existing `not_empty` constraint as a GraphQL error.
  - `createPet` with a malformed `id` UUID returns a GraphQL error naming `input.id`.
  - `createPet` with both `dog` and `cat` set is rejected by `@oneOf`.
  - The generated schema has no `GetPetRequest` object type, and does have `PetInput` and `PlaceOrderRequestInput`.
  - The existing REST, gRPC and GraphQL query tests still pass unchanged.
- **Verification:** the pet store's own build (`cd samples/petstore && ./gradlew build`), which compiles against the in-repo generator.

---

## Verification Contract

- `samples/petstore`: its own `./gradlew build` (a composite build against the in-repo generator), not part of the root build.
- `./gradlew build`: all modules, with Error Prone and NullAway at error severity, `-Werror`, Spotless, Checkstyle and the fixtures JaCoCo gate (LINE 0.8, BRANCH 0.7, not to be lowered). The new runtime `Inputs` class is NullAway-checked like the rest of `:recordbuf-graphql`.
- Stop conditions: a change to an existing golden's content; lowering the coverage gate.

## Definition of Done

- `./gradlew build` is green with the gate unchanged.
- The option, the input index and the input schema behave as R1 to R10 state, each with generator tests, including every R6 and KTD4 failure.
- A mutation argument reads into a record through `Inputs` in a fixture execution test, and an invalid value is a GraphQL error naming its path.
- Every existing fixture schema still builds.
- The pet store declares its services, serves `createPet`, `updatePet`, `deletePet` and `placeOrder` through `Inputs`, and its build is green.
- The GraphQL and options references and the solutions note describe inputs as built.
