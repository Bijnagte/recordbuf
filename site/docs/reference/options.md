---
icon: material/cog
---
#:material-cog: Options (`recordbuf_options.proto`)

Import `recordbuf_options.proto` to use these. The [`recordbuf-options`](../modules/index.md#recordbuf-options) jar ships it, and [build setup](../setup/index.md) shows how to put it on protoc's include path.
Inside a `recordbuf.*` package, reference them with a leading dot, e.g. `(.recordbuf.java_interface)`.

## All options

**Turning output on and off**

| Option | Scope | Effect |
|---|---|---|
| `jackson = true\|false` | file | Switches the Jackson JSON surface for the file (default: the `jackson` plugin parameter, else **on**). `false` opts out, and `json_name`, `json_alias`, `json_omit_default`, `json_oneof` and `json_oneof_style` then have no effect in the file |
| `avro = RECORDBUF_AVRO_ON\|OFF\|NONE` | file | Per-file Avro override (`NONE` falls through to the plugin parameter) |
| `avro_logical_types = true\|false` | file | Switches Avro logical types for the file's [format fields](#format-fields) (default: the `avro_logical_types` plugin parameter, else **on**). `false` opts out. See [Avro logical types](#avro-logical-types) |
| `graphql = true\|false` | file | Opts the file into the GraphQL bridge (default: the `graphql` plugin parameter, else **off**). Needs the Jackson surface. See [GraphQL bridge](graphql.md) |
| `grpc = true\|false` | file | Generates gRPC stubs for the file's services (default: the `grpc` plugin parameter, else **on**). `false` opts out. See [gRPC stubs](grpc.md) |
| `json_schema = true\|false` | file | Opts the file into the JSON Schema bridge (default: the `jsonschema` plugin parameter, else **off**). Needs the Jackson surface. See [JSON Schema bridge](json-schema.md) |

**Java types**

| Option | Scope | Effect |
|---|---|---|
| `java_interface` (repeated) | message | Adds `implements <fqn>` to the record |
| `java_enum_interface` (repeated) | enum | Adds `implements <fqn>` to the enum |
| `java_type = "<FQCN>"` | field | The record component becomes that Java type instead of `String` (a `string` field only). Wire, JSON and Avro stay string; conversion resolves through the format registry. See [Format fields](#format-fields) |
| `key_java_type = "<FQCN>"` / `value_java_type = "<FQCN>"` | field (map) | The map's keys / values become that Java type instead of `String` (a `string` key / value only; set either or both). Same string-on-every-surface rule and registry as `java_type`. See [Format fields](#format-fields) |

**JSON**

| Option | Scope | Effect |
|---|---|---|
| `json_name = "<name>"` | field | Renames the field's JSON property on a jackson-enabled file; the previous proto3 camelCase name stays readable as a `@JsonAlias` |
| `json_alias = "<name>"` (repeated) | field | Another name the property is read by; it is written under its own. On a oneof member, the discriminator may have the name too. See [Fitting an existing API](../features/json.md#fitting-an-existing-api) |
| `json_omit_default = true` | field | Leaves the property out when the field has its default: zero, `false`, empty, or the enum's zero constant. Not for a field that has presence or is `not_null` |
| `json_oneof = "<name>"` | oneof | Renames the oneof discriminator property (default `<oneofName>`). On a GraphQL file it also names the oneof's union field and its input field |
| `json_oneof_style = RECORDBUF_JSON_ONEOF_STYLE_INLINE` | oneof | Puts the fields of a message member beside the discriminator, not under a property of the member. A scalar, enum or well-known-type member keeps its property. See [Inline oneof members](../features/json.md#inline-oneof-members) |

**Validation and views**

| Option | Scope | Effect |
|---|---|---|
| `constraints = {...}` | field | Jakarta Bean Validation constraints: the record component carries the matching `jakarta.validation` annotations, and `not_null` is enforced at construction and decode. See [Validation](#validation) |
| `view = {}` / `view = {name: "<Interface>"}` | message | Declares the message a [view](#views): other messages can flatten it, and it gets a generated view interface (`<Message>View` by default, or `name`) |
| `flatten = {}` | field | Flattens a singular view-typed field into its message (a composite). The view is required unless `{nullable: true}`. See [Views](#views) |
| `view_naming = {prefix, suffix}` | file | The file's rule for naming the view interfaces it declares: `<prefix><Message><suffix>`. See [Naming the view interface](#naming-the-view-interface) |
| `sealed = {oneof: "<name>"}` | message | Makes the message a [sealed interface](../features/sealed.md) with a record for each member of the oneof, `<Member><Message>`, and `Other<Message>`. `other_name` and `variant: {member, name}` set other names. The oneof can be that of a view the message requires, when the view is sealed by it too |

**Requests and responses**

| Option | Scope | Effect |
|---|---|---|
| `usage = RECORDBUF_USAGE_DEFAULT\|OUTPUT\|INPUT\|BOTH` | message | Says whether clients send the message, receive it, or both, which decides its GraphQL types and its JSON Schema definitions. Default: an output, and an input too when an input reaches it. `INPUT` makes it an input only, `BOTH` makes it both, and `OUTPUT` forbids input use. See [GraphQL](graphql.md#input-types) and [JSON Schema](json-schema.md#output-and-input) |

**GraphQL**

| Option | Scope | Effect |
|---|---|---|
| `ref = {type, edge, key}` | field (id) | Adds an edge field to another message, next to the id field. The id field is a scalar id, or an [id view](graphql.md#id-views) field, singular or repeated. See [GraphQL bridge](graphql.md) |
| `entity = {key, resolvable}` | message | Makes the message a Federation v2 entity keyed on `key`, a scalar field or a `not_null` flattened [id view](graphql.md#id-views) field; `resolvable: false` marks a stub for an entity owned by another subgraph. See [GraphQL bridge](graphql.md) |

**Your own annotations**

| Option | Scope | Effect |
|---|---|---|
| `java_annotation = {type: "<FQCN>", element {...}}` (repeated) | message | Adds a Java annotation to the message's record. See [Adding your own annotations](#adding-your-own-annotations) |
| `field_java_annotation = {type: "<FQCN>", element {...}}` (repeated) | field | Adds a Java annotation to the field's record component (not on a oneof member). On a view's field it also goes on the view interface method and every composite's flat accessor of it |
| `oneof_java_annotation = {type: "<FQCN>", element {...}}` (repeated) | oneof | Adds a Java annotation to the oneof's sealed interface |
| `carrier_java_annotation = {type: "<FQCN>", element {...}}` (repeated) | file | Adds a Java annotation to every synthetic carrier component of every record in the file: the oneof holders, `jsonExtras` and `unknownFields` |

## Implementing your interfaces

```proto
message Sample {
  int32 id = 1;
  option (recordbuf.java_interface) = "com.example.ComparableThing";
}
enum Color {
  option (recordbuf.java_enum_interface) = "com.example.Named";
  UNKNOWN = 0;
}
```

recordbuf writes only the `implements` clause, using the fully-qualified name as plain text in
declaration order. It never loads or checks your interface, so `javac` decides whether the type
satisfies it, just as if you had written the clause by hand. Marker interfaces need nothing else.
Types without the option generate unchanged. The options live in recordbuf's own `recordbuf` package,
not in protobuf's `google.protobuf`: that namespace belongs to the protobuf project, and an option there
would read as a protobuf feature.

## Views

A *view* is a message that other messages flatten, and a *composite* is a message that flattens one
or more view-typed fields. The composite's record holds each view as one component, exposes the
view's fields as its own accessors, and implements the view's generated interface.
[Views and composition](../features/views.md) walks through the pet store's `Pet` with its generated
code; this section is the exact rules, and [Generated output](generated-output.md#views) the generated
shape.

### Declaring a view

- `option (recordbuf.view) = {};` declares a view. `option (recordbuf.view) = {name: "Identified"};`
  also names its interface.
- A message that is flattened somewhere in the run but not declared is a view too, but only when its
  own file is generated in the same run. Which files share a run then decides whether the message is a
  view, so declare every view you share between builds.
- A view generated by another module, whose file this run only imports, must be declared. Flattening
  an undeclared message from such a file fails generation and asks for the declaration.
- A view may flatten other views. A composite then exposes every field of the whole tree, and a view's
  interface extends the interfaces of the views it requires (flattens without `nullable`).
- A view may hold oneofs. They flatten like fields: the composite gets the oneof's sealed accessor.

### Flattening a field

| | `[(recordbuf.flatten) = {}]` | `[(recordbuf.flatten) = {nullable: true}]` |
|---|---|---|
| The view | required, as if it had `not_null`. Its component carries `@NotNull` and is never null | optional: null exactly when it is absent on the wire |
| An absent view | a violation on decode and at construction | the flat accessors return null |
| A present but empty view | kept | kept, and re-encodes as present |
| The composite | implements the view's interface | does not implement it |

How flat JSON reads an absent view is in [Generated output](generated-output.md#views). Combining `nullable` with
`not_null` fails generation.

- `flatten` goes on a singular message field whose type is a view. A repeated,
  map or oneof-member field, and a scalar, enum or well-known-type field, fails generation.
- A composite implements a view's interface only when every flattened field on the path to it is
  required: a view that a nullable view requires is nullable in the composite too.
- A composite may mix flattened views with fields of its own.
- **Breaking.** Flattening an existing field keeps its protobuf wire, proto3 JSON and Avro shape,
  but changes its Jackson JSON, JSON Schema and GraphQL to the flat shape. A required flattened
  view also rejects a message that leaves it out, which an unflattened field accepted: use
  `{nullable: true}` where producers may omit it. Jackson input in the old nested shape is ignored,
  not rejected: a nullable view reads back null (a required one empty).

### Naming the view interface

The interface is named `<prefix><Message><suffix>`, and the first of these that is set wins:

1. The view's own `name`, which sets the whole name.
2. The file's `option (recordbuf.view_naming) = {prefix: "I", suffix: ""};`. The prefix and the
   suffix are resolved separately, and a member set to `""` counts as set.
3. The [plugin parameters](plugin-parameters.md) `view_prefix` and `view_suffix`, resolved the same way.
4. No prefix and the suffix `View`.

A view from another module is named by the same rules in this run: its file's `view_naming` and this
run's plugin parameters. When the module that generated it used other parameters, the two names
disagree, so give a view that other builds flatten an explicit `name`.

### What fails generation

The view rules are checked for the whole run at once, and one error lists every conflict:

- flattening a message that is not a view;
- a view interface name that is not a Java identifier, or that is already a type: another message,
  an enclosing record, a type nested in the view, a oneof interface beside it, or another view's
  interface;
- a flatten cycle, or a composite that reaches the same view through two flattened paths;
- a composite that requires a view nested inside its own record, directly or through the `not_null`
  views of its views. The record would implement an interface nested in itself, which Java rejects as
  cyclic inheritance. Move the view out of the message, or drop `not_null`;
- a composite that would get the same accessor, or the same JSON and GraphQL name, twice: two view
  fields, a view field and a field of its own, or either of those and a view field's own accessor,
  a `to<View>()` method, `toKey()` or the carriers `unknownFields` and `jsonExtras`.

### Where views nest and where they flatten

Protobuf, proto3 JSON and Avro keep each view a nested message. The Java record, Jackson JSON, JSON
Schema and GraphQL have the view's fields as the composite's own.
[Views and composition](../features/views.md#one-shape-per-surface) shows both shapes of one pet.

So a composite's protobuf bytes are the same as protobuf-java's, and its Jackson JSON and its proto3
JSON have different shapes. Unknown data round-trips within the format it arrived in, as everywhere
in recordbuf: each view keeps its own unknown fields on the wire, in proto3 JSON and in Avro, and on
the flat Jackson JSON the composite alone keeps the unknown properties. See
[JSON Schema](json-schema.md#views) and [GraphQL](graphql.md#views) for those surfaces.

## Adding your own annotations

A framework that reads annotations off the generated records, such as a GraphQL library that builds
its schema from the record, can be configured from the `.proto` without changing a message's shape.
Each value is a `recordbuf.JavaAnnotation`, written in proto text format like `(recordbuf.constraints)`:
the annotation's fully-qualified `type` and its elements, each with a typed value. A type name is the
canonical name, so a nested type is written `Outer.Inner`, never `Outer$Inner`.

```proto
option (recordbuf.carrier_java_annotation) = {type: "org.eclipse.microprofile.graphql.Ignore"};

message Pet {
  option (recordbuf.java_annotation) = {type: "org.eclipse.microprofile.graphql.Type"};
  option (recordbuf.java_annotation) = {
    type: "io.smallrye.graphql.api.federation.Key"
    element {
      name: "fields"
      annotation {type: "io.smallrye.graphql.api.federation.FieldSet" element {string: "id"}}
    }
  };

  string id = 1 [(recordbuf.field_java_annotation) = {type: "org.eclipse.microprofile.graphql.Id"}];

  oneof kind {
    option (recordbuf.oneof_java_annotation) = {type: "io.smallrye.graphql.api.Union"};
    string dog = 2;
    int32 cat = 3;
  }
}
```

The generated record has them beside recordbuf's own annotations, which are left out here:

```java
@Type
@Key(fields = @FieldSet("id"))
public record Pet(
    @Id String id,
    @Ignore Kind kind,
    @Ignore Map<String, JsonNode> jsonExtras,
    @Ignore UnknownFields unknownFields) {

  @Union
  public sealed interface Kind permits Kind.DogValue, Kind.CatValue { ... }
}
```

An `element` without a `name` is the `value` element, and it is written without its name when it is
the only element (`@FieldSet("id")`). Each element sets exactly one value, and the value names its
Java kind. Only validated names (type names, element names and enum constants) are copied from the
`.proto`; every literal is written by recordbuf:

| Value | Example | Generated Java |
|---|---|---|
| `string` | `string: "say \"hi\""` | `"say \"hi\""`, escaped by recordbuf; an invisible format character such as a bidirectional control is written as a unicode escape |
| `bool` | `bool: true` | `true` |
| `int` | `int: 42` | `42`; also for a `byte` or `short` element |
| `long` | `long: 9000000000` | `9000000000L` |
| `float` | `float: 0.5` | `0.5f` |
| `double` | `double: 0.00001` | `1.0E-5` |
| `char` | `char: ";"` | `';'`; exactly one UTF-16 code unit |
| `class` | `class: "java.util.UUID"` | `UUID.class` |
| `enum` | `enum {type: "com.fasterxml.jackson.annotation.JsonFormat.Shape" constant: "STRING"}` | `Shape.STRING` |
| `annotation` | `annotation {type: "com.example.Inner" element {string: "x"}}` | `@Inner("x")` |
| `array` | `array {value {string: "a"} value {string: "b"}}`, `array {}` | `{"a", "b"}`, `{}` |

- **The kind must match the element's type.** recordbuf cannot see the annotation's declaration, so it
  cannot convert a value: a `float` element needs `float: 0.5`, not `double: 0.5`, and a `long` element
  holding a value beyond the `int` range needs `long`. A `byte` or `short` element takes `int`, which
  Java narrows when the value fits.
- **Literals only.** A reference to a constant (`Integer.MAX_VALUE`, a `static final` of your own) and a
  constant expression (`60 * 60`) cannot be written. A class literal names a class, interface, enum or
  annotation type: primitive and array class literals (`int.class`, `String[].class`) are not supported.
- **Arrays.** Array items have no `name`, all items of an array are of one kind, and an array cannot
  hold an array. A one-item array is still written with braces.
- **Placement:**

    | Option | Goes on |
    |---|---|
    | `java_annotation` | the message's own record, not its map-entry or oneof value records |
    | `oneof_java_annotation` | the oneof's sealed interface (`Pet.Kind`) |
    | `field_java_annotation` | the field's record component, which Java also copies to the accessor, field and canonical-constructor parameter where the annotation's `@Target` allows. A oneof member cannot take it: annotate the oneof instead |
    | `field_java_annotation` on a field of a [view](#views) | also the view interface's method and the flat accessor of every composite that flattens the view, so the annotation's `@Target` must allow `METHOD` |
    | `carrier_java_annotation` | the oneof holder component (`kind`, named `kind$` in Jackson), `jsonExtras` and `unknownFields`, in every record of the file |

- **Why carriers need their own option.** They are not proto fields, so a framework that builds a schema from
  the canonical constructor has to be told to skip them, and `@JsonIgnore` cannot target a parameter. A
  framework that instead reads a public `@JsonCreator` (SmallRye GraphQL does, for an input type) finds the
  record's `fromJson`, which has no carrier parameter: its parameters are the proto fields, each oneof's
  discriminator and one parameter per oneof member.
- **Order.** Your annotations come after the ones recordbuf writes itself, in the order you declare
  them, and their elements keep the order you give. The Javadoc stays first.
- **Imports.** Every type the annotation names is imported: the annotation type, nested annotation types,
  class literals and enum types. A type is written fully qualified instead when its import would change what a
  simple name means in the generated file:
    - another type the file uses has the same simple name (then both are written fully qualified);
    - the file declares a type with that simple name, such as the record itself, a nested message or enum, a
      oneof's sealed interface or the record's `Builder`;
    - it is the simple name of a `java.lang` type, such as `String` or `Override`.

### What an annotation value must be

Generation fails for these. The error names the option, where it is set, which of the option's values it is
(`value 2 (com.example.Key)`) and the part of the value at fault:

| Part | Fails when it |
|---|---|
| type name | is missing, is not a canonical fully-qualified Java name, holds a `$` or a reserved word, or ends in a name a type cannot have (`var`, `record`, `yield`, `sealed`, `permits`) |
| element name, enum constant | is not a Java identifier |
| any name | holds a character Java ignores in identifiers, such as a zero-width space |
| element | sets no value, or shares its name with another element of the annotation (an unnamed element is `value`) |
| `array` | has an item with a name, holds an array, or has items of different kinds |
| `char` | is not exactly one UTF-16 code unit |
| `float`, `double` | is NaN or infinite |
| `enum` | lacks its type or constant |

recordbuf does not check that the annotation exists, that its elements and their types match, or that its
target allows the declaration: `javac` does.

## Format fields

A `string` field tagged with `recordbuf.java_type` keeps its string wire/JSON/Avro shape while its
record component becomes the Java type the option names — `java.util.UUID`, `java.net.URI`, or
any type a format provider on the runtime classpath can parse:

```proto
message Pet {
  optional string id = 1 [(recordbuf.java_type) = "java.util.UUID"];
}
```

```
Pet.builder().id(UUID.randomUUID()).build();   // the component is a UUID
```

- **Every surface carries the string.** The binary wire, proto3 JSON, Jackson and Avro all encode
  the field's string form; only the record's component is typed. An absent field is `null`;
  a present-but-unparseable string fails loud on the way in (the format's `parse` throws).
- **The conversion resolves through** `bijnagte.recordbuf.runtime.format.FormatRegistry` — the
  generated code references the format's class directly and asks the registry for its `Format<T>`.
  `recordbuf-runtime` ships `UUID` and `URI` formats and seeds the registry from
  `java.util.ServiceLoader`.

### Your own format

A custom format is one class implementing `Format<T>` — `type()`, `format(T)`, `parse(String)`
(plus an optional constant `wireBytes` override for fixed-size forms):

```java
public final class UlidFormat implements Format<Ulid> {
  @Override public Class<Ulid> type() { return Ulid.class; }
  @Override public String format(Ulid value) { return value.toString(); }
  @Override public Ulid parse(String text) { return Ulid.parse(text); }
  @Override public int wireBytes(Ulid value) { return 26; }   // fixed-size text form
}
```

Provide it either way:

- **Explicit:** `FormatRegistry.register(Ulid.class, new UlidFormat());` before the generated code
  runs.
- **Discovery:** put the implementation on the classpath as a `ServiceLoader` provider —
  `META-INF/services/bijnagte.recordbuf.runtime.format.Format` listing the class (or
  `provides`/`uses` in a `module-info` for modular deployments). The registry picks it up at
  startup and keys it by `type()`, so no registration call is needed.

A type with no resolvable format fails loud when the generated code first asks the registry —
generation itself succeeds, so a forgotten provider is a runtime error, not a codegen error.

### Built-in types

These JDK types work with no registration, and every `enum` does too. The
string is what travels on the wire, in JSON and in Avro:

| Java type | String form | Notes |
|---|---|---|
| `UUID`, `URI` | canonical text | |
| `BigDecimal` | `1.50`, `1E+3` | Scale round-trips. ASCII digits only; no `+`, `NaN` or `.5` |
| `BigInteger` | `-12345` | ASCII digits and an optional `-` |
| `Locale` | BCP 47 tag, `nl-NL` | `nl_NL` is rejected; `und` is the root locale |
| `Currency` | ISO 4217 code, `EUR` | Upper case only |
| `Charset` | canonical name, `UTF-8` | Aliases such as `utf8` parse and render as the canonical name |
| `Pattern` | the regular expression | Flags are not carried. The expression may not be empty. See the limits below |
| `ZoneId`, `ZoneOffset` | `Europe/Amsterdam`, `+05:30` | Prefer `ZoneId` |
| `TimeZone` | zone id | Parsed through `ZoneId`, so an unknown id fails instead of becoming GMT, and legacy short ids come back normalized |
| `LocalDate` | `2020-02-29` | |
| `LocalTime`, `LocalDateTime`, `OffsetDateTime`, `ZonedDateTime`, `Instant` | ISO-8601, `10:15:00` | Always printed with seconds; `10:15` still parses |
| `Duration`, `Period`, `Year`, `YearMonth`, `MonthDay` | ISO-8601, `PT1H30M`, `--12-03` | |
| any `enum`, such as `DayOfWeek` or `Month` | the constant name, `MONDAY` | Exact and case-sensitive |

Parsing is strict: malformed input fails the decode and never turns into a default (the root locale,
GMT, zero), and the empty string is a present, unparseable value for every type.
`BigDecimal`, `BigInteger` and `Pattern` reject input longer than 4096 characters, and a regular
expression nested too deeply to compile fails as a parse error. A decoded `Pattern` is still your
regex to run, so treat it like any other untrusted expression.

Not built in: `InetAddress` (parsing a host name does a DNS lookup), `URL` (`equals` does network
resolution), `Path` and `File` (platform-dependent), and the legacy `Date`, `Calendar` and
`java.sql` types (use `Instant`). For these, or any other type, build a format in one line:

```java
FormatRegistry.register(Ulid.class, Format.of(Ulid.class, Ulid::from, Ulid::toString));
```

### Avro logical types

A singular format field of these types becomes the matching Avro logical type, and the Avro
`SpecificRecord` holds the Java type itself. This is on by default:

| Java type | Avro |
|---|---|
| `LocalDate` | `int`, `date` |
| `LocalTime` | `long`, `time-micros` |
| `LocalDateTime` | `long`, `local-timestamp-micros` |
| `Instant` | `long`, `timestamp-micros` |
| `UUID` | `string`, `uuid` |

Everything else stays a plain nullable string: `OffsetDateTime` and `ZonedDateTime` would lose their
offset or zone, `Duration` and `Period` have no matching logical type, and `decimal` needs a fixed
precision and scale that a `BigDecimal` does not have. Repeated fields, oneof members and map keys and
values stay strings too. The wire, proto3 JSON and Jackson are unchanged.

The micros types hold whole microseconds and the Java types hold nanoseconds, so a value with
sub-microsecond digits fails the conversion with an `IllegalArgumentException` instead of being rounded.
The setting of the file that declares a root message applies to that message's whole Avro document.

**Opting out.** Put `option (recordbuf.avro_logical_types) = false;` in a file, or pass
`avro_logical_types=off` to turn it off for the whole run. A format field is then a plain nullable string
in Avro again. A file option overrides the plugin parameter either way.

### Map keys and values

A map field takes `key_java_type` and/or `value_java_type`, each naming a
format type for that side; the map is then `Map<UUID, String>`, `Map<String, URI>` or
`Map<UUID, URI>`:

```proto
message Registry {
  map<string, string> owners = 1 [
    (recordbuf.key_java_type) = "java.util.UUID",
    (recordbuf.value_java_type) = "java.net.URI"
  ];
}
```

- `key_java_type` needs a `string` key and `value_java_type` a `string` value; any other map shape, an
  empty value, or either option on a field that is not a map fails generation naming the field. A map
  with a message value can still type its key.
- Every surface carries strings: one string key and value per wire entry, JSON object keys and values
  in proto3 JSON and Jackson, and `string`-keyed Avro maps. Conversion goes through the same registry.
- A string that does not parse fails the decode with a `ConstraintViolationException` naming the
  field (see [Validation](#validation)); decoding carries on so every bad field is reported. A map entry that omits its key (or value) carries the
  proto default `""`, which is parsed like any other string, so a `UUID` side rejects it.
- Two wire keys that parse to the same typed key (the same UUID in two spellings) collapse to one
  entry; the later one wins, as duplicate wire keys do.

## Validation

`(recordbuf.constraints)` mirrors the everyday Jakarta Bean Validation annotations. Each member puts
the annotation of the same name on the record component:

```proto
message Pet {
  string name = 1 [(recordbuf.constraints) = {not_blank: true, size: {max: 64}}];
  int64 price_cents = 2 [(recordbuf.constraints).min = 0];
  google.protobuf.Timestamp born = 3 [(recordbuf.constraints) = {not_null: true, past: true}];
  Address address = 4 [(recordbuf.constraints) = {not_null: true, valid: true}];
}
```

| Member | Annotation | Applies to |
|---|---|---|
| `not_null` | `@NotNull` | any singular field |
| `not_blank`, `email`, `pattern = {regexp, flags}` | `@NotBlank`, `@Email`, `@Pattern` | a singular `string` |
| `not_empty`, `size = {min, max}` | `@NotEmpty`, `@Size` | a singular `string`, a repeated or a map field |
| `unique_items` | `@UniqueItems` ([recordbuf's own](../features/validation.md#unique-items)) | a repeated field |
| `min`, `max` | `@Min`, `@Max` | a signed integer |
| `positive` | `@Positive` | a signed number |
| `past`, `future` | `@Past`, `@Future` | a `google.protobuf.Timestamp` |
| `valid` | `@Valid` (cascade) | a message, a repeated message, a map of messages |
| `items = {...}` | on the element: `List<@Email String>` | a repeated field |
| `keys = {...}`, `values = {...}` | on the key or value: `Map<@Size(min = 2) String, @Positive Long>` | a map field |

A constraint on a field it does not apply to fails generation. On a repeated or map field,
`not_empty`, `size`, `unique_items` (not on a map) and `valid` apply to the collection, and `items`, `keys` and `values` to what it
holds:

```proto
repeated string emails = 5 [(recordbuf.constraints) = {size: {max: 3}, items: {email: true}}];
map<string, int64> stock = 6 [(recordbuf.constraints) = {keys: {size: {min: 2}}, values: {positive: true}}];
```

An element takes the members a singular field of its type takes, except two: `not_null` (an element
is always present) and `valid` (set it on the field, where it already cascades). A file that uses no
constraint generates no Jakarta annotation.

### What recordbuf enforces

recordbuf never runs a `Validator`. Spring validates a `@Valid @RequestBody` itself; a gRPC service or any
other host calls `Validator.validate` on the decoded record. What recordbuf does enforce, on every surface, is
bad data it can see:

| | Rejects | Reports | Paths use |
|---|---|---|---|
| Constructor and builder | a null on a non-`@Nullable` component (a plain `string` or `bytes`), a missing `not_null` field | all of them, in one exception | Java component names |
| Wire decode | the same, and a `java_type` value that does not parse, in nested records too | all of them, up to `ViolationCollector.MAX_VIOLATIONS` (100), such as `owner.at`, `history[2].ref` or `byId[k].at` | Java component names |
| JSON | the same, and values Jackson cannot bind | the first failure, because Jackson stops there. `JsonViolations.translate(e)` (recordbuf-json) turns it into the same exception | JSON property names, which the client sent |

- **Absent is not null.** A field that is merely absent takes its proto3 default. Only `not_null` makes absence
  an error, where absence is observable: a message, a well-known type, an `optional` scalar, a oneof member, a
  JSON null or missing property. A plain proto3 scalar is never flagged on the wire, where its absence is
  invisible. Empty lists and maps are never a violation.
- **An explicit JSON `null`** on an unconstrained field still means the proto3 default, as the proto3 JSON
  mapping requires.
- **Malformed bytes are not violations.** Truncated or hostile input stays an `IOException`
  (`InvalidProtocolBufferException`), so it can map to a different status. A known field number with an
  unexpected wire type is kept as an unknown field, as protobuf-java does.
- **Valid input** allocates nothing for any of this.
- **Java and JSON names** differ only for a field with `json_name`.

Every one of these is a `jakarta.validation.ConstraintViolationException` (the runtime's
`RecordViolationException`), the type a `Validator` result is reported as, so one handler serves
both. It carries no stack trace: it describes the input, not a fault in the program.
[Validation](../features/validation.md) shows the messages and how the pet store answers them; on
gRPC, a request that does not decode fails before your method runs (see
[gRPC stubs](grpc.md#errors-and-validation)).
