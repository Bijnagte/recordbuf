---
title: Sealed Messages - Plan
type: feat
date: 2026-12-26
topic: sealed-message
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Sealed Messages - Plan

## Goal Capsule

- **Objective:** Let a message opt in to being a sealed interface in Java, with one record per member of a chosen oneof, so that code can name, switch over and build "a pet that is a dog".
- **Product authority:** The Product Contract, confirmed by the repository owner, then the Planning Contract. It covers [issue #136](https://github.com/Bijnagte/recordbuf/issues/136) without its GraphQL part. `STRATEGY.md` bounds scope.
- **Stop conditions:** Stop and surface the change instead of making it if:
  - the content of an existing golden would change;
  - a coverage minimum would need lowering;
  - the vendored `fixtures/src/main/proto/test_messages_proto3.proto` would need an edit;
  - generated output would change for a schema that does not use the option;
  - `apiCheck` reports a break;
  - the proof in U1 shows that Jackson with `keepUnknowns` cannot meet R16 to R18.
- **Execution profile:** Deep, nine units. Each unit passes the repo's gates.
- **Tail ownership:** Ends with `./gradlew build` green, the docs updated and a pull request open.
- **Open blockers:** None.

---

## Product Contract

### Summary

`option (recordbuf.sealed) = {oneof: "kind"}` makes `Pet` a sealed interface that permits `DogPet`, `CatPet` and `OtherPet`.
Each is a record with the message's own fields and those of its member.
The JSON is that of an inline oneof, and works in Jackson and in Micronaut Serde.
The protobuf wire, proto3 JSON and Avro do not change. The GraphQL schema changes only by a directive on an input type.

```java
switch (pet) {
  case DogPet d -> d.name() + ", a " + d.breed();
  case CatPet c -> c.indoor() ? "indoor" : "outdoor";
  case OtherPet o -> o.name();
}

DogPet rex = DogPet.builder().name("Rex").breed("Lab").build();
```

### Problem Frame

A record with a oneof can be switched over today, with `switch (pet.kind())`.
What it cannot do is name one kind.
A method for dogs takes a `Pet` and checks, or takes a `Dog` and loses the pet's name.
The unset case is a `null` in the switch, which is easy to forget outside one.

Inline JSON (#134) has a related gap.
Micronaut Serde cannot read it into a record, because the record's creator cannot read a member once the kind is known.
It can pick a class by its discriminator.

### Key Decisions

- **`Pet` itself is the union.** A sealed view beside the record would be smaller, but code could still pass a plain `Pet` around, and Serde would stay unsolved.
- **Named by kind and message.** The type of a dog is `DogPet`, a top-level record. `Dog` is already the member's own record.
- **Fields are collapsed for callers, and the member is kept as one piece.** Accessors, builder setters and JSON are flat. The record component is the `Dog`, as a composite holds a view. Otherwise a `DogPet` would have no place for the unknown protobuf fields inside the `Dog`.
- **One variant for "no known kind".** Protobuf and Avro cannot tell an unset oneof from a member they do not know, so two variants would promise a difference that only JSON has.
- **GraphQL keeps `type Pet` with its union.** A federation entity that is an interface forces every other subgraph that mentions it to use `@interfaceObject`, and makes one subgraph own every kind. An interface for other messages only would change the type of a message that later becomes an entity. The union evolves equally well when a kind is added.
- **A composite opts in itself.** Sealing a view must not change the JSON, the wire or the kind of type of the messages that flatten it, which may be in another team's file. Only the Java type of the view they hold becomes sealed.

### Requirements

**Opting in**

- R1. A message option names the oneof that seals the message. A message has at most one.
- R2. With the option unset, the generated code, JSON and schemas do not change.
- R3. A message that requires a sealed view can opt in with the name of that view's sealed oneof. Without its own option it stays a record, holds the view as its sealed type, and keeps the JSON of the oneof's declared `json_oneof_style`.
- R4. The option can name another type for a member's variant and for the "other" variant.

**Java types**

- R5. The message becomes a sealed interface with the accessor of every component its record would have, the oneof's included, and with `kindUnrecognized()`. The nullable accessor per member, such as `dog()`, is only on that member's variant.
- R6. There is one record per member, named `<Member><Message>`, and one named `Other<Message>`. Each is declared beside the interface.
- R7. The variant of a message member has the member's fields as its own accessors, and an accessor for the member. The variant of another member has an accessor for its value. When a member's field has the name of the member, that name is the field's, and the accessor for the member gets the suffix `Value`.
- R8. The "other" variant is the message with the oneof unset. Only there can `kindUnrecognized()` be non-null.
- R9. Each variant has a typed builder with flat setters. It starts from an empty member, so a variant can be built without setting any of the member's fields. Any value of the message also gives a builder that sets the common fields and keeps the kind, whichever kind it is.
- R10. A value of any kind can be made from the oneof's value, and the kind of a value can be replaced.
- R11. The interfaces that the record would implement are implemented: the declared ones, those of required views, and that of a member that is a view.
- R12. Views, map values, lists, other messages, gRPC stubs and Avro wrappers refer to the message by the same type name as before.

**Formats**

- R13. The protobuf wire, proto3 JSON and Avro of a sealed message are byte for byte those of the same message without the option, unknown fields included.
- R14. The GraphQL schema is the same as without the option, apart from a directive that marks the `@oneOf` input of a sealed message. Outputs, inputs, edges and entities work with variants.
- R15. JSON has the inline shape of #134, whatever `json_oneof_style` says.
- R16. The discriminator is needed to read every kind, also one with its own property. A property of a member without it fails, unless the mapper has `keepUnknowns`, which keeps it as an unknown property of the "other" variant. A discriminator beside another member's own property fails with every mapper, also when the discriminator is unknown.
- R17. An unknown kind fails by default. A mapper with `keepUnknowns` reads it as the "other" variant and writes its name and properties back.
- R18. The other rules of #134 for reading, unknown values and error paths hold. When a member's file has Jackson off, everything generates, and the JSON of the message fails when used and says why.
- R19. The JSON works with Micronaut Serde (`micronaut_serde`), except that an unknown kind always fails there. A composite without its own option keeps the limit of #134: if its oneof is declared inline, its JSON fails.
- R20. JSON can be read into a variant's type, and fails when the discriminator names another kind.
- R21. The JSON Schema definitions keep their names. They are those of an inline oneof, with the discriminator required for every member in inputs too.

**Failures at generation**

- R22. Generation fails, with every conflict in one error, for:
  - an option that names no oneof of the message or of a view it requires, or a view that is not sealed by it;
  - a variant name that another type of the package has, or that two variants share;
  - a name that a variant would expose twice, also with Jackson off: among the message's fields and oneofs, the member's fields and oneofs, the views that either flattens, and the names every record has. A field with the name of its own member is the exception of R7;
  - JSON names that clash, by the rules of #134, while the JSON is generated;
  - a member that is itself sealed.

**Documentation**

- R23. The docs show the option, say when to choose it over `json_oneof_style` alone, and state what a change of the option breaks.

### Acceptance Examples

`Pet` has `name` and the oneof `kind` with `Dog dog` (`breed`), `Cat cat` (`indoor`) and `string sku`, sealed by `kind`.

- AE1. **Covers R5 to R7, R15.** `{"name":"Rex","kind":"dog","breed":"Lab"}` reads as a `DogPet` whose `name()` is Rex, `breed()` is Lab and `kind()` equals `dog()`. It is written back the same.
- AE2. **Covers R8, R13.** Bytes with no kind, and bytes with a member of a newer schema, both decode to an `OtherPet` and encode to the same bytes.
- AE3. **Covers R13.** Bytes with an unknown field inside the `Dog` decode to a `DogPet` and encode to the same bytes.
- AE4. **Covers R9.** Given a `Pet` of any kind, setting the name through its builder gives the same class with another name.
- AE5. **Covers R10.** Replacing the kind of a `DogPet` with a `Cat` gives a `CatPet` with the same name. Kept JSON properties that are a member's fields are gone.
- AE6. **Covers R16.** `{"sku":"A-1"}` fails with a plain mapper and names `kind`. `{"kind":"dog","sku":"A-1"}` fails with every mapper.
- AE7. **Covers R17.** `{"kind":"fish","scales":true}` fails with a plain mapper. With `keepUnknowns` it is an `OtherPet` that is written back with both properties.
- AE8. **Covers R3.** `PetRecord` requires the sealed view `PetData`. Without its own option, `petRecord.data()` is a `PetData` that can be switched over. With it, the kind of a dog is `DogPetRecord`, and its `data()` is a `DogPetData`.
- AE9. **Covers R19.** AE1 and AE6 hold under Micronaut Serde.
- AE10. **Covers R22.** With `Dog.name`, generation fails and names `Pet.name` and `Dog.name`, with Jackson on or off.
- AE11. **Covers R7.** `{"kind":"text","text":"hi"}` reads as a `TextPet` whose `text()` is `hi` and whose `textValue()` is the `Text`.

### Scope Boundaries

- A GraphQL interface for a sealed message, and a `@oneOf` input type for SmallRye GraphQL.
- More than one sealed oneof for a message.
- Sealing a member of a sealed message. Its fields could not be collapsed.
- A sealed message whose sealed view is nullable.
- Loose fields in place of the member component.
- Keeping unknown kinds under Micronaut Serde.
- Changing the pet store samples to sealed messages. The option gets a fixture and a Serde test.

### Dependencies / Assumptions

- **#134 is in.** Its name collection, clash check, JSON Schema alternatives and test schemas are the base.
- **Serde was tried by hand.** Micronaut Serde 3.2.6 and Jackson 3.3.1 read and wrote hand-written variants with `@JsonTypeInfo` and `EXISTING_PROPERTY` alike. `PROPERTY` wrote a class name as the kind of the "other" variant. The test did not cover `keepUnknowns`.
- **There are no adopters yet,** so the shape can still change before a release.

### Sources / Research

- The findings are in a [comment on #136](https://github.com/Bijnagte/recordbuf/issues/136#issuecomment-8098810942).
- [Apollo's rules for entity interfaces](https://www.apollographql.com/docs/graphos/schema-design/federated-schemas/entities/interfaces) decided the GraphQL question.
- `docs/solutions/design-patterns/message-view-composition.md` and `oneof-identity-subtypes.md` describe the two mechanisms that this builds on.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **The option is `(recordbuf.sealed)` on the message, extension 50029.** `SealedOptions` has `oneof`, `other_name`, and a repeated `variant` of member and name.
- KTD2. **The interface keeps the accessors, so readers do not change.** The codec's encode half, `Interop`, the Avro bridges and the GraphQL wiring read through `v.name()` and `v.kind()`. Those stay on `Pet`, with `kind()` still null when nothing known is set.
- KTD3. **One factory chooses the variant.** It is a generated static method on `Pet` with the parameters of the record's canonical constructor. Five places construct a message record today: the codec's decode, `Interop`, the JSON creator, the builder's `build()`, and `toKey()`. All but the JSON creator call the factory. That moves to the variants. When an opted-in composite lacks its required view, the factory chooses the "other" variant, whose constructor reports the missing field as today.
- KTD4. **A variant is a composite.** The generator makes a synthetic `Message` for each variant, with the common fields and a required flattened field for the member. The view code then emits accessors, flat setters and flat JSON. The synthetic message is for the record writers only: no bridge, schema or codec sees it. The member need not be a declared view, which `FlattenedView` requires today. It gets a member form without a view interface: no `implements`, no `to<View>()`, and `@Override` only where an interface declares the accessor. When the member is a view, its interface is implemented. A variant's `toKey()` clears only the variant's own carriers and leaves the member as it is.
- KTD5. **The nested types stay on `Pet`.** The oneof's interface `Pet.Kind`, the codec, `Interop`, and nested messages and enums are members of the interface. Their names do not change, so nothing that refers to them does. Variants have no codec, and their `toByteArray()` calls that of `Pet`. A variant inherits these member types, so their simple names are taken in its file: another type of the same name is written in full.
- KTD6. **`Pet.Builder` becomes a sealed interface with the common setters.** Every variant's builder implements it and returns its own type. `Pet.builder()` returns a further public builder, here called `AnyBuilder`, that also has the oneof's setter. `Pet.builder(pet)` starts one from an existing value, with its kind and carriers. The Avro wrappers, the codec's chunked decode, and the sub-builder of a composite that did not opt in use `AnyBuilder`. `withKind` on `Pet` replaces the kind.
- KTD7. **JSON is chosen by type, not by a creator.** `Pet` gets `@JsonTypeInfo` with `EXISTING_PROPERTY`, a visible discriminator and the "other" variant as the default, and `@JsonSubTypes`. Each variant's creator takes the discriminator and its own flat fields. It passes the unknown properties through a check in `recordbuf-json` for what belongs to another member. Under Serde the creator has the parameter shapes that composites have there.
- KTD8. **`keepUnknowns` must follow the type choice.** Its serializer writes no unknown values in `serializeWithType`, and its paths assume one token stream. Choosing a type goes through both. U1 proves the fix before the generator relies on it.
- KTD9. **GraphQL looks up types by the message's class.** `Interfaces` and `Entities` in `recordbuf-graphql` match `getClass()` exactly. They fall back to the registered class that the value is an instance of.
- KTD10. **A marked input type tells `Inputs` to write the inline form.** The generated SDL marks the `@oneOf` input of a sealed message with an applied directive, as map entries are marked. Only the input of a message that is sealed itself is marked. `Inputs` then puts the member's fields and the discriminator beside the other fields, and remembers where it did. This works for Serde-shaped records too, where the mapper attribute of #134 has no reader. Jackson then reports `input.breed`, and `Inputs` puts the member back in, so error paths keep the documented `input.dog.breed`.

### High-Level Technical Design

```mermaid
classDiagram
  class Pet {
    <<sealed interface>>
    name()
    kind() Pet.Kind or null
    kindUnrecognized()
    toBuilder() Pet.Builder
    withKind(kind) Pet
    PetCodec, Interop, Kind
  }
  class DogPet {
    <<record>>
    String name
    Dog dog
    jsonExtras
    unknownFields
    breed()
  }
  class SkuPet {
    <<record>>
    String name
    String sku
    jsonExtras
    unknownFields
  }
  class OtherPet {
    <<record>>
    String name
    jsonExtras
    unknownFields
  }
  Pet <|.. DogPet
  Pet <|.. SkuPet
  Pet <|.. OtherPet
  DogPet o-- Dog
```

How a value is made and read:

```mermaid
flowchart LR
  wire["Protobuf decode"] --> factory
  proto["Interop"] --> factory
  avro["Avro, chunked decode"] --> any["AnyBuilder"] --> factory["Factory on Pet"]
  json["JSON"] -->|"kind"| creator["Variant's creator"]
  factory --> variant["DogPet, SkuPet, OtherPet"]
  creator --> variant
  variant -->|"name(), kind()"| writers["Codec, Interop, Avro, GraphQL: as today"]
```

### Assumptions

- Method names in KTD3, KTD6 and KTD10 describe roles. A generated name steps aside from a field's, as the existing ones do.
- `java_annotation` and `carrier_java_annotation` go where the record's annotations and components are now, which is on every variant. `java_interface` goes on `Pet`. Field annotations and constraints go on the variants' components.
- A violation in a variant is reported under the path a client or wire sender knows, as for a composite.
- `RuntimeApi.LEVEL` goes up with the generator's constant if a release has shipped level 1 by then.

### Risks

- **Two members of one message type.** `kind()` alone does not say which is set, and the wrapper record of the oneof does. The factory decides on the wrapper, so each has its own variant. U2 tests it.
- **`keepUnknowns` with a chosen type.** If Jackson hides the outer position, handler paths lose their prefix. U1 settles it first.
- **Volume of generated code.** A message with many members gets a record and a builder for each. The docs say so. Nothing is generated twice that can be shared through `Pet`.
- **Golden framework.** Its adapters find a type's reference class, `Interop` and Avro binding from `record.getClass()`. They need the message's type for a variant.

### Sequencing

U1 is a proof and a library change. U2 and U3 are the base for the rest. U4 to U8 build on them, in order. U9 is last.

---

## Implementation Units

### U1. Prove the JSON on hand-written variants

- **Goal:** Know that Jackson, with and without `keepUnknowns`, meets the JSON rules on records written in the planned shape.
- **Requirements:** R16, R17, R18, R20.
- **Dependencies:** None.
- **Files:** `json/src/main/java/bijnagte/recordbuf/json/KeepUnknowns.java`, a new `SealedOneof.java` beside it. Tests: `json/src/test/java/bijnagte/recordbuf/json/SealedOneofTest.java` (new), `JsonModuleTest.java`.
- **Approach:** Follow KTD7 and KTD8. `SealedOneof` holds the check a variant's creator makes, and what the "other" variant does with the discriminator.
- **Execution note:** Write the hand-made `Pet`, `DogPet`, `CatPet`, `SkuPet` and `OtherPet` and their tests first. Stop if a rule cannot be met.
- **Test scenarios:**
  - Covers AE1, AE6, AE7, with the discriminator first, in the middle and last.
  - With `keepUnknowns`, `{"sku":"A-1"}` is kept on the "other" variant, and `{"kind":"fish","sku":"A-1"}` fails.
  - `{"kind":"size","size":"HUGE"}`, where the member is an enum, is written back by `keepUnknowns`.
  - A list, a map value and a field of another record hold a `Pet`.
  - An unknown enum value in a member is kept, written back and reported as `pets[1].size`.
  - `{"kind":"dog","indoor":"yes"}` keeps `indoor`. `{"kind":null}` and `{}` are the "other" variant.
  - `{"breed":"Lab"}` fails and names `kind`, and with `keepUnknowns` it is kept.
  - Reading into `DogPet` works, and fails for a cat.
  - An error in a member has the path `pets[1].breed`.
  - A mapper that skips nulls, and one that ignores case.
  - Writing a value declared as `Pet`, as `DogPet` and as `Object` gives the same JSON, with the discriminator once.
- **Verification:** The existing `keepUnknowns` tests pass unchanged.

### U2. The option, the model and its checks

- **Goal:** The model knows a sealed message's variants, and bad schemas fail with one error.
- **Requirements:** R1, R3, R4, R6, R22.
- **Dependencies:** None.
- **Files:** `options/src/main/proto/recordbuf_options.proto`; `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoOptions.java`, `Message.java`, `ModelLoader.java`, `InlineOneofs.java`, `Views.java`, `FlattenedView.java`, a new `SealedMessages.java`; `plugin/GenerationRun.java`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/model/SealedMessagesTest.java` (new).
- **Approach:** Build an index for the run after `Views`, and record on the `Message` its variants, each with its name and synthetic message (KTD4). An imported sealed message has to give the same answer, so what readers of the type need comes from its descriptor. `Views` finds flattened views from the fields of generated messages only, so it also has to start from the message members of sealed oneofs, imported ones included. The check of Java names reuses the name claims in `Views` and runs whatever Jackson is. A sealed oneof counts as inline for the JSON names of the sealed message and of composites that opt in, also under `micronaut_serde`. For other composites its declared style counts.
- **Patterns to follow:** `Views` for the index and its single error, `InlineOneofs` for names from descriptors, `ProtoText` for tests from `.proto` text.
- **Test scenarios:**
  - Each failure of R22, and a schema with several of them that lists all.
  - Covers AE10. A member's field named as the oneof, with Jackson off, conflicts too.
  - A field with the name of its member does not conflict, but a second field named `<member>_value` then does.
  - An imported member that flattens a view exposes that view's fields.
  - Names: `credit_card` in `Payment` is `CreditCardPayment`. A member `other`, and a message `DogPet` in the package, conflict until a name is set.
  - A nested message's variants are nested beside it.
  - A composite that opts in: with the view sealed, not sealed, nullable, and sealed by another oneof.
  - Two members of one type have two variants.
  - An imported sealed message is recognised in a run that does not generate its file.
- **Verification:** A schema without the option loads and generates as before.

### U3. Java types, codec and Interop

- **Goal:** A sealed message generates, compiles and round-trips on the wire and through protobuf-java.
- **Requirements:** R2, R5 to R13.
- **Dependencies:** U2.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/core/RecordSourceMapping.java`, `CodecSourceMapping.java`, `InteropSourceMapping.java`, `ViewSourceMapping.java`, `Unrecognized.java`, `GeneratedFiles.java`, a new `SealedSourceMapping.java`; `codegen/src/main/java/bijnagte/recordbuf/codegen/source/SourceRenderer.java`; `plugin/GenerationRun.java`; `fixtures/src/main/proto/sealed.proto` (new), `schema_inputs.proto`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/core/SealedEmissionTest.java` (new); `fixtures/src/test/java/bijnagte/recordbuf/fixture/sealed/SealedTest.java` (new); `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/ProtobufBinaryFormat.java`, `Proto3JsonFormat.java`, `ReferenceTypes.java`.
- **Approach:** Follow KTD2 to KTD6. The factory switches over the oneof's value. Only `Pet` extends `UnknownChecks<Pet>`. `rewriteUnknowns` returns the same variant, with one exception: when an enum member's own value was unknown, the kind is no longer set and the result is the "other" variant. That variant takes its unknown-value code from the original message's oneof, not from the synthetic message. The fixture file has each sealed message next to a twin without the option, as `inline_oneof.proto` does. The file starts with Jackson and Avro off. U4 turns Jackson on, and U6 turns Avro on.
- **Test scenarios:**
  - Covers AE2, AE3, AE4, and AE5 without its kept JSON properties.
  - A variant built with no member field set, and one whose member has no fields. A `not_null` field of the member is still reported.
  - An enum member with an unknown number, in both directions.
  - A message that nests an enum `Size`, with a member that uses the package's own `Size`.
  - Every kind has the bytes of its twin, in both directions, also through `Interop`.
  - A second occurrence of the member on the wire merges as in the twin. A later member replaces an earlier one.
  - A switch over `Pet` compiles without a default.
  - A missing `not_null` field of the message and of the member is reported with its path.
  - A member of another package, a scalar, an enum, a well-known type, and a proto2 group.
  - A message wide enough for the chunked codec.
  - A repeated, a map and a singular field of a sealed type, and a member nested in the sealed message.
  - `java_interface`, a member that is a view, constraints, and a deprecated member.
- **Verification:** All three fixture modules compile under their gates, and the generated output of other fixtures is unchanged.

### U4. Jackson JSON

- **Goal:** The generated variants read and write as the hand-written ones of U1.
- **Requirements:** R15 to R18, R20.
- **Dependencies:** U1, U3.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/core/SealedSourceMapping.java`, `CompositeJsonSourceMapping.java`, `JacksonLeafSurface.java`, `Unrecognized.java`; `fixtures/src/main/proto/sealed.proto`. Tests: `fixtures/src/test/java/bijnagte/recordbuf/fixture/sealed/SealedCases.java`, `SealedMatrixTest.java`, `SealedJsonTest.java`, `SealedUnknownsTest.java` (new); `golden/GoldenCaseRegistry.java`, `golden/format/JacksonFormat.java`.
- **Approach:** Follow KTD7. The Jackson goldens of a sealed message equal those of an inline twin.
- **Test scenarios:**
  - The scenarios of U1 on the generated types.
  - The cases of `InlineOneofTest` and `InlineUnknownsTest` that R16 does not change.
  - Goldens for each kind of member, the "other" variant, and a member with views.
  - Covers the kept JSON properties of AE5, and AE11.
  - A member's field with the name of a hidden component, and one with a `get_` prefix.
  - A member whose file has Jackson off.
  - With `jackson=off`, no generated type mentions Jackson.
- **Verification:** New goldens are reviewed by hand, and existing ones are untouched.

### U5. Composites

- **Goal:** Views and sealed messages combine as R3 says.
- **Requirements:** R3, R5, R7, R9, R11.
- **Dependencies:** U4.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/model/SealedMessages.java`, `plugin/core/SealedSourceMapping.java`, `ViewSourceMapping.java`, `CompositeJsonSourceMapping.java`; `fixtures/src/main/proto/sealed.proto`. Tests: `fixtures/src/test/java/bijnagte/recordbuf/fixture/sealed/SealedViewTest.java` (new).
- **Approach:** A variant of a composite flattens the view's variant, so `DogPetRecord` holds a `DogPetData`. A composite that does not opt in keeps its flat JSON in the declared style of the oneof, and builds the view with the factory.
- **Test scenarios:**
  - Covers AE8, in Java, on the wire and in JSON, for both composites.
  - `toPetData()`, and the view's interface as a parameter type.
  - A view two levels deep, sealed at each level.
  - An id view beside the sealed one, and `toKey()` on a sealed view.
  - A composite that does not opt in has the JSON it had before the view was sealed, for a nested and an inline oneof. Its builder can set the oneof.
  - An opted-in composite whose bytes lack the required view.
- **Verification:** The composite's bytes equal those of its twin.

### U6. Avro

- **Goal:** Avro reads and writes sealed messages in both modes.
- **Requirements:** R12, R13.
- **Dependencies:** U5.
- **Files:** `fixtures/src/main/proto/sealed.proto`; `generator/src/main/java/bijnagte/recordbuf/plugin/avro/WrapperSourceMapping.java`, `FieldCoders.java`, `AvroConverterSourceMapping.java`. Tests: `fixtures/src/test/java/bijnagte/recordbuf/fixture/golden/format/AvroTypes.java`; the goldens of U4 and U5 in both Avro formats.
- **Approach:** Schemas and class names come from the message and stay. Where a writer names the record's own builder type or constructor, it uses `AnyBuilder`, also for a change to a wrapper that holds a value.
- **Test scenarios:**
  - Every golden of the twin has the same Avro bytes and JSON.
  - A schema with the field order reversed, and the indexed read, through the existing adapters.
  - An unknown protobuf field inside the member survives an Avro round trip.
- **Verification:** The direct and native fixture modules pass.

### U7. JSON Schema and GraphQL

- **Goal:** The schemas describe sealed messages, and GraphQL serves and reads them.
- **Requirements:** R14, R21.
- **Dependencies:** U5.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGenerator.java`, `plugin/graphql/GraphQlSchemaGenerator.java`, `GraphQlModel.java`, `GraphQlWiringSourceMapping.java`; `graphql/src/main/java/bijnagte/recordbuf/graphql/Interfaces.java`, `Entities.java`, `Inputs.java`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaGeneratorTest.java`; `graphql/src/test/java/bijnagte/recordbuf/graphql/InterfacesTest.java`, `EntityHandlerTest.java`, `InputsTest.java`; `fixtures/src/test/java/bijnagte/recordbuf/fixture/jsonschema/JsonSchemaReadFormsTest.java`, `JsonSchemaRegistry.java`, `fixture/graphql/SealedGraphQlTest.java` (new).
- **Approach:** Follow KTD9 and KTD10. The alternative of every member requires the discriminator. The one with nothing set forbids it and, in an input, every member's properties, where to forbid means to allow only null. A composite that did not opt in keeps the alternatives of its declared style.
- **Test scenarios:**
  - An input payload is valid exactly when Jackson reads it, for the payloads of U1.
  - The SDL of a sealed message equals its twin's, apart from the mark on the input.
  - A query over every kind, a sealed view as an interface, an edge to a sealed entity, and `_entities` for one.
  - An input for each kind and for none, in a list, a map and a composite, and the error path of a bad value.
- **Verification:** `openapi-typescript` narrows on the discriminator, checked by hand.

### U8. Micronaut Serde and native image

- **Goal:** Sealed messages work under Serde and in a native image.
- **Requirements:** R19.
- **Dependencies:** U7.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/core/SealedSourceMapping.java`, `plugin/nativeimage/NativeImageEmitter.java`; `json/src/main/resources/META-INF/native-image/io.github.bijnagte.recordbuf/recordbuf-json/reachability-metadata.json`; `samples/petstore-micronaut/SERDE.md`. Tests: `generator/src/test/java/bijnagte/recordbuf/plugin/MicronautSerdeSurfaceTest.java`, `nativeimage/` tests; a test of generated variants with a real Serde mapper in `samples/petstore-micronaut/src/serdeTest`, run with `-Pserde`.
- **Approach:** The Serde test generates its own small sealed proto, so the shared pet store proto stays as it is. A discriminator that names no member throws in the "other" variant's creator.
- **Test scenarios:**
  - Covers AE9, plus a list, two members that share a field name with another type, and a composite that opts in.
  - A composite that does not opt in works with a nested oneof, and fails with the message of #134 for an inline one.
  - An unknown kind fails and names the known ones.
  - No generated annotation is one that Serde's processor rejects.
  - The metadata registers each variant.
- **Verification:** `./gradlew -Pserde test` passes in the Micronaut sample. It is not part of `check`, so the pull request reports the run.

### U9. Docs

- **Goal:** Users can choose between a record, an inline oneof and a sealed message.
- **Requirements:** R23.
- **Dependencies:** U1 to U8.
- **Files:** `site/docs/features/json.md`, `features/views.md`, `features/evolution.md`, `reference/options.md`, `reference/generated-output.md`, `reference/json-schema.md`, `reference/graphql.md`; `CONCEPTS.md`; `AGENTS.md`; `README.md` if it lists the options; `docs/known-findings.md` for the SmallRye limit; a new `docs/solutions/design-patterns/sealed-messages.md`.
- **Approach:** Lead with one example and the switch. Say what turning the option on changes in Java, that it changes the JSON of a oneof in the nested style, and that composites follow only when they opt in. `CONCEPTS.md` gets *sealed message* and *variant*. `AGENTS.md` gets the option and the next free tag, 50030.
- **Test scenarios:** Test expectation: none -- documentation only.
- **Verification:** The docs site builds.

---

## Verification Contract

| Gate | Command | Applies to |
|---|---|---|
| Module tests while working | `./gradlew :recordbuf-generator:check :recordbuf-json:check :recordbuf-graphql:check` | U1 to U8 |
| Fixtures in every proto mode | `./gradlew :recordbuf-fixtures-direct:check :recordbuf-fixtures-native:check :recordbuf-fixtures-both:check` | U3 to U7 |
| New goldens only | `./gradlew :recordbuf-fixtures-native:seedGoldens`, then no change to an existing golden | U4 to U6 |
| Unchanged output | Diff the generated sources and resources of the other fixtures against `main` | U2 to U8 |
| Serde | `./gradlew -Pserde test` in `samples/petstore-micronaut` | U8 |
| Public API | `./gradlew apiCheck` | U1, U7 |
| Oldest libraries | `./gradlew compatTest -Pcompat=oldest` | Before the pull request |
| Everything | `./gradlew spotlessApply build` | Before the pull request |

---

## Definition of Done

- Every requirement R1 to R23 is met, and each acceptance example has a test.
- `./gradlew build` is green, with no lowered coverage minimum and no changed golden.
- A schema without the option generates the same files as before.
- A sealed message and its twin have identical protobuf, proto3 JSON and Avro output for every golden.
- The Serde test passes with generated code.
- Code from abandoned attempts is removed.
- A pull request is open. It closes #136 and says that the GraphQL interface was decided against, and why.
