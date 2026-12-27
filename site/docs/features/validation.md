---
icon: material/shield-check-outline
---
#:material-shield-check-outline: Validation

Constrain your records at the boundary — required, not-blank, in-range — and write the rules once,
on the `.proto`. recordbuf puts the matching Jakarta Bean Validation annotations on the generated
record, and enforces the one rule it can always check itself: **a required value is never missing**.

## How it works

There are two layers. The record enforces required values, and your `Validator` checks the rest:

```mermaid
{{ flow_style }}
flowchart LR
  in["new, builder()<br/>fromBytes<br/>Jackson"] --> ctor["<b>Record constructor</b><br/>not_null, flattened views"]
  ctor -->|all present| validator["<b>Your Validator</b><br/>@NotBlank, @Size, @Min, ..."]
  validator -->|no violations| ok["Valid record"]
  ctor -->|missing| missing["RecordViolationException<br/>no record is made"]
  validator -->|violations| broken["ConstraintViolationException<br/>from you or your framework"]

  class in,validator plain
  class ctor,ok java
  class missing,broken fail
{{ flow_classes }}
```

- **The record** (yellow) checks `not_null` fields and flattened views, which are required by default.
  Every way of making a record goes through its constructor, so one with a missing required value
  cannot exist.
- **Your `Validator`** checks everything else. `not_blank`, `size`, `min`, `pattern` and the rest become
  `@NotBlank`, `@Size`, `@Min`, `@Pattern` on the record component. recordbuf never runs a `Validator`:
  your framework does (Spring's `@Valid @RequestBody`), or you call `Validator.validate` yourself.

`RecordViolationException` is a `ConstraintViolationException`, so one error handler serves both layers.
Jackson wraps it when it reads JSON; [the failure shape](#the-failure-shape) shows how to unwrap it.

## The `.proto`

The worked example is the [pet store]({{ repo_url }}/tree/main/samples/petstore) schema. A pet's id
is required, and what a client says about a pet carries the everyday constraints:

``` proto title="petstore.proto"
--8<-- "snippets/validation/petstore.proto:petid"

--8<-- "snippets/validation/petstore.proto:petdata"
```
{ .annotate }

1. `not_null`: the record rejects a `PetId` without an id, on every construction path.
2. A name must contain a non-whitespace character and be at most 64 characters.
3. At most ten tags. Repeated and map fields take only `not_empty`, `size` and `valid`, and repeated ones `unique_items`.
4. The price cannot be negative.

A request that carries a view can cascade into it with `valid`, so a `Validator` checks the nested
data against its own constraints:

``` proto title="petstore.proto"
--8<-- "snippets/validation/petstore.proto:update"
```
{ .annotate }

1. `valid` becomes `@Valid` on the component: a `Validator` descends into `PetData`.

## The generated Java

Each constraint becomes the Jakarta annotation of the same name on the record component:

``` java title="PetData.java"
--8<-- "snippets/validation/PetData.java:record"
```
{ .annotate }

1. `not_blank` and `size` become `@NotBlank @Size(max = 64)`.
2. `size` on a repeated field constrains the list's size.
3. `min: 0` becomes `@Min(0L)`.

The compact constructor is where required values are enforced. It collects every missing value
first, then throws them together:

``` java title="PetData.java"
--8<-- "snippets/validation/PetData.java:constructor"
```
{ .annotate }

1. A plain `string` is non-nullable in Java, so a `null` name is a violation. (The builder starts it
   at `""`, the proto3 default.)
2. Nothing is allocated unless a check fails; all violations are thrown in one exception.

Wire decode does not stop at the first bad field either. A nested record's violations are re-rooted
under the field that holds it, and merged with the outer record's own:

``` java title="Pet.java"
      --8<-- "snippets/validation/Pet.java:decode-nested"
...
  --8<-- "snippets/validation/Pet.java:decode-result"
```
{ .annotate }

1. `PetData` failed: its violations are kept under the path `data.…` and decoding carries on.
2. Throws everything found, or returns the record when nothing was.

## Mapped types and wiring

| In the `.proto` | On the record component | Enforced by |
|---|---|---|
| `not_null` | `@NotNull` | the record (construction and decode) |
| `flatten = {}` (a required view) | `@NotNull` | the record |
| `not_blank`, `email`, `pattern` | `@NotBlank`, `@Email`, `@Pattern` | your `Validator` |
| `not_empty`, `size` | `@NotEmpty`, `@Size` | your `Validator` |
| `unique_items` | `@UniqueItems`, recordbuf's own | your `Validator` |
| `min`, `max`, `positive` | `@Min`, `@Max`, `@Positive` | your `Validator` |
| `past`, `future` | `@Past`, `@Future` | your `Validator` |
| `valid` | `@Valid` | your `Validator` (cascade) |
| `items`, `keys`, `values` | the same annotations on the element type: `List<@Email String>` | your `Validator` |

What the schema does not know, such as a new field or enum value, is not an error on the protobuf wire. A service
that wants to reject it calls [`requireNoUnknowns()`](evolution.md#rejecting-unknowns-in-the-service-that-owns-the-schema),
which throws the same exception.

The full list, and which field types each member applies to, is in the
[options reference](../reference/options.md#validation). A constraint on a field it does not apply to
fails generation.

The generated code needs `jakarta.validation-api` on the classpath (for the annotations and the
exception type); `recordbuf-runtime` brings it. To run the annotation checks, add a provider such as
Hibernate Validator. The pet store sample validates REST bodies with Spring's `@Valid`, and maps every
`ConstraintViolationException` to an HTTP 400 problem detail and a gRPC `INVALID_ARGUMENT`.

## Generated config

Validation adds no schema files of its own. The constraints do carry into the other surfaces: the
[JSON Schema](../reference/json-schema.md#constraints) bridge emits the matching keywords, and a
`not_null` field is non-null (`!`) in a GraphQL [input type](../reference/graphql.md#input-types).
On GraphQL, only `not_null` is checked when the input is read; run your `Validator` for the rest.

## The failure shape

Building a `Pet` without its required `petId` and `metadata` views:

```java
Pet.builder().name("Rex").priceCents(1200).build();
```

throws a `RecordViolationException` (a `ConstraintViolationException`) with every missing value:

```text
2 constraint violations on Pet: petId: must not be null; metadata: must not be null
```

Decoding a wire message that carries only the pet's id reports the same way, with property paths:

```text
2 constraint violations on Pet: data: must not be null; metadata: must not be null
```

A `Validator` reports the annotation constraints. For a `PetData` with the name `" "` and the price
`-1`:

```text
name: must not be blank
priceCents: must be greater than or equal to 0
```

Each violation is a regular `ConstraintViolation` with a property path, a message and a message
template. The exception carries no stack trace — it describes the input, not a bug — and reports at
most 100 violations (`totalViolations()` and `truncated()` tell you about the rest). Malformed or
truncated bytes are not violations: they stay an `IOException`, so you can answer them differently.

JSON reads stop at the first error, as Jackson does. Pass the exception to
`JsonViolations.translate(e)` (in `recordbuf-json`) to get the same exception type with a JSON property
path.

## See it for yourself

With the pet store records and Hibernate Validator on the classpath (the
[tutorial](../tutorial.md) sets up a project in a few minutes), this prints both layers:

```java
try {
  Pet.builder().name("Rex").priceCents(1200).build();
} catch (ConstraintViolationException e) {
  System.out.println(e.getMessage());
  // 2 constraint violations on Pet: petId: must not be null; metadata: must not be null
}

Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
PetData data = PetData.builder().name(" ").priceCents(-1).build(); // builds: not a required-value failure
validator.validate(data)
    .forEach(v -> System.out.println(v.getPropertyPath() + ": " + v.getMessage()));
// name: must not be blank
// priceCents: must be greater than or equal to 0
```

## Unique items

`unique_items` on a repeated field says that no two of its elements are equal:

``` proto
repeated string tags = 4 [(recordbuf.constraints) = {unique_items: true}];
```

The field stays a `List`, in the order given. Jakarta Validation has no annotation for this, so the component gets
`@UniqueItems` from `recordbuf-runtime`, which every Jakarta `Validator` can run. JSON Schema says `uniqueItems: true`.
Like the other constraints your `Validator` checks, it does not stop a record with duplicates from being built or decoded.
Messages are compared as records, so two that differ only in fields the schema does not know are not equal.

## What it does not do

- **recordbuf never runs a `Validator`.** Only required values are enforced by the record. An empty
  name or a negative price builds fine until your `Validator` sees it.
- **A plain proto3 scalar is never "missing" on the wire.** Its absence is indistinguishable from the
  default, so `not_null` is only meaningful where absence is observable: a message, a well-known
  type, an `optional` scalar, a oneof member, or a JSON property.
- **Element constraints have their own members.** On a repeated or map field, `size`, `not_empty`,
  `unique_items` and `valid` constrain the collection; `items`, `keys` and `values` constrain each element. Your
  `Validator` reports the element: `emails[1].<list element>`.
- **Empty lists and maps are never a violation** of a required value.

## Next steps

- The [options reference](../reference/options.md#validation) for every constraint member.
- The [pet store sample guide](../guides/petstore.md) for the error handling in a real app.
- [Views and composition](views.md), where flattened views are required by default.
