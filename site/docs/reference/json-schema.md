---
icon: simple/json
---
#:simple-json: JSON Schema bridge

The JSON Schema bridge is opt-in. For each proto file it writes one JSON Schema document that describes the JSON the file's records read and write through the [Jackson surface](bindings.md). Clients can generate models from it or use it to check a payload before sending it. It can also supply the schemas of an [OpenAPI 3.1 document](../features/json.md#publishing-the-shape-json-schema-and-openapi).

Turn it on for every file with the plugin parameter `jsonschema=on`, or for one file with `option (recordbuf.json_schema) = true;`. The file option wins over the parameter, so `option (recordbuf.json_schema) = false;` opts one file out. The schema describes the Jackson JSON, so a file with the bridge on and `recordbuf.jackson = false` fails generation, and the error names both options. It adds no Java and no dependency: the schema is the whole output.

## Version

`jsonschema_version` selects the JSON Schema spec version. It defaults to `latest`, which is the newest version recordbuf supports, so upgrading recordbuf can change what is emitted. Pin the value to keep the dialect fixed. An unsupported value fails generation and lists the supported ones.

| Value | Dialect |
|---|---|
| `2020-12` | JSON Schema 2020-12 |
| `latest` | The newest supported version (currently `2020-12`) |

The emitted `$schema` names the version used.

## Output

`pet.proto` gives `jsonschema/<java package path>/pet.schema.json`, under the plugin's output directory. Each message and enum is a named entry under `$defs`, named by its proto path inside the file (`Pet`, `Order.Line`). A message in another file is a relative `$ref` to that file's schema, so the referenced file must have the bridge on too, or generation fails.

With the [Gradle plugin](../setup/gradle.md) the files are in the generated resources (`build/generated/resources/recordbuf/<sourceSet>`) and so on the classpath and in the jar, with no copy step. Other builds copy them into classpath resources. Two enabled files that would write the same path (the same file name in the same Java package) fail generation.

## What the schema says

The schema is lenient. It accepts every payload the records can read:

- Objects allow additional properties, because records retain unknown JSON properties.
- A property is `required` only where a constraint demands a value: `not_null`, `not_blank` or `not_empty`.
- A field that tracks presence (a message, an `optional` scalar, a oneof member) also accepts `null`, which Jackson reads as unset.
- Where Jackson reads more than one form of a value, each form is allowed.

| Proto | Schema |
|---|---|
| `string` | `string` |
| `bool` | `boolean` |
| `bytes` | `string`, base64 |
| `int32` family | `integer`, within the signed 32-bit range (unsigned types render as their signed bit pattern) |
| `int64` family | `integer` |
| `float`, `double` | a number, or one of `"NaN"`, `"Infinity"`, `"-Infinity"` |
| enum | a string, one of the constant names |
| `repeated` | `array` |
| `map<K, V>` | `object` whose values follow `V` |
| `Timestamp` | an ISO-8601 string, `format: "date-time"` |
| `Duration` | an ISO-8601 string such as `PT1.5S`, with a `pattern`: JSON Schema's `duration` format has no fractions or signs |
| `FieldMask` | an array of paths, or one path as a string |
| `Empty` | `object` |
| `Struct`, `ListValue`, `Value`, `Any` | `object`, `array`, and any JSON |
| wrappers | the wrapped scalar |
| oneof | flat member properties and a discriminator property naming the set member |

`json_name` renames a property. A oneof's discriminator is `json_oneof` when set, else the oneof's name. At most one member of a oneof may be present, and a discriminator that names a member needs that member.

`deprecated = true` on a field, message or enum is `"deprecated": true`. One on an enum value is left out: the values are
a plain list of names. Deprecating a flattened view does not deprecate its fields: mark those.

A default that an editions schema [declares](proto-syntax.md#declared-defaults) is the property's
`default`, in the form the JSON has.

## Constraints

`recordbuf.constraints` carries over where JSON Schema can express it:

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
| `Duration`, `Period` | `format: "duration"` |
| `Pattern` | `format: "regex"` |
| `BigInteger`, `BigDecimal` | a digits `pattern` |
| `DayOfWeek`, `Month` | an `enum` of the constant names |

`LocalTime` and `LocalDateTime` have no offset, and `ZonedDateTime` prints a bracketed zone id, so
JSON Schema's `time` and `date-time` formats would be wrong for them. They, other types and your own
types stay a plain `string`.

These are left out, with no warning, and the record's Jakarta validation stays the authority for them:

- `past` and `future`, which depend on the clock.
- `keys` on an integer key: a JSON property name is a string.
- `pattern` with flags, or a pattern using Java regex syntax that ECMA-262 lacks (inline flags, possessive quantifiers, `\p{...}` classes, `\A`, `\Z`, `\Q...\E`, atomic groups, class intersection).
- `valid`, which has no keyword of its own. The nested type's own constraints still apply through its `$ref`.

A schema can therefore accept a payload that record validation rejects. Two smaller differences: `size` counts code points where Jakarta counts UTF-16 units, and `format: "email"` does not accept the empty string that `@Email` allows.

```mermaid
{{ flow_style }}
flowchart TB
  proto(["pet.proto<br/>(recordbuf.json_schema, constraints)"]) -->|"generator, jsonschema on"| schema["pet.schema.json<br/>($defs per message and enum)"]
  schema --> codegen["Client codegen"]
  schema --> validator["Preflight validation"]
  proto -->|"generator"| record["Pet record<br/>(Jackson surface)"]
  record -->|"JSON it reads and writes"| schema

  class proto hub
  class schema json
  class record java
  class codegen,validator plain
{{ flow_classes }}
```

## Views

A composite (a message that flattens [views](options.md#views)) has flat Jackson JSON, and its definition describes that flat object. A flattened view is never a property of its own:

- A required view (flattened without `nullable`) joins the composite's `allOf` as a `$ref` to the view's own definition, so the view's properties and its rules apply to the composite's object. A client generator that turns `allOf` into an intersection builds the composite's type from the view types. A view in another file is referenced like any other message there, so that file needs the bridge too.
- A nullable view's properties are inlined into the composite's `properties`, and none of them is `required`, because an absent view writes none of them. Its oneofs keep their discriminator and rules.
- **Breaking.** Flattening an existing field changes its schema to the flat shape; see [Flattening a field](options.md#flattening-a-field).

From the fixtures' `view.proto`, where `Item` flattens a required `ItemId` and `ItemData`, a nullable `ItemMetadata` (`addedAt`, `revision`) and has a `note` of its own (abridged):

```json
"Item": {
  "type": "object",
  "properties": {
    "addedAt": {"anyOf": [{"type": "string", "format": "date-time"}, {"type": "number"}, {"type": "null"}]},
    "revision": {"type": "integer"},
    "note": {"type": "string"}
  },
  "allOf": [{"$ref": "#/$defs/ItemId"}, {"$ref": "#/$defs/ItemData"}]
}
```

The schema stays open, as everywhere, so the view definitions allow the composite's other properties.
