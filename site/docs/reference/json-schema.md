---
icon: simple/json
---
#:simple-json: JSON Schema bridge

The JSON Schema bridge is opt-in. For each proto file it writes one JSON Schema document that describes the JSON of the file's records through the [Jackson surface](bindings.md), in both directions: what a record writes, and what it reads. Clients can generate models from it or use it to check a payload before sending it. It can also supply the schemas of an [OpenAPI 3.1 document](../features/json.md#publishing-the-shape-json-schema-and-openapi).

Turn it on for every file with the plugin parameter `jsonschema=on`, or for one file with `option (recordbuf.json_schema) = true;`. The file option wins over the parameter, so `option (recordbuf.json_schema) = false;` opts one file out. The schema describes the Jackson JSON, so a file with the bridge on and `recordbuf.jackson = false` fails generation, and the error names both options. It adds no Java and no dependency: the schema is the whole output.

## Output and input

One message can have two definitions, named as in the [GraphQL schema](graphql.md#input-types):

| | `Pet`, the output | `PetInput`, the input |
|---|---|---|
| Describes | what a record writes: a response | what a record reads: a request |
| A property is `required` | when every record writes it | when a constraint demands a value |
| `null` | never, except in a `google.protobuf.Value` | allowed for a field that tracks presence |
| A value | has the one form that is written | may have the other forms that read |
| Constraints such as `min` and `size` | left out: a record does not enforce them, so its JSON can break them | [included](#constraints) |

So `{"name": "Rex"}` is a valid `PetDataInput`. It is not a valid `PetData`, because a record always writes `status`, `tags` and `priceCents` too.

Every message has an output definition. It also has an input definition when a client sends it. recordbuf knows that from the same two signals as for GraphQL:

- **An rpc.** The request type of an rpc in a `service` is an input, when the same build writes the schema of its file.
- **A declaration.** Without a `service`, declare it:

```proto
message PlaceOrder {
  option (recordbuf.usage) = RECORDBUF_USAGE_INPUT;
  repeated string pet_ids = 1;
}
```

| `(recordbuf.usage)` | Output definition | Input definition |
|---|---|---|
| none, or `RECORDBUF_USAGE_DEFAULT` | yes | when an input reaches it |
| `RECORDBUF_USAGE_OUTPUT` | yes | no; an input that reaches it through a field fails generation |
| `RECORDBUF_USAGE_INPUT` | no; an output that reaches it through a field fails generation | yes |
| `RECORDBUF_USAGE_BOTH` | yes | yes |

!!! warning "A REST API without a `service` has to declare its requests"
    A message that nothing marks as an input has only the output definition, which has no constraints and is too
    strict for a request.

An input reaches every message in its fields, map values and oneof members, and the [views](#views) it flattens. An enum has one definition for both directions. Two definitions of one name, such as a message `PetInput` beside the input of `Pet`, fail generation.

## Version

`jsonschema_version` selects the JSON Schema spec version. It defaults to `latest`, which is the newest version recordbuf supports, so upgrading recordbuf can change what is emitted. Pin the value to keep the dialect fixed. An unsupported value fails generation and lists the supported ones.

| Value | Dialect |
|---|---|
| `2020-12` | JSON Schema 2020-12 |
| `latest` | The newest supported version (currently `2020-12`) |

The emitted `$schema` names the version used.

## Output

`pet.proto` gives `jsonschema/<java package path>/pet.schema.json`, under the plugin's output directory. Each definition is a named entry under `$defs`, named by its proto path inside the file (`Pet`, `Order.Line`, `Order.LineInput`). A message in another file is a relative `$ref` to that file's schema, so the referenced file must have the bridge on too, or generation fails.

**Messages from another build.** A run cannot see which inputs another run wrote. When an input reaches a message of a file that is only imported, it refers to that file's schema if the message declares `INPUT` or `BOTH`. Otherwise the input definition is written into the document that needs it.

With the [Gradle plugin](../setup/gradle.md) the files are in the generated resources (`build/generated/resources/recordbuf/<sourceSet>`) and so on the classpath and in the jar, with no copy step. Other builds copy them into classpath resources. Two enabled files that would write the same path (the same file name in the same Java package) fail generation.

## What the schema says

| Proto | Output | Input, where it differs |
|---|---|---|
| `string` | `string` | |
| `bool` | `boolean` | |
| `bytes` | `string`, base64 | |
| `int32` family | `integer`, within the signed 32-bit range (unsigned types render as their signed bit pattern) | |
| `int64` family | `integer` | |
| `float`, `double` | a number, or one of `"NaN"`, `"Infinity"`, `"-Infinity"` | |
| enum | a string, one of the constant names, aliases included | |
| `repeated` | `array` | |
| `map<K, V>` | `object` whose values follow `V`; a `Timestamp` or `Duration` is always a string | a `Timestamp` or `Duration` is a string or a number |
| `Timestamp`, `Duration` | an ISO-8601 string | also a whole number of seconds, or a `{seconds, nanos}` object |
| the same with [`jackson_format`](options.md) `canonical` | a `{seconds, nanos}` object, with `seconds` as a string | also a string or a whole number |
| `FieldMask` | an array of paths | |
| `Empty` | `object` | |
| `Struct`, `ListValue`, `Value` | `object`, `array`, and any JSON | |
| `Any` | `object` with a `typeUrl` and a `value` | any JSON |
| `Int64Value`, `UInt64Value` | `integer` | also a string of digits |
| other wrappers | the wrapped scalar | |

- **Always written.** A record writes plain scalars, enums, lists, maps and `not_null` fields every time. It leaves out an unset message, `optional` field, wrapper or `java_type` field.
- **Open objects.** Objects allow additional properties, because records retain unknown JSON properties and write them back.
- **Oneofs** are flat: a property per member, and a discriminator property that names the set member.
    - In an output they are a `oneOf`, with one alternative per member and one with nothing set. Each requires the discriminator and its member, so a code generator can make a union of them.
    - In an input the discriminator may be left out. At most one member may be present, and a discriminator that names a member needs that member.

An app can write JSON that differs from the output definition: a mapper that [keeps unknown enum values](../features/evolution.md#passing-them-on-in-json) can write a name or number the schema does not list, a `JsonFieldMaskFilter` leaves properties out, and `micronaut_serde` replaces the serializers. A read also accepts an enum's number, and `null` for a plain scalar, enum or list, which the input definition does not say.

`json_name` renames a property. A oneof's discriminator is `json_oneof` when set, else the oneof's name.

`deprecated = true` on a field, message or enum is `"deprecated": true`. One on an enum value is left out: the values are
a plain list of names. Deprecating a flattened view does not deprecate its fields: mark those.

A default that an editions schema [declares](proto-syntax.md#declared-defaults) is the property's
`default` in an input, in the form the JSON has. An output leaves it out: there it would describe a property that is
absent.

## Constraints

`recordbuf.constraints` carries over into input definitions where JSON Schema can express it:

| Constraint | Keyword |
|---|---|
| `size` on a string | `minLength`, `maxLength` |
| `size` on a repeated field | `minItems`, `maxItems` |
| `size` on a map | `minProperties`, `maxProperties` |
| `min`, `max` | `minimum`, `maximum` |
| `positive` | `exclusiveMinimum: 0` |
| `email` | `format: "email"` |
| `not_blank` | `minLength: 1` and a pattern needing a non-whitespace character |
| `not_empty` | `minLength`, `minItems` or `minProperties` of 1 |
| `pattern` | `pattern`, wrapped as `^(?:...)$` because `@Pattern` matches the whole value |
| `not_null` | the property is `required` and not `null` |
| `items`, `values` | the same keywords in `items` or `additionalProperties` |
| `keys` on a `string` key | the same keywords in `propertyNames` |

A [format field](options.md#format-fields) is a string in the JSON, and for the JDK types recordbuf
knows it adds the keyword that describes that string:

| Type | Keyword |
|---|---|
| `UUID`, `URI` | `format: "uuid"`, `format: "uri"` |
| `LocalDate` | `format: "date"` |
| `Instant`, `OffsetDateTime` | `format: "date-time"` |
| `Pattern` | `format: "regex"` |
| `BigInteger`, `BigDecimal` | a digits `pattern` |
| `DayOfWeek`, `Month` | an `enum` of the constant names |

`Duration` and `Period` print signs and fractions that JSON Schema's `duration` format lacks,
`LocalTime` and `LocalDateTime` have no offset, and `ZonedDateTime` prints a bracketed zone id, so
those formats would be wrong for them. They, other types and your own
types stay a plain `string`.

These are left out, with no warning, and the record's Jakarta validation stays the authority for them:

- `past` and `future`, which depend on the clock.
- `keys` on an integer key: a JSON property name is a string.
- `pattern` with flags, or a pattern using Java regex syntax that ECMA-262 lacks (inline flags, possessive quantifiers, `\p{...}` classes, `\A`, `\Z`, `\Q...\E`, atomic groups, class intersection).
- `valid`, which has no keyword of its own. The nested type's own constraints still apply through its `$ref`.

An input definition can therefore accept a payload that record validation rejects. Two smaller differences: `size` counts code points where Jakarta counts UTF-16 units, and `format: "email"` does not accept the empty string that `@Email` allows.

```mermaid
{{ flow_style }}
flowchart TB
  proto(["pet.proto<br/>(recordbuf.json_schema, constraints)"]) -->|"generator, jsonschema on"| schema["pet.schema.json<br/>($defs per message and enum)"]
  schema --> codegen["Client codegen"]
  schema --> validator["Preflight validation"]
  proto -->|"generator"| record["Pet record<br/>(Jackson surface)"]
  record -->|"JSON it writes: Pet"| schema
  record -->|"JSON it reads: PetInput"| schema

  class proto hub
  class schema json
  class record java
  class codegen,validator plain
{{ flow_classes }}
```

## Views

A composite (a message that flattens [views](options.md#views)) has flat Jackson JSON, and its definition describes that flat object. A flattened view is never a property of its own:

- A required view (flattened without `nullable`) joins the composite's `allOf` as a `$ref` to the view's own definition of the same direction, so the view's properties and its rules apply to the composite's object. A client generator that turns `allOf` into an intersection builds the composite's type from the view types. A view in another file is referenced like any other message there, so that file needs the bridge too. When the view's usage leaves it without a definition in that direction, its properties are inlined.
- A nullable view's properties are inlined into the composite's `properties`, and none of them is `required`, because an absent view writes none of them. Its oneofs keep their discriminator and rules.
- **Breaking.** Flattening an existing field changes its schema to the flat shape; see [Flattening a field](options.md#flattening-a-field).

From the fixtures' `view.proto`, where `Item` flattens a required `ItemId` and `ItemData`, a nullable `ItemMetadata` (`addedAt`, `revision`) and has a `note` of its own (abridged):

```json
"Item": {
  "type": "object",
  "properties": {
    "addedAt": {"type": "string", "format": "date-time"},
    "revision": {"type": "integer"},
    "note": {"type": "string"}
  },
  "required": ["note"],
  "allOf": [{"$ref": "#/$defs/ItemId"}, {"$ref": "#/$defs/ItemData"}]
}
```

The schema stays open, as everywhere, so the view definitions allow the composite's other properties.

## TypeScript types

Generate types with the tools your front end already uses. The two kinds of API need different ones.

**REST.** [`openapi-typescript`](https://openapi-ts.dev) reads the [OpenAPI document](../features/json.md#publishing-the-shape-json-schema-and-openapi) of your app:

```bash
npx openapi-typescript http://localhost:8080/v3/api-docs --default-non-nullable=false -o src/api.ts
```

The flag matters when the schema has declared defaults: without it, the tool makes every such property required in a request.

```ts
import type { components } from "./api";

type Pet = components["schemas"]["Pet"];
type PetDataInput = components["schemas"]["PetDataInput"];

function describe(pet: Pet): string {
  switch (pet.kind) {
    case "dog": return `${pet.name}, a ${pet.dog.breed}`; // pet.dog is there, and pet.cat is an error
    case "cat": return pet.cat.indoor ? "indoor cat" : "cat";
    case "bird": return pet.bird.species;
    case undefined: return pet.name;
  }
}

const request: PetDataInput = { name: "Rex" }; // priceCents may be left out
const cents = (pet: Pet): number => pet.priceCents; // and is always in a response
const copy = (pet: Pet): PetDataInput => pet; // what a record writes, it also reads
```

**GraphQL.** Use [GraphQL Code Generator](https://the-guild.dev/graphql/codegen), which makes the types of each query from the fields it asks for. Give it the generated `.graphqls` files with your own, the shared `scalars.graphqls` from `recordbuf-graphql`, and a type for each scalar, or they are `unknown`:

```ts title="codegen.ts"
config: {
  scalars: {
    Long: "number",
    JSON: "unknown",
    DateTime: "string", Date: "string", LocalTime: "string", LocalDateTime: "string", Duration: "string",
    DecimalString: "string", IntegerString: "string", Bytes: "string",
  },
}
```

Checked with `openapi-typescript` 7.13, `@graphql-codegen/cli` 8.0 and TypeScript 5.9.

- **Do not mix the two.** A `Pet` from REST and one from GraphQL differ: GraphQL nests a oneof's member under one field, has a map as a list of entries, and sends `null` for an unset field.
- **Large 64-bit numbers lose digits.** recordbuf writes `int64` as a JSON number, and JavaScript is exact only up to 2^53. Use a `string` field for an id that can be larger.
