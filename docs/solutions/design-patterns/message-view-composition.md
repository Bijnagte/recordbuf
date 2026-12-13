---
title: "Message view composition: nested on the wire, flat in Java, Jackson, JSON Schema and GraphQL"
module: "bijnagte.recordbuf.plugin.model.Views"
problem_type: design_pattern
component: codegen
severity: high
date: "2026-12-10"
category: docs/solutions/design-patterns
applies_when:
  - "Changing the view options ((recordbuf.view), (recordbuf.flatten), (recordbuf.view_naming)) or the view_prefix / view_suffix parameters"
  - "Changing what a composite record, its builder or its Jackson creator generates (ViewSourceMapping, CompositeJsonSourceMapping)"
  - "Adding a writer or format bridge that must decide whether a view field is nested or flat"
  - "Changing GraphQL interfaces, id-view entity keys, id-view refs or the loaders they read"
  - "Debugging a SmallRye (code-first GraphQL) type that lost the fields of a flattened view"
tags:
  - views
  - composition
  - flatten
  - jackson
  - graphql
  - federation
  - dataloader
  - smallrye
  - codegen
---

# Message view composition

## Context

Proto has no inheritance or mixins. The pet store's `Pet` mixed a server-assigned id, client data and
server metadata in one message, so `CreatePet(Pet)` made the id and `added_at` nullable everywhere, and
ids were raw UUID strings repeated across requests and events. Views fix that: a message declared
`(recordbuf.view)` (or flattened in the same run) gets a generated view interface, and a composite
flattens view-typed fields with `(recordbuf.flatten)`. The plan is
`docs/plans/2026-12-10-001-feat-message-facet-composition-plan.md`; the adopter reference is the
*Views* sections of `site/docs/reference/{options,generated-output,json-schema,graphql}.md`.

The code: `model/Views` (the request-wide index), `core/ViewSourceMapping` (view interfaces, the record's
view surface, the builder), `core/CompositeJsonSourceMapping` (flat Jackson), `jsonschema/JsonSchemaGenerator`
(`allOf`), `graphql/GraphQlModel` and `GraphQlWiringSourceMapping` (interfaces, flat slots, id-view keys),
`model/Relations` (id-view entity and ref validation), and in the runtime `graphql/Interfaces`,
`EntityHandler.loadedByView` / `stubByView`. Each decision below is non-obvious; most replaced a first
idea that compiled.

## Guidance

**1. Nested on the wire, flat where code and clients read.**
- A composite declares real message fields (`PetData data = 2`), so protoc, protobuf-java, grpc-java,
  the protobuf binary, proto3 JSON (`Interop`) and Avro all see nested messages. The codec, `Interop`, the
  Avro converter and the gRPC marshallers needed no change (KTD10). This keeps zero divergence from the
  reference.
- The Java record's accessors, Jackson JSON, JSON Schema and GraphQL are flat, because those are the
  surfaces where an interface (`PetIdView`) or a structural type (TypeScript from the schema or SDL) gives
  reuse. The cost: a composite's Jackson JSON and its proto3 JSON have different shapes.
- Unknown data round-trips within the format it arrived in, never across. On the wire, in proto3 JSON and
  in Avro each view keeps its own unknown fields. On flat Jackson only the composite's `jsonExtras`
  captures unknown properties; views built by the composite's creator have none. An app that moves a view
  into a composite moves the extras too (the pet store's `PetService.withData`).

**2. Views are components; flat accessors delegate.**
- The record holds `PetId petId, PetData data, PetMetadata metadata`. Each view keeps its presence and
  unknown fields, extracting a view is an accessor, and the canonical constructor, `equals`, `hashCode`
  and `toString` stay nested.
- Flat accessors (`name()` → `data.name()`) are methods in the record body, not interface default
  methods (KTD3). A framework that reflects on the record class (SmallRye) then sees them. A transitive
  leaf delegates to the inner view's own flat accessor, so nesting needs no special case.
- `to<View>()` is on every view interface: a view returns `this`, a composite its component.

**3. Presence: required unless `nullable`, and only required views are implemented.**
- `(recordbuf.flatten) = {}` implies `not_null` (`ProtoOptions.fieldConstraints` adds it to the
  field's `Constraints`, so every surface that reads `not_null` follows); `{nullable: true}` opts out,
  and combining it with an explicit `not_null` fails generation. The default was nullable at first:
  every sample field ended up `not_null` anyway, and a nullable default made users opt into the
  interface field by field. The cost is that flattening now changes what the wire accepts.
- A flattened view is null exactly when absent on the wire, so a present-but-empty view re-encodes as
  present (protobuf-java parity). Leaves of a nullable view are `@Nullable`, boxed when primitive.
- A composite implements a view interface only for a `not_null` view field: a nullable view's flat
  accessor may return null, which a non-null interface method cannot allow. A view's interface extends
  the interfaces of the views it requires and declares the leaves of its nullable views as nullable
  methods instead.
- Flat Jackson can only tell a view is present from its properties (KTD6). A `not_null` view cannot be
  absent, so the creator always builds it, keeping the per-leaf null guards: an empty one round-trips
  (goldens `view/item-id-empty` and `view/line-item-id-empty`), and a JSON object without its leaves
  reads as the empty view, whose own `not_null` leaves report. A nullable view is present when any of
  its properties is. So a present-but-empty nullable view whose leaves all have presence writes nothing
  and reads back as null from Jackson (golden `view/line-audit-empty.jackson.json`). That loss is
  Jackson-only; the wire and Avro keep it.
- The builder keeps a lazy sub-builder per view (seeded from the view already set); `build()` leaves an
  untouched view null, so an unset `not_null` view still reports its construction violation (KTD5).

**4. Flat Jackson is one composite creator plus flat getters, not `@JsonUnwrapped`.**
- The composite's `fromJson` takes every leaf, oneof member and discriminator and builds each view through
  its builder. View components are `@JsonIgnore`; flat accessors carry the leaf's `@JsonProperty`,
  aliases and (de)serializers as the view's own component has them. View oneofs reuse the per-member
  getter path identity oneofs and `micronaut_serde=on` use.
- Creator parameters for view leaves are boxed, so a missing property leaves a nullable view absent
  instead of defaulting it (a `not_null` view's builder keeps its default).

**5. Two collision namespaces, one error.**
- `Views` claims every name a composite would expose in two namespaces: Java accessors (own fields and
  oneofs, every leaf and oneof of the tree, each view field's accessor, the builder's `<field>Builder`,
  each `to<View>()`, `toKey()` on a view, and the carriers `unknownFields` / `jsonExtras`) and JSON plus
  GraphQL names. A clash in either fails generation naming both owners.
- Interface names are checked against every type of the request, enclosing records, oneof interfaces,
  the view's nested types and other views' interfaces.
- Like `IdentityCases` and `GraphQlInputs`, `Views` is built once per request in `GenerationRun` and
  collects every conflict (undeclared view, bad name, cycle, diamond, nested required view, collision)
  into one `IllegalStateException`. It records the results on the model (`Message.viewInterface`,
  `Field.flattened`), so no writer re-derives them.

**6. The cyclic-inheritance rule.**
- A composite that requires a view nested inside its own record (directly, or through the `not_null`
  views of its views) would make its record implement an interface nested in itself. Java rejects that
  as cyclic inheritance, and the error only shows up at `javac` time in the user's build. `Views` rejects
  it at generation and says to move the view out or drop `not_null`. A nullable flatten of the same view
  is fine: it adds no interface.

**7. Inference is per run; declaration is the cross-module contract.**
- An undeclared message is a view only when it is flattened in the run and its own file is generated in
  the run. Whether it is a view can therefore change with which files share a run; declaring avoids that.
- A view in an imported-only file must be declared, and it is named in this run by its file's
  `view_naming` and this run's `view_prefix` / `view_suffix`. Another module built with other parameters
  would name it differently, so a shared view should carry an explicit `name`.
- Every view gets `toKey()`, not only entity keys, so an id view generated in another module works as a
  key or ref target without knowing about it in advance.

**8. GraphQL interfaces need a merged, class-based type resolver.**
- A view's SDL interface is declared in the view's own file only. An object type lists every interface it
  requires transitively, as GraphQL requires.
- When no schema declares a view's interface (its file is generated in the run with GraphQL off, or is
  imported with `(recordbuf.graphql) = false`), a composite in another file skips that interface and
  declares the view's unions and entry types itself, as for an input-only view (`GraphQlModel
  .flattenedInterfaceName`). An imported view without that option keeps its interface, so its module must
  generate its schema.
- An enum reached through a nullable view resolves to null only when a nullable view on the way is absent;
  an unset enum of a present view is its zero value, as on the view's own type. The fetcher walks the view
  components, since the flat accessor cannot tell the two apart.
- An interface is open: its implementing types can live in other files' schemas, so no single file wiring
  can resolve it. The plan's per-file `instanceof` chain was replaced by a merge: each `GraphQlFileWiring`
  reports `interfaces()` and `interfaceImplementations()` (record class → object type), and
  `RecordbufGraphQl.configure` registers one resolver per interface over all wirings passed
  (`Interfaces.register`). Apps must pass every file wiring of the schema to one `configure` call;
  a missing one fails at query time naming the interface and class.
- Inputs are flat with no interfaces (GraphQL inputs have none); `Inputs.argument` reads them through
  the composite's flat creator.

**9. Id views key loaders by the view record, normalized with `toKey()`.**
- `entity {key: "pet_id"}` may name a flattened view field: the key is all its leaves, and `@key(fields:)`
  joins them with spaces (`"tenantId id"`). The key field must be `not_null` (`Relations` fails generation
  otherwise): an entity always has its key, and a nullable view would leave its flat key leaves null. A `ref` may sit on an unflattened field typed as the same view,
  singular or repeated; repeated refs therefore nest (`"petIds": [{"id": ...}]`). The single-field forms
  are unchanged.
- A record's `equals` includes `unknownFields` and `jsonExtras`, so an id decoded with unknown data would
  miss a map keyed by clean ids. `toKey()` drops both, recursively through flattened views, and returns
  `this` when there is nothing to drop (no allocation on the common path). The generated wiring calls it
  before every `loadOne` / `loadMany`; `_entities` converts the representation's key fields into the view
  with Jackson (`Inputs.convert`) and then calls it. The default loader name stays `DataLoaders.name(Target.class)`.

**10. SmallRye code-first GraphQL needs `@Query`, copied from the view field.**
- SmallRye makes a field of a getter or a `@Query` method only; record accessors are neither, and it drops
  an interface with no fields. So a view field's `field_java_annotation` is also written on the view
  interface's method and on every composite's flat accessor (`ViewSourceMapping`). The Quarkus sample puts
  `@Query` on every view field this way. The annotation's `@Target` must allow `METHOD`.
- Views also closed the old "`@Key` on the input class" gap: `createPet` takes `PetData`, not the entity.
  The flat oneof input remains a SmallRye gap (`docs/known-findings.md`, *SmallRye GraphQL reads a oneof
  input flat*).

**11. Opt-in is proven by a diff.** A schema that declares no view and flattens no field must generate
byte-identical output (R30). The generated trees of the fixtures and samples were diffed before and
after each phase, not argued.

## Why This Matters

- The wire/flat split is the feature's contract with protobuf-java and with JSON clients; moving either
  surface to the other side silently breaks interop or the structural reuse views exist for.
- Presence, the `not_null` implements rule and the cyclic-inheritance rule each produce code that either
  fails NullAway or `javac` in the user's build, or loses data, if relaxed.
- The loader key contract (view record, `toKey()`-normalized, default loader name) is a public seam with
  app code, like the scalar loader names before it.

## When to Apply

- Adding a format: decide nested (reads the wire shape, like Avro) or flat (reads the Jackson shape, like
  JSON Schema and GraphQL) and follow `FlattenedView` from the model; never re-derive views.
- Adding a generated accessor or method on records: claim its name in `Views`, or a composite can collide.
- Adding a GraphQL runtime hook that spans files: merge across wirings in `RecordbufGraphQl`, as interfaces
  and entities do.

## Examples

A composite's flat accessor and `to<View>()` (generated `Pet`, abridged):

```java
public record Pet(PetId petId, PetData data, PetMetadata metadata, ...)
    implements PetIdView, PetDataView, PetMetadataView, ProtobufMessage {
  @Override
  @JsonProperty("name")
  public String name() {
    return data.name();
  }

  @Override
  public PetId toPetId() {
    return petId;
  }
}
```

The id view's key normalization (generated `PetId`):

```java
public PetId toKey() {
  if (unknownFields.isEmpty() && (jsonExtras == null || jsonExtras.isEmpty())) {
    return this;
  }
  return new PetId(id, null, UnknownFields.empty());
}
```

The entity handler the wiring registers for an id-view key:

```java
EntityHandler.loadedByView(Pet.class, List.of("id"), PetId.class, PetId::toKey)
```

## Related

- `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md`: the GraphQL bridge, loaders and
  federation this extends.
- `docs/solutions/design-patterns/recordbuf-jackson-json-surface.md` and
  `jackson-oneof-discriminator-naming.md`: the Jackson surface the flat creator builds on.
- `docs/solutions/design-patterns/json-schema-bridge-design.md`: the schema the `allOf` composition extends.
- `docs/solutions/design-patterns/oneof-identity-subtypes.md`: the other request-wide index (`IdentityCases`).
- `docs/solutions/design-patterns/unknown-field-capture-reemit.md`: the carriers each view keeps.
- `CONCEPTS.md`: *View*, *Composite*.
