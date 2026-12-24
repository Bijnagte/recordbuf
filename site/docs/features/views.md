---
icon: material/layers-triple-outline
---
#:material-layers-triple-outline: Views and composition

Build a message out of smaller ones and still work with it as one flat record. A **view** is a
message other messages can **flatten**: the composite's record exposes the view's fields as its own,
hands the view back whole, and implements a generated interface, so code written against the view
accepts every message that carries it.

## How it works

- **Declare a view** with `option (recordbuf.view) = {};`. It gets a generated interface,
  `<Message>View`, with one accessor per field.
- **Flatten it** into a composite with `[(recordbuf.flatten) = {}]` on a field. The composite's
  record gets a flat accessor for each of the view's fields (`pet.name()`), keeps the view itself
  (`pet.data()`, `pet.toPetData()`), and implements the view's interface.
- **[One shape per surface](#one-shape-per-surface).** Code and clients see a flat pet. The protobuf wire
  and Avro keep each view a nested message, so flattening an existing field does not change the wire.
- **Required by default.** A flattened view is `not_null`: the composite always has it.
  `{nullable: true}` makes it optional, and then the composite does not implement its interface,
  since the flat accessors can return null.

## The `.proto`

The pet store splits a pet into what identifies it, what a client says about it, and what the server
records:

``` proto title="petstore.proto"
--8<-- "snippets/views/petstore.proto:views"
```
{ .annotate }

1. Each of the three is a view, with a generated `PetIdView`, `PetDataView`, `PetMetadataView`.
2. A view's fields keep their own options: constraints, `java_type`, oneofs.
3. A client sends `PetData`; the server adds `PetMetadata`. Neither has to repeat the other.

A pet is the three together, and a request carries just the views it needs:

``` proto title="petstore.proto"
--8<-- "snippets/views/petstore.proto:pet"

--8<-- "snippets/views/petstore.proto:update"
```
{ .annotate }

1. Flattened: `pet.id()` reads `pet.petId().id()`. `PetId` is also the entity key (see
   [GraphQL](graphql.md)).

## One shape per surface

```mermaid
flowchart LR
  nested["<b>Nested</b><br/>each view is a message<br/><br/>Protobuf binary<br/>proto3 JSON<br/>Avro"]
  pet["<b>Pet record</b><br/>petId, data, metadata"]
  flat["<b>Flat</b><br/>the views' fields are Pet's own<br/><br/>Java accessors and builder<br/>Jackson JSON, JSON Schema<br/>GraphQL"]
  nested <--> pet <--> flat

  classDef external fill:#ffffff,stroke:#333333,color:#000000
  classDef internal fill:#eeeeff,stroke:#6666aa,color:#000000
  class nested,flat external
  class pet internal
```

One pet, as its record writes it with Jackson:

``` json title="Jackson JSON: flat"
--8<-- "snippets/views/pet-flat.json"
```

And the same pet's protobuf bytes, printed as proto3 JSON by protobuf-java:

``` json title="proto3 JSON: nested"
--8<-- "snippets/views/pet-nested.json"
```

## The generated Java

The view interface lists the view's fields, and how to get the view back as its own record:

``` java title="PetDataView.java"
--8<-- "snippets/views/PetDataView.java:iface"
```
{ .annotate }

1. One accessor per field, with the same Java type as on the view record.
2. The record itself for a `PetData`; the component for a composite.

The composite holds each view as a component and implements its interface:

``` java title="Pet.java"
--8<-- "snippets/views/Pet.java:record"
```
{ .annotate }

1. The view, whole. The protobuf wire writes it as field 2, a nested message.
2. Every required view's interface. `Priced` is the app's own interface (`java_interface`), satisfied
   by the flat `priceCents()`.

The flat accessors read through to the view:

``` java title="Pet.java"
--8<-- "snippets/views/Pet.java:name"
--8<-- "snippets/views/Pet.java:topetdata"
```
{ .annotate }

1. `pet.name()` is `pet.data().name()`.
2. No copy: the component is the view record.

The builder is flat too. A flat setter edits a copy of the view set so far, built once at `build()`:

``` java title="Pet.java (Builder)"
--8<-- "snippets/views/Pet.java:setter"
--8<-- "snippets/views/Pet.java:lazy"
```
{ .annotate }

1. `Pet.builder().name("Rex")` sets the name on the pet's `PetData`.
2. Starts from the view already set (or `toBuilder()` of the pet), so flat setters and
   `data(...)` combine.

A request that flattens the same views implements the same interfaces:

``` java title="UpdatePetRequest.java"
--8<-- "snippets/views/UpdatePetRequest.java:record"
```
{ .annotate }

1. An `UpdatePetRequest` is a `PetIdView` and a `PetDataView`, with no `PetMetadata`.

## Using it in an app

The sample's repository and service take views, not concrete messages:

``` java title="PetRepository.java and InMemoryPetRepository.java (written by the app)"
--8<-- "snippets/views/PetRepository.java:find"

--8<-- "snippets/views/InMemoryPetRepository.java:key"
```
{ .annotate }

1. Accepts a `PetId`, a `Pet`, an `UpdatePetRequest`, a `GetPetRequest`: anything that carries the id.
2. `toKey()` drops unknown fields and JSON extras, so an id decoded from any client finds its pet.

``` java title="PetService.java (written by the app)"
--8<-- "snippets/views/PetService.java:update"
```
{ .annotate }

1. REST passes a `PetId` from the path and a `PetData` body; gRPC and GraphQL pass the one
   `UpdatePetRequest` as both.

`toKey()` is generated on every view record:

``` java title="PetId.java"
--8<-- "snippets/views/PetId.java:tokey"
```
{ .annotate }

1. The same value without the carriers, safe as a map or DataLoader key.

## The failure shape

- **A missing required view** is a violation like any missing `not_null` field, on every path:
  `Pet.builder().name("Rex").build()` throws
  `2 constraint violations on Pet: petId: must not be null; metadata: must not be null`
  (see [Validation](validation.md)). Flat Jackson JSON cannot tell an absent required view from an
  empty one, so it reads a view with none of its properties as the empty view.
- **A view graph that cannot work fails generation**, in one error listing every conflict:
  flattening a message that is not a view, a flatten cycle, reaching the same view through two
  flattened paths, requiring a view nested inside the composite's own record, a clashing interface
  name, or two flat accessors (or JSON or GraphQL names) that collide.

## See it for yourself

With the pet store records on the classpath:

```java
Pet pet = Pet.builder().id(UUID.randomUUID()).name("Rex").priceCents(12000)
    .addedAt(Instant.now()).build();

PetIdView id = pet;            // a Pet is a PetIdView
pet.name();                    // "Rex", flat
pet.toPetData().name();        // "Rex", through the view
PetData data = pet.data();     // the view record itself

UpdatePetRequest request = UpdatePetRequest.builder().id(pet.id()).name("Max").build();
PetIdView sameId = request;    // the request carries the same id view
sameId.toPetId().toKey().equals(pet.toPetId().toKey()); // true
```

## What it does not do

- **No flattening on the wire.** Protobuf, proto3 JSON and Avro keep views nested; only Java, Jackson
  JSON, JSON Schema and GraphQL are flat. Flattening an existing field therefore changes those shapes,
  and a required flattened view rejects a message that leaves it out, which the plain field accepted.
  Use `{nullable: true}` where producers may omit it.
- **No repeated, map or oneof flattening.** Only a singular field whose type is a view.
- **No interface for an optional view.** A `{nullable: true}` view gives flat accessors that may
  return null, so the composite does not implement the view's interface.

## Next steps

- [Views](../reference/options.md#views) in the options reference: declaring, flattening, naming the
  interfaces, and what fails generation.
- [GraphQL](graphql.md), where views become interfaces and id views key entities.
- [JSON](json.md), for the flat JSON a composite reads and writes.
