---
title: "Opt-in GraphQL FormatBridge: SDL built from the graphql-java AST, wiring built from the codegen AST"
module: "bijnagte.recordbuf.plugin.graphql.GraphQlBridge"
problem_type: design_pattern
component: tooling
severity: medium
date: "2026-11-29"
last_refreshed: 2026-12-10
category: docs/solutions/design-patterns
applies_when:
  - "Changing the .graphqls output or the <PascalStem>GraphQlWiring class emitted by GraphQlBridge"
  - "Adding a proto-to-GraphQL mapping (oneof, map, well-known type, federation entity, ref edge)"
  - "Deciding whether a new generator surface should be opt-in or default-on"
  - "Emitting Java or SDL from the generator for code that must pass NullAway and -Werror"
  - "Changing how a message reaches input types, or how an argument is read with `Inputs`"
  - "Changing view interfaces, flat composite types or id-view entity keys and refs"
tags:
  - graphql
  - format-bridge
  - graphql-java
  - federation
  - dataloader
  - codegen
  - opt-in
---

# Opt-in GraphQL FormatBridge: SDL built from the graphql-java AST, wiring built from the codegen AST

## Context

recordbuf has an opt-in GraphQL `FormatBridge` (added in PR #27, input types in PR #34). For each enabled `.proto` file it emits a `graphql/<java pkg path>/<stem>.graphqls` (object types, plus input types for input roots) and a `<Stem>GraphQlWiring` class next to the records. The wiring implements `bijnagte.recordbuf.graphql.GraphQlFileWiring` from the `:recordbuf-graphql` runtime module (`graphql/`). The entry point is `generator/src/main/java/bijnagte/recordbuf/plugin/graphql/GraphQlBridge.java`. The pieces are `GraphQlModel` (proto to GraphQL model), `GraphQlSchemaGenerator` (SDL) and `GraphQlWiringSourceMapping` (Java), all in `generator/src/main/java/bijnagte/recordbuf/plugin/graphql/`. Relationship validation lives in `generator/src/main/java/bijnagte/recordbuf/plugin/model/Relations.java`. The options are `graphql` (file, 50014), `entity` (message, 50015), `ref` (field, 50016) and `graphql_usage` (message, 50019), in `options/src/main/proto/recordbuf_options.proto`. Read this before adding another bridge or changing this one. The decisions below were each paid for by a failed or rejected attempt.

## Guidance

**1. Off by default; requires Jackson.**
- Resolution order is per-file `recordbuf.graphql` option, then the `graphql` plugin flag, then off (`GraphQlBridge.enabledFor` → `BridgeContext.enabled(Feature.GRAPHQL, file)`; `Feature.GRAPHQL` holds the `graphql` key and defaults to off).
- An unrecognised `graphql` flag value, and any unknown plugin parameter key, fail the run rather than being ignored (`PluginParameters.flag`; `CodeGenerator.requireKnownParameters`).
- It is off because the generated wiring references graphql-java, so default-on would break every existing consumer's compile on upgrade.
- Generation fails with an explanatory message when `recordbuf.jackson = false` (`GraphQlBridge.emit`). Leaf rendering, `json_name` and dynamic WKTs come from the single Jackson surface.

**2. SDL: graphql-java language AST plus `AstPrinter`, not strings and not `GraphQLSchema`.**
- `GraphQlSchemaGenerator` builds a `Document` and prints it with `AstPrinter.printAst` (`GraphQlSchemaGenerator.render`).
- A `GraphQLSchema` plus `SchemaPrinter` is not possible. A per-file schema has no `Query` root, uses scalars declared elsewhere and references types from other files, so it cannot be built into a schema.
- AstPrinter limits:
  - It does not print comments. The two header comment lines are a plain string prefix in `GraphQlSchemaGenerator.render`.
  - It does not escape `"""` in block descriptions, so the generator keeps its own escaping (`GraphQlSchemaGenerator.commentLine`).
- Cost: graphql-java is an `implementation` dependency of the generator, and the fat jar grew from about 15.6 MB to 19.5 MB (figures from the PR notes; not re-measured).

**3. Wiring Java: codegen AST, never string concatenation.**
- A first draft that concatenated Java strings was rejected in review.
- Build `J.raw` templates with typed placeholders (`@T` type, `@N` identifier, `@S` string literal, `@E` sub-expression; `GraphQlWiringSourceMapping.wireType`, `withFetcher`). Use statement nodes (`J.local`, `J.ifThen`, `J.ret`, `J.throwing` and `J.expr`) where statements are needed (see the `GraphQlWiringSourceMapping` class Javadoc). Never put `return`, `;` or `{` inside a string.
- The branch adds two codegen nodes, built through `J`:
  - `J.lambda(param, expr)` and `J.lambda(param, elements...)` (`Lambda`; used by `GraphQlWiringSourceMapping`).
  - A string literal, passed as an `@S` template argument instead of concatenating quotes (`GraphQlWiringSourceMapping.wireType`, `withFetcher`).
- Every field gets an explicit generated fetcher, with no `PropertyDataFetcher` and no reflection.
- Fetchers read their source through `Sources.source(env, X.class)` (`GraphQlWiringSourceMapping.source`, defined in `graphql/.../Sources.java:25`). graphql-java 26 is JSpecify-annotated, so `env.getSource()` is `@Nullable` and calling it directly fails NullAway on the generated code. Route new fetchers through the helper.

**4. Shared definitions ship once, in the runtime jar, outside `graphql/`.**
- Scalars (`Long`, `DateTime`, `Duration`, `Bytes`, `JSON`) and the federation v2.5 `@link` are resources at `graphql/src/main/resources/recordbuf/graphql/{scalars,federation}.graphqls`.
- Repeating `scalar Long` per file makes graphql-java reject the merged registry as redefined types. `@link` fails without the federation transform.
- The classpath directory is `recordbuf/graphql/`, deliberately not `graphql/`, because Spring for GraphQL scans `classpath:graphql/**` by default. An earlier location under `graphql/` (removed during review) risked loading `federation.graphqls` in non-federated apps.
- The default scan only resolves the app's own root, so apps add the runtime files by URL via `RecordbufGraphQl.scalarsSchemaUrl()` and `federationSchemaUrl()` (the resource constants at `RecordbufGraphQl.java:25-26`). The petstore does this in a `GraphQlSourceBuilderCustomizer` (`samples/petstore/.../graphql/GraphQlConfig.java:50-55`). A hard-coded schema-location property was tried and removed.

**5. Edges resolve through a DataLoader named after the target class.**
- The name is `Class#getName()` (`DataLoaders.name(Class)`, `DataLoaders.java:28`). This is Spring for GraphQL's `BatchLoaderRegistry.forTypePair` default, so Spring apps register a mapped batch loader with no recordbuf glue. Plain graphql-java uses `DataLoaders.register`.
- A `ref` whose key differs from the target's default key (entity key, else `id`) uses `<class name>#<key>` (`DataLoaders.java:40`).
  - The generator sets `loaderKey` only when the key differs from the default (`GraphQlModel.addEdge`).
  - Review found that a validated-but-ignored key override would have sent `sku` values to the `id` loader.
- A missing id gives `null` plus a GraphQL error naming the id (`Edges.loadOne/loadMany`, `Edges.java:40-135`). A `null` id skips the lookup with no error, and so does a singular id without presence that holds its proto default (`""`, `0`), because unset cannot be told from set (`GraphQlWiringSourceMapping.unsetCheck`). To-many edges are `[T]!` with nullable elements.
- A scalar id field and its key must have the same Java type (an early petstore gave `Order.pet_ids` a `java_type UUID` for this reason). An id view field instead matches a key that is a flattened field of the same view, and its loader is keyed by the view record, normalized with `toKey()` (see 14).
- `Relations` validates `ref` and `entity` against the whole request's file table, because the target may be in another file (see its class Javadoc). It rejects empty type, edge or key. Unsuitable entity key types (bytes, floats) are listed in `UNKEYABLE_TYPES`.

**6. Federation.**
- `entity` adds `@key`. `_entities` lookups reuse the same loader as edges (`EntityHandler.loaded`).
- The key is either one singular scalar field (`@key(fields: "id")`) or a flattened id view, whose leaves are all keyed and joined with spaces (`@key(fields: "tenantId id")`; `EntityHandler.loadedByView`, `stubByView`). Keys are no longer single-field only.
- A non-resolvable entity is a key-only stub message carrying the owning subgraph's type name, with no synthesized types. Edges to a stub build it from the id with no loader: the wiring emits `<Target>.builder().<key>(id).build()` (`GraphQlModel.addEdge`; `GraphQlWiringSourceMapping.stubOf`). `_entities` lookups for a stub use `EntityHandler.stub`.
- Apollo `federation-graphql-java-support` 7.1.1 is `compileOnly` in the runtime (`graphql/build.gradle.kts:44`). Only the package-private `FederatedSchemas` touches Apollo, after a `Class.forName` presence check (`RecordbufGraphQl.requireFederationLibrary`). Non-federated apps therefore need no Apollo jar.
- Apollo prints `@key(fields : "id", resolvable : true)`, with a space before the colon and `resolvable` always present. Assertions must match that spacing (`GraphQlFederationTest.java:150-152`).

**7. Oneofs, maps and names.**
- A oneof becomes a union. Scalar and enum cases, well-known-type message cases, and message cases that appear more than once get wrapper object types with one `value` field (named `<Union><Case>`, see `GraphQlModel.unionOf`). The union field name follows `json_oneof` when set (`GraphQlModel.oneofFieldName`).
- Two cases of the same message in one oneof, where one is an identity subtype, fail generation loudly. The Java records cannot tell them apart (`GraphQlModel.unionOf`; also logged in `docs/known-findings.md`).
- Maps become entry lists.
- Input names (`<Name>Input`, `<Owner><Oneof>Input`, `<Owner><Field>EntryInput`) are claimed in the same name registry as object types, so a clash fails generation.
- Empty messages get a `_: Boolean` placeholder field that resolves to null (`GraphQlModel.PlaceholderSlot`; fetcher in `GraphQlWiringSourceMapping.fetcher`).
- Reserved type names fail generation: the built-in scalars, the runtime's shared scalars (`Long`, `DateTime`, `Duration`, `Bytes`, `JSON`), the root types (`Query`, `Mutation`, `Subscription`) and anything starting with `_`; so do enum values `true`/`false`/`null` (`GraphQlNames.RESERVED_TYPE_NAMES`, `RESERVED_ENUM_VALUES`, `requireNotReservedType`).

**8. Testing shape.**
- Fixtures pass `graphql=on` for every file, including the vendored conformance proto. The generated schema and wiring therefore compile under NullAway, Error Prone and `-Werror`.
- `GraphQlSchemaBuildTest` builds an executable schema per `.graphqls`.
- `GraphQlJacksonParityTest` compares GraphQL leaves with Jackson output, using only exactly representable floats because GraphQL `Float` is a double.
- Result assertions use Jackson `JsonNode` and JSON Pointer. An untyped Map/List walker was rejected in review.
- The JaCoCo gate was kept (line about 0.81 against the 0.8 minimum, as reported by the fixtures run in this work) after adding the runtime module to scope.

**9. Input types: one request-wide index, built before any file is written.**
- `GraphQlInputs` is built once per request in `GenerationRun`, next to `IdentityCases`, from the plain (pre-identity) models of every generated file. It reaches the bridge through `BridgeContext`, and each file asks it which of its own messages emit an input type.
- Input reach crosses files: a root in one file reaches a message in another, and no single file's model can see that. This is the same reason the identity-subtype index is built first.
- Its conflicts are collected into one `IllegalStateException` that lists every pair, so one pass fixes them all.

**10. The same-run rule (KTD4): everything an input root reaches is generated in this run, with the bridge on.**
- A split build, with a dependency generated in another run or with the bridge off, would reference a `<Message>Input` that no schema defines.
- The check runs at generation, where the file names are known. At schema build time the same gap would show only as an undefined type.

**11. Read the argument through Jackson, after a schema-driven reshape (KTD7).**
- Not generated converters: a second mapping per record would repeat `json_name`, the format types, the temporal forms, oneof selection and constraint reporting, and it would drift from the Jackson surface.
- Not Spring's binder: it is Spring-only and cannot build sealed oneofs, format types or maps.
- graphql-java has no object mapping. An argument reaches a fetcher as a map of already-parsed values. `Inputs` walks that value along its GraphQL input type, rewrites the two places where the shapes differ (a `@oneOf` member set flat; a list of map entries keyed by `key`), renders scalars through their own serialize, then calls `convertValue`. The walk follows the schema, so it reads nested inputs from any file and the generated wiring does not change.

**12. `@recordbufMapEntry` is an explicit marker.**
- A map and a hand-written list of `{key, value}` inputs have the same GraphQL shape. The runtime must not guess from a name, so the generated entry input carries `@recordbufMapEntry`, declared once in the shared `scalars.graphqls`.
- `@oneOf` needs no declaration: graphql-java ships it as a built-in.

**13. Spring error-mapping gotcha.**
- `Inputs.argument` throws `GraphqlErrorException` with the input path. Spring for GraphQL turns an unhandled exception into an internal error, so the app maps `GraphqlErrorException` and keeps its message and `inputPaths` extension (the pet store's `GraphQlErrorAdvice.unreadableInput`).
- Match the outer exception, not its cause. The cause is the underlying violation, such as a `ConstraintViolationException`, and it has no input path; a handler for the cause answers without the path.

**14. Views: interfaces, flat types and id-view keys.**
- A view gets an SDL `interface` in its own file only; object types list every interface they require transitively; composite object and input types are flat. Interfaces are open across files, so `RecordbufGraphQl.configure` merges every wiring's `interfaceImplementations()` into one class-based type resolver per interface (`Interfaces.register`); apps pass all file wirings to one `configure` call.
- Entity keys and refs may be id views (see 5 and 6): the generated wiring calls the view's `toKey()` before every load, and `_entities` converts the representation into the view with Jackson first.
- The full rationale is in `docs/solutions/design-patterns/message-view-composition.md`.

## Why This Matters

- Each decision above was reached after a wrong turn that compiled or looked plausible: string-built Java, per-file scalars, shared files under a scanned path, an ignored key override. Repeating them costs a review round or a runtime failure. Several only show up as a mismatch between graphql-java, Spring and Apollo behaviour, not as a generator error.
- The loader-naming contract is the public seam between generated code and an app's batching. Changing it silently breaks every consumer's loader registration.
- The off-by-default choice and Apollo's `compileOnly` status keep the dependency cost opt-in. Non-GraphQL consumers pay nothing, and non-federated GraphQL consumers do not need Apollo.

## When to Apply

- Adding another `FormatBridge` (OpenAPI, ...): copy the shape (an `enabledFor`/`emit` pair plus a `Feature`). Gate it off by default if generated code needs a new dependency for every file (gRPC is default-on because it emits nothing for a file without a `service`), build the textual artifact from the target library's AST, build Java through the codegen AST, and ship shared definitions once in a runtime resource.
- Touching GraphQL generation: oneof/union rules, input roots, relationship or entity options, reserved names, or the loader names.
- Changing resource locations in `:recordbuf-graphql` (mind Spring's `classpath:graphql/**` scan) or upgrading graphql-java, Spring for GraphQL or Apollo (revisit the AstPrinter and spacing assumptions).

## Examples

Generated wiring is built from codegen nodes, never from string concatenation (shape from `GraphQlWiringSourceMapping.wireType`):

```java
// builder side
J.raw("wiring.type(@S0, @E1)", name, J.lambda("type", typeBody));
// emitted fetcher body reads the source via the NullAway-safe helper
Sources.source(env, Pet.class).priceCents()
```

Loader names (`DataLoaders.name`):

```text
io.example.Pet           // edge to Pet by its default key (entity key, else id)
io.example.Pet#sku       // ref with key = "sku" differing from the default key
```

Petstore wiring of the shared runtime schemas by URL (`GraphQlConfig.java:50-55`; the surrounding builder call is abridged):

```java
.schemaResources(
    new UrlResource(RecordbufGraphQl.scalarsSchemaUrl()),
    new UrlResource(RecordbufGraphQl.federationSchemaUrl()))
```

Federation output that tests must match (`GraphQlFederationTest.java:150-151`):

```graphql
type Customer @key(fields : "id", resolvable : false)   # key-only stub for another subgraph's type
type Pet      @key(fields : "id", resolvable : true)
```

Oneof to union with a wrapper (illustrative; exact names come from `GraphQlModel`):

```graphql
union ShapeKind = Circle | ShapeKindName   # message case direct; string case `name` wrapped
type ShapeKindName { value: String! }
```

## Related

- `docs/solutions/design-patterns/all-shapes-avro-structural-twin.md`: the first `FormatBridge` (Avro); this doc describes the second.
- `docs/solutions/design-patterns/recordbuf-jackson-json-surface.md`: the Jackson surface GraphQL requires and mirrors.
- `docs/solutions/design-patterns/oneof-identity-subtypes.md`: identity vs wrapper cases, which decide union members.
- `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`: why generated Java goes through the codegen AST.
- `docs/solutions/tooling-decisions/enable-unnecessarily-fully-qualified-codegen-short-names.md`: short-name rule the generated wiring must satisfy.
- `docs/solutions/design-patterns/message-view-composition.md`: views, interfaces and id-view keys.
- `docs/known-findings.md`: generator findings logged during this work.
- Plan: `docs/plans/2026-11-28-003-feat-graphql-bridge-plan.md`; PR #27 (merged).
