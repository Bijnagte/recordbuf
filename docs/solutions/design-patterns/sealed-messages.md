---
title: "Sealed messages: the record of a message split into a sealed interface and its variants"
date: "2026-12-26"
category: docs/solutions/design-patterns
module: "bijnagte.recordbuf.plugin.core.SealedSourceMapping"
problem_type: design_pattern
component: codegen
severity: high
applies_when:
  - "Adding a method to every generated record, or a writer that reads or makes records"
  - "Changing how a message is constructed in generated code"
  - "Changing the JSON of a oneof with inline members"
tags:
  - sealed
  - oneof
  - codegen
  - jackson
  - micronaut-serde
---

# Sealed messages

`(recordbuf.sealed) = {oneof: "kind"}` turns `Pet` into an interface that permits `DogPet`, `CatPet` and `OtherPet`.

## How it is built

`RecordSourceMapping.emit` makes the record that the message would have, as `RecordParts`: the draft of the record, its
components with the field of each, its builder and its JSON surface. `SealedSourceMapping.types` hands these out: the
methods become default methods of the interface, the components become abstract accessors, and the nested types (codec,
`Interop`, `Builder`, the oneof's interface) move over as they are. Each variant is a record with the same components, the
member in place of the oneof. When a variant needs another part, add it to `RecordParts`; do not look for it in the finished
record.

So what refers to the message does not change: `Pet.PetCodec`, `Pet.Kind`, `Pet.Builder`, `pet.kind()`.

## Rules for new generator code

- **Ask `RecordMember.of(m)` what a record exposes**: its fields, the views it flattens with their members, and its oneofs,
  each with the message that declares it and whether a nullable view is on the way. Do not write another walk over
  `Field.flattened()` for it; the ones there were had come to disagree.
- **Ask `OneofCase`** for the type of a oneof member that is set, for its value and for how to make one.
- **Read a component through `SealedSourceMapping.read(m, name)`** in a method that goes on the message's type. A record
  reads its field, an interface has to call the accessor.
- **Make a value through `SealedSourceMapping.construct(m, args)`.** It is `new Pet(...)` for a record, and for a sealed
  message the private factory that picks the variant.
- **Take a builder that can change the kind from `Pet.builder(pet)`**, not `pet.toBuilder()`. The latter is the variant's own
  at run time, which can only build that variant.
- **Look a value's type up by `isInstance`**, not by `getClass()`: a value's class is the variant's.
- **A oneof's JSON style depends on the object it is in.** `InlineOneofs.members` takes that object. A sealed oneof is inline
  in the message it seals, and in the declared style where a message that is not sealed flattens it.

- **A member can be sealed too.** The variant holds the member as its interface and exposes only what all of its records
  have. Its builder starts from `Dog.builder(dog)`, by the rule above. For Serde, `SealedSerde` marks the member's oneof as
  one that cannot be read, because Serde chooses a class only for the value it reads, not for one inside a creator.

## What we learned

- **Jackson calls a static `@JsonCreator` on an interface.** So `Pet.fromJson` is the creator of an inline oneof unchanged,
  with `keepUnknowns`, error paths and GraphQL inputs. `@JsonTypeInfo` would have needed new handling for all three: it
  buffers tokens, so the reader's position is lost, and it calls `serializeWithType`.
- **Micronaut Serde needs `@JsonTypeInfo`**, because it gives a creator no mapper. `include = EXISTING_PROPERTY` with
  `visible = true` works. `PROPERTY` writes a class name as the kind of the default variant.
- **`@JsonIgnore` and getters.** Jackson takes an accessor named `get…` or `is…` for a getter. A variant's accessors for its
  member's fields are not JSON, so those get a write-only name instead of being ignored: ignoring a name also drops it from
  what is read.
- **An inherited member type hides others.** In the file of `DogPet`, the simple name `Size` means `Pet.Size` when `Pet`
  nests one. `GeneratedFiles.javaSource` takes the inherited types for that.
