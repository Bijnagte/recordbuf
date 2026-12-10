# Options (`recordbuf_options.proto`)

Import `recordbuf_options.proto` to use these. The [`recordbuf-options`](../modules/index.md#recordbuf-options) jar ships it, and [build setup](../setup/index.md) shows how to put it on protoc's include path.
Inside a `recordbuf.*` package, reference them with a leading dot, e.g. `(.recordbuf.java_interface)`.

| Option | Scope | Effect |
|---|---|---|
| `java_interface` (repeated) | message | Adds `implements <fqn>` to the record |
| `java_enum_interface` (repeated) | enum | Adds `implements <fqn>` to the enum |
| `protobuf_java = "<java_package>"` | message | Generates a nested `Interop` with `from(X)` / `to(R)` to the protobuf-java class `X` in that package |
| `avro = RECORDBUF_AVRO_ON\|OFF\|NONE` | file | Per-file Avro override (`NONE` falls through to the plugin parameter) |
| `avro_logical_types = true\|false` | file | Switches Avro logical types for the file's [format fields](#format-fields) (default: the `avro_logical_types` plugin parameter, else **on**). `false` opts out. See [Avro logical types](#avro-logical-types) |
| `jackson = false` | file | Opts out of the Jackson JSON surface (default **on**) |
| `graphql = true\|false` | file | Opts the file into the GraphQL bridge (default: the `graphql` plugin parameter, else **off**). Needs the Jackson surface. See [GraphQL bridge](graphql.md) |
| `grpc = true\|false` | file | Generates gRPC stubs for the file's services (default: the `grpc` plugin parameter, else **on**). `false` opts out. See [gRPC stubs](grpc.md) |
| `json_schema = true\|false` | file | Opts the file into the JSON Schema bridge (default: the `jsonschema` plugin parameter, else **off**). Needs the Jackson surface. See [JSON Schema bridge](json-schema.md) |
| `jackson_format = "json"\|"canonical"` | field | Renders a `Timestamp` / `Duration` as ISO-8601 (default) or in the proto3 JSON mapping |
| `json_oneof = "<name>"` | oneof | Renames the oneof discriminator property (default `<oneofName>`). On a GraphQL file it also names the oneof's union field and its input field |
| `json_name = "<name>"` | field | Renames the field's JSON property on a jackson-enabled file; the previous proto3 camelCase name stays readable as a `@JsonAlias` |
| `java_type = "<FQCN>"` | field | The record component becomes that Java type instead of `String` (a `string` field only). Wire, JSON and Avro stay string; conversion resolves through the format registry. See [Format fields](#format-fields) |
| `key_java_type = "<FQCN>"` / `value_java_type = "<FQCN>"` | field (map) | The map's keys / values become that Java type instead of `String` (a `string` key / value only; set either or both). Same string-on-every-surface rule and registry as `java_type`. See [Format fields](#format-fields) |
| `constraints = {...}` | field | Jakarta Bean Validation constraints: the record component carries the matching `jakarta.validation` annotations, and `not_null` is enforced at construction and decode. See [Validation](#validation) |
| `ref = {type, edge, key}` | field (id) | Adds an edge field to another message, next to the id field. See [GraphQL bridge](graphql.md) |
| `entity = {key, resolvable}` | message | Makes the message a Federation v2 entity keyed on `key`; `resolvable: false` marks a stub for an entity owned by another subgraph. See [GraphQL bridge](graphql.md) |
| `graphql_usage = RECORDBUF_GRAPHQL_DEFAULT\|OUTPUT\|INPUT\|BOTH` | message | Sets the GraphQL types of the message. Default: an object type, plus an input type when an input root reaches it. `INPUT` gives an input type only, `BOTH` gives both, and `OUTPUT` forbids input use. See [Input types](graphql.md#input-types) |
| `java_annotation = {type: "<FQCN>", element {...}}` (repeated) | message | Adds a Java annotation to the message's record. See [Adding your own annotations](#adding-your-own-annotations) |
| `oneof_java_annotation = {type: "<FQCN>", element {...}}` (repeated) | oneof | Adds a Java annotation to the oneof's sealed interface |
| `field_java_annotation = {type: "<FQCN>", element {...}}` (repeated) | field | Adds a Java annotation to the field's record component (not on a oneof member) |
| `carrier_java_annotation = {type: "<FQCN>", element {...}}` (repeated) | file | Adds a Java annotation to every synthetic carrier component of every record in the file: the oneof holders, `jsonExtras` and `unknownFields` |

`json_oneof_values` is reserved: it is declared but not yet read.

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
Types without the option generate unchanged. [docs/protobuf.dev-index.md](https://github.com/Bijnagte/recordbuf/blob/main/docs/protobuf.dev-index.md)
explains why these options live outside protobuf's namespace.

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

The record `Pet` gets `@Type` and `@Key(fields = @FieldSet("id"))`, its `id` component gets `@Id`, the
sealed interface `Pet.Kind` gets `@Union`, and every carrier component gets `@Ignore`.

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
- **Placement.** `java_annotation` goes on the message's own record, not on its map-entry or oneof value
  records. `oneof_java_annotation` goes on the oneof's sealed interface (`Pet.Kind`).
  `field_java_annotation` goes on the field's record component, which Java also copies to the accessor,
  field and canonical-constructor parameter where the annotation's `@Target` allows. A oneof member
  cannot take it: annotate the oneof instead.
- **Carriers.** The oneof holder component (`kind`, named `kind$` in Jackson), `jsonExtras` and
  `unknownFields` are not proto fields. A framework that builds a schema from the canonical constructor
  has to be told to skip them, and `@JsonIgnore` cannot target a parameter, so
  `carrier_java_annotation` puts one annotation list on all of them, in every record of the file. A
  framework that instead reads a public `@JsonCreator` (SmallRye GraphQL does, for an input type) finds
  the record's `fromJson`, which has no carrier parameter: its parameters are the proto fields, each
  oneof's discriminator and one parameter per oneof member.
- **Order.** Your annotations come after the ones recordbuf writes itself, in the order you declare
  them, and their elements keep the order you give. The Javadoc stays first.
- **Imports.** Every type the annotation names is imported: the annotation type, nested annotation
  types, class literals and enum types. A type is written fully qualified instead, and not imported,
  when its import would change what a simple name means in the generated file: when another type the
  file uses has the same simple name (then both are written fully qualified); when the file declares a
  type with that simple name, such as the record itself, a nested message or enum, a oneof's sealed
  interface or the record's `Builder`; or when it has the simple name of a `java.lang` type, such as
  `String` or `Override`.
- **Checks.** Generation fails, naming the option, where it is set, which of the option's values it is
  (`value 2 (com.example.Key)`) and the part of the value at fault, when a type name is missing, is not
  a canonical fully-qualified Java name, holds a `$` or a reserved word, or ends in a name a type cannot
  have (`var`, `record`, `yield`, `sealed`, `permits`); when an element name or enum constant is not a
  Java identifier; when a name holds a character Java ignores in identifiers, such as a zero-width space;
  when two elements of one annotation share a name (remember that an unnamed element is `value`); when
  an element sets no value; when an array item has a name, an array holds an array or its items are of
  different kinds; when a `char` is not exactly one UTF-16 code unit; when a `float` or `double` is NaN
  or infinite; or when an `enum` value lacks its type or constant. recordbuf does not check
  that the annotation exists, that its elements and their types match, or that its target allows the
  declaration: `javac` does.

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

**Built-in types.** These JDK types work with no registration, and every `enum` does too. The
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

**Map keys and values.** A map field takes `key_java_type` and/or `value_java_type`, each naming a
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
| `min`, `max` | `@Min`, `@Max` | a signed integer |
| `positive` | `@Positive` | a signed number |
| `past`, `future` | `@Past`, `@Future` | a `google.protobuf.Timestamp` |
| `valid` | `@Valid` (cascade) | a message, a repeated message, a map of messages |

A constraint on a field it does not apply to fails generation. Repeated and map fields take only
`not_empty`, `size` and `valid`; element-level constraints are not supported yet. A file that uses no
constraint generates no Jakarta annotation.

recordbuf never runs a `Validator`. Spring validates a `@Valid @RequestBody` itself; a gRPC service
or any other host calls `Validator.validate` on the decoded record. What recordbuf does enforce, on
every surface, is bad data it can see:

- **Null is not a value.** A generated constructor (and so the builder) throws for a null on a
  non-`@Nullable` component (a plain `string` or `bytes`) and for a missing `not_null` field. A field
  that is merely absent still takes its proto3 default; only `not_null` makes absence an error, where
  absence is observable (a message, a well-known type, an `optional` scalar, a oneof member, a JSON
  null or missing property). A plain proto3 scalar is never flagged on the wire, where its absence is
  invisible. Empty lists and maps are never a violation.
- **Wire decode collects.** An unparseable `java_type` value, a nested record's violations and a
  missing `not_null` field are thrown together, up to `ViolationCollector.MAX_VIOLATIONS` (100), with
  property paths such as `owner.at`, `history[2].ref` or `byId.at`. Valid input allocates nothing for
  this. Truncated or hostile input stays an `IOException` (`InvalidProtocolBufferException`), so it
  can map to a different status. A known field number with an unexpected wire type is kept as an
  unknown field, as protobuf-java does.
- **JSON reports the first failure.** Jackson stops at the first error; pass it to
  `JsonViolations.translate(e)` (recordbuf-json) to get the same exception with a JSON-property path.
  An explicit JSON `null` on an unconstrained field still means the proto3 default, as the proto3 JSON
  mapping requires.

Every one of these is a `jakarta.validation.ConstraintViolationException` (the runtime's
`RecordViolationException`), the type a `Validator` result is reported as, so one handler serves
both. It carries no stack trace: it describes the input, not a fault in the program. The
[pet store sample](https://github.com/Bijnagte/recordbuf/tree/main/samples/petstore) maps them to an HTTP 400 problem detail and a gRPC
`INVALID_ARGUMENT`. On gRPC, the [generated stubs](grpc.md) decode in the request marshaller, so
interceptors see the record; grpc-java (1.84) closes a call whose request does not decode with
`UNKNOWN`, whatever status the exception carries. A `Validator` violation found in the service
method maps to whatever status the service picks.
