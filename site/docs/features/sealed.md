---
icon: material/shape-outline
---
#:material-shape-outline: Sealed messages

A oneof says which kind a message is. With one option, the kind becomes the Java type:

```proto
message Pet {
  option (recordbuf.sealed) = {oneof: "kind"};
  string name = 1;
  oneof kind {
    Dog dog = 2;
    Cat cat = 3;
  }
}
message Dog { string breed = 1; }
message Cat { bool indoor = 1; }
```

`Pet` is then a sealed interface, with a record for each member and one for no known member:

```java
switch (pet) {
  case DogPet d -> d.name() + ", a " + d.breed();
  case CatPet c -> c.indoor() ? "indoor" : "outdoor";
  case OtherPet o -> o.name();
}

void groom(DogPet dog) { ... }   // no other pet gets here
```

## When to use it

Use it when code cares which kind it has: it takes only dogs, or treats each kind in its own way. A plain record with a
oneof can be switched over too (`switch (pet.kind())`), but it has no type for "a pet that is a dog". Keep the record when
the oneof is a detail of the message, or when the message has several oneofs that matter equally: only one can seal it.

## The records

- **Names** are the member and the message: `DogPet`, `CreditCardPayment`. The one for no known member is `OtherPet`.
  Generation fails when a type has the name already. The option can set others:
  `{oneof: "kind", other_name: "UnknownPet", name: {member: "dog", name: "Hound"}}`.
- **Fields.** A record has the fields of the message and those of its member: `dog.name()` and `dog.breed()`. The member is
  there as one value too, as `dog.dog()`. A member that is no message has only that: `sku.sku()`.
- **A field with the name of its member** keeps it. With `Text text` and a field `string text`, `text()` is the string and
  `textValue()` the `Text`.
- **Names that clash fail generation**, with JSON or without: `Pet` and `Dog` cannot both have a `name`.
- **`OtherPet`** is a pet with no kind, or with one that a newer schema added. Protobuf and Avro cannot tell the two apart.
  When JSON named the kind, `kindUnrecognized()` has the name.

## Building

Each record has its own builder, with the fields of the member:

```java
DogPet rex = DogPet.builder().name("Rex").breed("Lab").build();
DogPet poodle = rex.toBuilder().breed("Poodle").build();
```

A pet of any kind can be changed without knowing which it is, and its kind can be replaced:

```java
Pet renamed = pet.toBuilder().name("Max").build();      // the same kind
Pet cat = pet.toBuilder().kind(someCat).build();        // a CatPet
Pet any = Pet.builder().name("Tom").kind(someCat).build();
```

`kind(...)` returns another builder, so go on with that one: on the builder of a `DogPet`, the old one cannot build any
more.

## Kinds of kinds

A member can be sealed itself. Say that the breeds of a dog differ too:

```proto
message Dog {
  option (recordbuf.sealed) = {oneof: "breed"};
  int32 age = 1;
  oneof breed { Lab lab = 2; Poodle poodle = 3; }
}
```

`Dog` is then a sealed interface with the records `LabDog`, `PoodleDog` and `OtherDog`. `DogPet` stays one record, which
holds a `Dog`:

```java
switch (pet) {
  case DogPet d -> switch (d.dog()) {
    case LabDog lab -> d.name() + " fetches " + lab.favoriteToy();
    case PoodleDog poodle -> d.name() + " has a " + poodle.haircut();
    case OtherDog other -> d.name() + " is " + other.age();
  };
  case CatPet c -> c.name();
  case OtherPet o -> o.name();
}
```

A `DogPet` has the fields that every dog has, such as `d.age()`. Those of one breed are on its record. A `LabDog` is a `Dog`
and no `Pet`: it has no pet name. The JSON is flat, with a discriminator for each level:
`{"name": "Rex", "kind": "dog", "age": 3, "breed": "lab", "favoriteToy": "ball"}`.

Give the two oneofs different names, as here `kind` and `breed`: a `DogPet` has both, so two of one name fail generation.
When breeds have no fields of their own, an enum is simpler.

## What it changes outside Java

| Format | With the option |
|---|---|
| protobuf, proto3 JSON, Avro | the same bytes and text |
| Jackson JSON | the [inline style](json.md#inline-oneof-members), whatever `json_oneof_style` says: `{"name": "Rex", "kind": "dog", "breed": "Lab"}` |
| JSON Schema | that of the inline style |
| GraphQL | the same schema: `type Pet` with a union `kind`. Fetchers can return any of the records |

`Pet` reads any kind from JSON, and `DogPet` only a dog. The rules for a missing or unknown `kind` are those of the
[inline style](json.md#inline-oneof-members).

The GraphQL type stays an object on purpose. A federated entity that is an interface makes every other subgraph that
mentions it change too.

With [Micronaut Serde](https://github.com/Bijnagte/recordbuf/blob/main/samples/petstore-micronaut/SERDE.md)
(`micronaut_serde`), sealed messages are the way to get inline JSON. The discriminator is then needed for every kind, an
unknown one always fails, and `Inputs` cannot read a GraphQL input of such a message. Serde chooses a record at one level
only: the JSON of a `DogPet` whose `Dog` is sealed too fails and says why, while that of a `CatPet` works.

SmallRye GraphQL cannot use a sealed message as an input type, because a GraphQL input is no interface. Give it a request
message without the option.

## With views

A message that [flattens](views.md) a sealed view stays a record, and holds the view as the sealed type. Its JSON does not
change when the view is sealed. It can be sealed by the same oneof with its own option:

```proto
message PetData {
  option (recordbuf.view) = {};
  option (recordbuf.sealed) = {oneof: "kind"};
  string name = 1;
  oneof kind { Dog dog = 2; Cat cat = 3; }
}
message Pet {
  option (recordbuf.sealed) = {oneof: "kind"};
  string id = 1;
  PetData data = 2 [(recordbuf.flatten) = {}];
}
```

A `DogPet` then holds a `DogPetData`, and has `id()`, `name()` and `breed()`. The view has to be required and sealed by that
oneof itself.

## Changing a schema

- **Adding a member** adds a record. A `switch` without a default then no longer compiles until it handles the new kind.
  A service with the older schema gets it as `OtherPet`, and passes it on.
- **Turning the option on or off** changes the Java type, and the JSON when the oneof is in the nested style. The wire, Avro
  and GraphQL stay as they are.
