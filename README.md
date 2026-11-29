# recordbuf

> A `protoc` plugin that turns `.proto` files into idiomatic Java records that act as
> your domain model, with deterministic, generated bindings to the protobuf wire format,
> protobuf-java, Avro, and JSON, so there is no hand-written adapter left to drift.

`recordbuf` builds **`protoc-gen-recordbuf`**, a [protoc plugin](https://protobuf.dev/develop/plugins/)
written in Java. Point `protoc` at it with `--recordbuf_out=…`. For every message and enum
it emits a Java `record` / `enum` that carries:

- its own protobuf **codec**, byte-compatible with protobuf-java,
- an **unknown-field carrier**, so fields from a newer schema survive a decode → encode round-trip,
- a **builder**, **sealed-interface oneofs**, and **native well-known types** (`Instant`, `Duration`, …),
- optional bindings: **Jackson JSON** annotations, an **Avro** specific record + converter, a
  **protobuf-java interop** converter, and an opt-in **GraphQL** schema and wiring.

The `.proto` is the single source of truth. Why and for whom is covered in [STRATEGY.md](./STRATEGY.md),
and the project vocabulary (codec, unknown-field carrier, structural twin, …) is in
[CONCEPTS.md](./CONCEPTS.md).

## Quick start

Everything uses the Gradle wrapper, not a global `gradle`. The project builds on a JDK 25 toolchain.

```bash
# 1. Build the generator and its self-contained launcher.
./gradlew :recordbuf-generator:installDist

# 2. Run it through protoc. Add options/src/main/proto to -I if your .proto imports
#    recordbuf_options.proto.
protoc --plugin=protoc-gen-recordbuf="$PWD/generator/build/install/protoc-gen-recordbuf/bin/protoc-gen-recordbuf" \
       -I options/src/main/proto -I path/to/protos \
       --recordbuf_out=src/main/java \
       path/to/protos/your.proto

# 3. Build and test the project itself (compile, tests, Spotless, Checkstyle, Error Prone/NullAway).
./gradlew build
```

Use the launcher under `generator/build/install/protoc-gen-recordbuf/bin/`. `installDist` also
writes a staging script to `generator/build/scripts/`, but that one cannot find its `lib/`
when run in place.

### Executable jar

`./gradlew :recordbuf-generator:shadowJar` builds a single jar with every dependency inside,
`generator/build/libs/recordbuf-generator-<version>-all.jar`. It runs with `java -jar` and has
the same output as the launcher above. `protoc` plugins must be executable files, so point it at a
small wrapper script:

```bash
printf '#!/bin/sh\nexec java -jar %s "$@"\n' "$PWD/generator/build/libs/recordbuf-generator-<version>-all.jar" > protoc-gen-recordbuf
chmod +x protoc-gen-recordbuf
protoc --plugin=protoc-gen-recordbuf=./protoc-gen-recordbuf --recordbuf_out=src/main/java your.proto
```

The jar's manifest carries the `Add-Exports` entries that google-java-format needs on a modern JDK,
so no JVM flags are required. `build` creates this jar, and each release also publishes it to Maven Central as
`io.github.bijnagte.recordbuf:recordbuf-generator:<version>:all` (a signed `-all.jar`). The default
`recordbuf-generator` artifact stays the plain library jar with its dependencies in the POM, so existing
consumers are unaffected.

### Download a release

Each [GitHub release](https://github.com/Bijnagte/recordbuf/releases) has a zip per platform with a
bundled Java runtime, so it runs without a JDK installed:

| Zip | Platform |
|---|---|
| `protoc-gen-recordbuf-<version>-linux-x86_64.zip` | Linux, Intel/AMD |
| `protoc-gen-recordbuf-<version>-linux-aarch_64.zip` | Linux, ARM |
| `protoc-gen-recordbuf-<version>-osx-x86_64.zip` | macOS, Intel |
| `protoc-gen-recordbuf-<version>-osx-aarch_64.zip` | macOS, Apple Silicon |

Unzip it and point `protoc` at the launcher inside:

```bash
unzip protoc-gen-recordbuf-<version>-osx-aarch_64.zip
protoc --plugin=protoc-gen-recordbuf="$PWD/protoc-gen-recordbuf-<version>-osx-aarch_64/bin/protoc-gen-recordbuf" \
       --recordbuf_out=src/main/java your.proto
```

`checksums_sha256.txt` on the release lists the SHA-256 of every zip. macOS may quarantine a downloaded
zip; if it refuses to run the launcher, clear the flag with `xattr -dr com.apple.quarantine <dir>`.
There is no Windows build.

For a Gradle build, [`fixtures/build.gradle`](./fixtures/build.gradle) shows the full wiring
with `com.google.protobuf` (protobuf-gradle-plugin): a managed `protoc`, the recordbuf plugin,
and the options include path.

## Usage

### What gets generated

Given:

```proto
syntax = "proto3";
package example;
option java_package = "com.example";

message Sub {
  string text = 1;
}
```

recordbuf emits `com/example/Sub.java` (one file per top-level type, plus a `@NullMarked`
`package-info.java` per package):

```java
Sub s = Sub.builder().text("hi").build();

byte[] wire = s.toByteArray();            // protobuf wire format (codec: Sub.SubCodec)
Sub back = Sub.fromBytes(wire);           // unknown fields kept in back.unknownFields()

String json = new ObjectMapper().writeValueAsString(s);   // Jackson surface (default on)
SubAvro avro = SubAvroConverter.fromRecord(s);            // Avro bridge (default on)
```

| Proto shape | Generated Java |
|---|---|
| message | `record` implementing `bijnagte.recordbuf.runtime.ProtobufMessage`, with a compact constructor that normalizes defaults and rejects a null for a non-`@Nullable` component, a nested `Builder`, and a nested `<Name>Codec` |
| `optional` / message-typed field | `@Nullable` component (JSpecify) |
| `repeated` / `map` | `List` / `Map`, never null; a map value may be a scalar, `bytes`, a message or an enum |
| `oneof` | nested `sealed interface`, one subtype per case: a `<Member>Value` record named in UpperCamelCase (`oneof_uint32` → `OneofUint32Value`), or — for identity-eligible cases — the case type itself, which implements the interface and is named in its `permits` clause |
| field name | lowerCamelCase record component; a name that camel-cases to an upper-case start lowers only its first letter (`FIELD_NAME11` → `fIELDNAME11`), while its JSON name stays protoc's |
| enum | Java `enum` with `getNumber()` / `forNumber(int)` / `forNumberOrNull(int)`; a number no constant has (singular, repeated or oneof) is kept in the unknown-field carrier and re-emitted, as a proto2 parser does |
| `bytes` | `bijnagte.recordbuf.runtime.Bytes` (immutable, content-equal) |
| `Timestamp` / `Duration` | `java.time.Instant` / `java.time.Duration` |
| scalar wrappers | boxed primitives (`BytesValue` → `Bytes`) |
| `FieldMask` / `Empty` | `runtime.FieldMask` / `runtime.Empty` |
| `Struct` / `Value` / `ListValue` / `Any` | Jackson nodes (`ObjectNode` / `JsonNode` / `ArrayNode`). Requires the Jackson surface; generation fails loudly without it. |

A oneof case is an **identity subtype** when its member is a generated **message or enum** that this
invocation also generates (`file_to_generate`) in the **same Java package** as the oneof's sealed
interface, and that is not the message declaring the oneof itself. The case type then implements the
sealed interface and appears in its `permits` clause, and no `<Member>Value` record is generated for
it. Every other case — scalars, cross-package or cross-run types, and a message's own self-reference
— keeps its `<Member>Value` wrapper, which implements `bijnagte.recordbuf.runtime.Unwrapable<T>`
for the member's concrete type. The sealed interface itself is a bare marker: read a wrapper with
`instanceof Unwrapable<?>` and call `value()`; read an identity member as-is.

Generated files are marked `Generated by recordbuf -- DO NOT EDIT.`, so fix the generator or the
`.proto` instead of the output. The output is Google-Java-Format clean and NullAway clean.

The plugin speaks the standard protoc plugin protocol: it reads a `CodeGeneratorRequest` from
stdin and writes a `CodeGeneratorResponse` to stdout. Generation errors go in the response's
`error` field. Only fatal plugin failures, such as a malformed request, log to stderr (SLF4J)
and exit non-zero. Supported features: `FEATURE_PROTO3_OPTIONAL_VALUE`.

### Plugin parameters

Pass these as comma-separated `key=value` pairs, e.g. `--recordbuf_out=package_suffix=.rec,avro=off:src/main/java`.

| Parameter | Effect |
|---|---|
| `package_suffix=.rec` | Appends a suffix to every file's Java package, so records can live next to protobuf-java classes generated from the same `.proto`. |
| `avro=on\|off` | Global default for the Avro bridge (built-in default: **on**). A per-file `recordbuf.avro` option overrides it. |
| `graphql=on\|off` | Global default for the GraphQL bridge (built-in default: **off**). A per-file `recordbuf.graphql` option overrides it. |

### Options (`recordbuf_options.proto`)

Import `recordbuf_options.proto` (from `options/src/main/proto`, on your `-I` path) to use these.
Inside a `recordbuf.*` package, reference them with a leading dot, e.g. `(.recordbuf.java_interface)`.

| Option | Scope | Effect |
|---|---|---|
| `java_interface` (repeated) | message | Adds `implements <fqn>` to the record |
| `java_enum_interface` (repeated) | enum | Adds `implements <fqn>` to the enum |
| `protobuf_java = "<java_package>"` | message | Generates a nested `Interop` with `from(X)` / `to(R)` to the protobuf-java class `X` in that package |
| `avro = RECORDBUF_AVRO_ON\|OFF\|NONE` | file | Per-file Avro override (`NONE` falls through to the plugin parameter) |
| `jackson = false` | file | Opts out of the Jackson JSON surface (default **on**) |
| `graphql = true\|false` | file | Opts the file into the GraphQL bridge (default: the `graphql` plugin parameter, else **off**). Needs the Jackson surface. See [GraphQL bridge](#graphql-bridge) |
| `jackson_format = "json"\|"canonical"` | field | Renders a `Timestamp` / `Duration` as ISO-8601 (default) or in the proto3 JSON mapping |
| `json_oneof = "<name>"` | oneof | Renames the oneof discriminator property (default `<oneofName>`). On a GraphQL file it also names the oneof's union field |
| `json_name = "<name>"` | field | Renames the field's JSON property on a jackson-enabled file; the previous proto3 camelCase name stays readable as a `@JsonAlias` |
| `json_ignored = true` | field | Keeps the field out of the JSON output on a jackson-enabled file; it stays on the wire. Not enforced on read: see [known findings](docs/known-findings.md) |
| `java_type = "<FQCN>"` | field | The record component becomes that Java type instead of `String` (a `string` field only). Wire, JSON and Avro stay string; conversion resolves through the format registry. See [Format fields](#format-fields) |
| `key_java_type = "<FQCN>"` / `value_java_type = "<FQCN>"` | field (map) | The map's keys / values become that Java type instead of `String` (a `string` key / value only; set either or both). Same string-on-every-surface rule and registry as `java_type`. See [Format fields](#format-fields) |
| `constraints = {...}` | field | Jakarta Bean Validation constraints: the record component carries the matching `jakarta.validation` annotations, and `not_null` is enforced at construction and decode. See [Validation](#validation) |
| `ref = {type, edge, key}` | field (id) | Adds an edge field to another message, next to the id field. See [GraphQL bridge](#graphql-bridge) |
| `entity = {key, resolvable}` | message | Makes the message a Federation v2 entity keyed on `key`; `resolvable: false` marks a stub for an entity owned by another subgraph. See [GraphQL bridge](#graphql-bridge) |

`json_oneof_values` is reserved: it is declared but not yet read.

#### Implementing your interfaces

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
Types without the option generate unchanged. [docs/protobuf.dev-index.md](./docs/protobuf.dev-index.md)
explains why these options live outside protobuf's namespace.

#### Format fields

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

#### Validation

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
[pet store sample](samples/petstore) maps them to an HTTP 400 problem detail and a gRPC
`INVALID_ARGUMENT`. On gRPC, decode the request in the handler rather than in the method's request
marshaller: grpc-java (1.84) closes a call whose marshaller `parse` throws with `UNKNOWN`, whatever
status the exception carries.

### Bindings

- **Protobuf wire.** Always on. The codec is byte-identical to protobuf-java 4.36.2, and
  `runtime.ProtobufMarshaller` adapts any record to a gRPC-style marshaller.
- **protobuf-java interop.** Turned on per message with `protobuf_java`. `Sub.Interop.from(x)` / `Sub.Interop.to(r)`
  convert field by field, including oneofs.
- **Avro.** Default on. For each message it emits a `.avsc` schema, an Avro `SpecificRecord`
  (`SubAvro`, generated in-process by Avro's own `SpecificCompiler`) in the natural package, and a
  `SubAvroConverter` (`toRecord` / `fromRecord`) next to the record. The Avro output is a
  *structural twin*: maps, oneofs (unions), nested messages, enums and `uint64` map structurally.
  The unknown-field carrier has an (empty) slot in the Avro record but its entries are not copied
  across yet, so unknown fields do not survive an Avro round trip.
- **JSON (Jackson 3).** Default on. Adds `@JsonProperty` wire names, keeps unknown JSON properties
  in a `jsonExtras` map (JSON only: never written to the wire), flattens oneofs with a `<oneofName>` discriminator, and
  (de)serializes temporal fields per `jackson_format`. Generated records need no module
  registration (each field carries its own (de)serializer annotations): use a plain `JsonMapper`.
  Your own classes holding `Bytes`, `FieldMask` or `Empty` need
  `JsonMapper.builder().findAndAddModules()` (Jackson 3 discovery is opt-in) or `addModule(new
  RecordbufJsonModule())`. A `FieldMask` is a JSON array of lowerCamel paths, and
  `JsonFieldMaskFilter` projects a JSON tree onto a mask.

- **GraphQL.** Off by default. For each enabled file it emits a `.graphqls` schema and a wiring class for graphql-java, served by `recordbuf-graphql`. It needs the Jackson surface. See [GraphQL bridge](#graphql-bridge).

### GraphQL bridge

The GraphQL bridge is opt-in, because its generated wiring references graphql-java. Turn it on for every file with the plugin parameter `graphql=on`, or for one file with `option (recordbuf.graphql) = true;`. The file option wins over the parameter, so `option (recordbuf.graphql) = false;` opts one file out. GraphQL needs the Jackson surface: a file with the bridge on and `recordbuf.jackson = false` fails generation, and the error names both options.

For each enabled file, `pet.proto` gives two outputs:

- `graphql/<java package path>/pet.graphqls`, under the plugin's output directory: the schema. It holds an object type per message, the enums, the unions and the map entry types. Only output types are generated, so input types and mutations are not. The `Query` and `Subscription` roots are written by the app.
- `PetGraphQlWiring`, next to the records: a `GraphQlFileWiring` with the data fetchers, the union type resolvers and the edge and entity lookups. It never builds or embeds the schema.

Two enabled files of one request that would write the same outputs (the same file name in the same Java package, such as `a/pet.proto` and `b/pet.proto`) fail generation instead of one silently replacing the other.

The schema renders the proto the way the Jackson surface does:

- A oneof becomes a union. A scalar or enum case is wrapped in a small object type, because union members must be objects.
- A `map<K, V>` field becomes a list of key/value entry objects.
- `int64` is the `Long` scalar, serialized as a JSON number. Other leaves render as Jackson renders them, and `json_name` and `json_ignored` apply.
- A oneof's union field takes the name `json_oneof` gives it when that is set, else the oneof's own name. So `oneof choice { option (recordbuf.json_oneof) = "pick"; ... }` is the field `pick` in GraphQL, the same as the Jackson discriminator property.
- A type named `Int`, `Float`, `String`, `Boolean`, `ID`, `Long`, `DateTime`, `Duration`, `Bytes`, `JSON`, `Query`, `Mutation` or `Subscription` (or starting with `_`) would clash with a built-in or shared GraphQL name, so generation fails and asks you to rename the message or enum.

The app depends on `io.github.bijnagte.recordbuf:recordbuf-graphql`, which brings graphql-java. It loads the generated `.graphqls` files and `RecordbufGraphQl.scalarsSchemaUrl()`, the declarations of the `Long`, `DateTime`, `Duration`, `Bytes` and `JSON` scalars that every generated file shares. The runtime keeps that file (and the federation one) under `recordbuf/graphql/`, outside the `graphql/` directory Spring for GraphQL scans by default, so you add them by URL. A build copies the `.graphqls` files into classpath resources, as [fixtures/build.gradle](fixtures/build.gradle) does. `RecordbufGraphQl.configure(wiring, ...)` registers the scalars and the generated wirings on a `RuntimeWiring.Builder`.

Relationships are declared on the id field with `(recordbuf.ref)`. Each one adds an edge next to the raw id:

```proto
message Order {
  repeated string pet_ids = 2 [
    (recordbuf.java_type) = "java.util.UUID",
    (recordbuf.ref) = {type: "Pet", edge: "pets"}
  ];
}
```

`Order.pets` is then a list of `Pet`, beside `petIds`. A singular id gives a to-one edge. `type` names the target message, `edge` names the new field, and `key` (optional) names the target's key field. The key defaults to the target's `(recordbuf.entity)` key, or to `id`. The id and the key must have the same Java type, so `Pet.id` carries the same `java_type`.

An edge resolves through a DataLoader that the app registers once per referenced type, under the referenced record's class name (`Class#getName()`). With Spring for GraphQL, `BatchLoaderRegistry.forTypePair(UUID.class, Pet.class)` registers it under that name by default. With plain graphql-java, `DataLoaders.register` does. All the edges of one request batch into a single loader call. An id the loader does not return resolves to `null`, with a GraphQL error that names the record type and the id.

An edge that names a `key` other than the target's default key (its entity key, else `id`) matches ids against that field, so it reads a separate loader named `<class name>#<key field>` (`DataLoaders.name(Pet.class, "sku")`). Register it with `DataLoaders.register(registry, Pet.class, "sku", loader)`, or in Spring with `BatchLoaderRegistry.forName(...)`. A missing loader fails with a message that names the exact loader name it expected.

A singular id without presence (a plain `string`, integer or `bool` field, not `optional`) cannot tell unset from set, so the proto default (`""`, `0`, `false`) means no edge: the edge is `null`, with no loader call and no error. `optional` ids and `java_type` ids are `null` when unset; an `optional` `""` is a real id. Repeated ids are looked up as they are.

`(recordbuf.entity) = {key: "id"}` makes a message a Federation v2 entity. Its schema type carries `@key(fields: "id")`, and `_entities` lookups read through the same DataLoader as edges. The key is a singular string, integer or bool field that is always present: a oneof member, a `bytes`, `float` or `double` field fails generation. A relationship's `key` may not be a oneof member or `json_ignored` either. Relationships work without an entity key, and an entity key does not need a relationship.

`resolvable: false` declares a stub for an entity owned by another subgraph. The stub is a proto message with the same name as the entity, in this service's own proto package, that holds only its key field. The generator never synthesizes one. Its schema type carries `@key(..., resolvable: false)`, no loader is asked for it, and an edge to it resolves to a key-only record built from the id.

`RecordbufGraphQl.federated` builds the federated schema. It needs `com.apollographql.federation:federation-graphql-java-support` on the app's classpath; recordbuf-graphql only compiles against it. An app with no entities leaves it out and skips `federationSchemaUrl()`.

```mermaid
flowchart TB
  proto["pet.proto<br/>(recordbuf.graphql, ref and entity options)"] -->|"generator, graphql on"| sdl["pet.graphqls<br/>(output types, unions, edges, @key)"]
  proto --> wiring["PetGraphQlWiring<br/>(fetchers, type resolvers, edge and entity lookups)"]
  wiring --> rt["recordbuf-graphql runtime<br/>(RecordbufGraphQl, shared scalars, edge and entity helpers)"]
  app["App<br/>Query and Subscription SDL, one batch loader per referenced type"] --> rt
  app --> engine
  sdl --> engine["graphql-java<br/>(+ Apollo federation when entities exist)"]
  rt --> engine

  classDef external fill:#ffffff,stroke:#333333,color:#000000
  classDef internal fill:#eeeeff,stroke:#6666aa,color:#000000
  class proto,app,engine external
  class sdl,wiring,rt internal
```

The [pet store sample](samples/petstore/README.md#how-the-graphql-side-works) runs all of this: edges, federation entities and a `watchOrder` subscription.

### Decode limits

A binary decode is bounded. A generated `decode(byte[])` and `fromBytes` reject a payload that nests more than 100 message levels below the top-level message (protobuf-java's default depth) or hands more than 64 MiB of cumulative nested-message bytes to nested decodes; the top-level input is not charged. A rejection throws `InvalidProtocolBufferException`, an `IOException`, and never `StackOverflowError` at the default depth or at any depth the thread stack can hold. To change the limits for one decode, bind `DecodeLimits.CURRENT`:

```java
// depth 200 and 16 MiB of nested bytes; in a method that throws IOException (Sub is a generated record)
Sub back = ScopedValue.where(DecodeLimits.CURRENT, new DecodeLimits(200, 16L * 1024 * 1024))
    .call(() -> Sub.fromBytes(wire));
```

`ScopedValue.Carrier.call` rethrows the body's checked exception: `fromBytes` throws `IOException`, so the enclosing method must declare or handle it. With no binding, `DecodeLimits.defaults()` applies.

### Consumer dependencies

Generated code never depends on the generator. What it needs on the classpath depends on
which bindings are enabled:

| Needed for | Coordinate |
|---|---|
| always | `io.github.bijnagte.recordbuf:recordbuf-runtime` (brings `com.google.protobuf:protobuf-java` 4.36.2 and `jakarta.validation:jakarta.validation-api` 3.1) and `org.jspecify:jspecify` |
| JSON surface (default on) | `io.github.bijnagte.recordbuf:recordbuf-json` (brings Jackson 3 databind and the annotations) |
| Avro bridge (default on) | `io.github.bijnagte.recordbuf:recordbuf-avro` (brings `org.apache.avro:avro`) |
| GraphQL bridge (opt-in) | `io.github.bijnagte.recordbuf:recordbuf-graphql` (brings graphql-java and `recordbuf-json`). Federated apps add `com.apollographql.federation:federation-graphql-java-support` themselves |
| `protobuf_java` interop | protobuf-java classes generated from the same `.proto` (`protoc --java_out`) |

To get output that depends only on the runtime, turn off both default-on bindings
(`jackson = false` and `avro=off`).

## How it works

The diagram shows one `protoc` invocation, from request to generated files.

```mermaid
flowchart TB
  P["protoc"]
  M["Main<br/>reads CodeGeneratorRequest from stdin"]
  L["FileTable + ModelLoader<br/>load all files into model records"]
  T["types package<br/>Java types and WKT mapping"]
  W["writer package<br/>record, enum, codec, interop mappings"]
  B["bridge package<br/>Avro schema, SpecificCompiler, converter"]
  C["recordbuf-codegen<br/>Java source AST and renderer"]
  F["GoogleJavaFormatter"]
  R["CodeGeneratorResponse<br/>written to stdout"]
  J["Generated sources<br/>records, enums, Avro specifics, converters"]

  P --> M
  M --> L
  L --> T
  T --> W
  T --> B
  W --> C
  C --> F
  F --> R
  B --> R
  R --> J

  classDef external fill:#ffffff,stroke:#333333,color:#000000
  classDef internal fill:#eeeeff,stroke:#6666aa,color:#000000
  class P,J external
  class M,L,T,W,B,C,F,R internal
```

## Compatibility suite

`:recordbuf-fixtures` checks that generated records stay compatible with frozen copies of their data
in five formats, and it measures protobuf compatibility against the official conformance suite. Each
case is one built record. Each format the case applies to has a golden: a committed file, seeded once
from the library that produced it, and never rewritten by the suite.

### Formats

| Golden | Format | Seeded from | Applies when |
|---|---|---|---|
| `.pb.hex` | protobuf binary | protobuf-java: the record's bytes, parsed and re-serialized | the record has a protobuf-java reference class |
| `.proto3.json` | proto3 JSON, through the generated `Interop` converter | protobuf-java `JsonFormat` | the message carries `(recordbuf.protobuf_java)` |
| `.jackson.json` | Jackson JSON | recordbuf's own mapper; **review by hand**, there is no independent source | the Jackson surface is on |
| `.avro.hex` | Avro binary, single-object encoding | Avro's encoder | the record has a generated Avro converter |
| `.avro.json` | canonical Avro JSON | Avro's JSON encoder | the record has a generated Avro converter |

An `.avro.hex` golden starts with the single-object marker `C3 01`, then the 8-byte CRC-64-AVRO
fingerprint of the writer schema, then the datum. A schema change rewrites that header in every Avro
binary golden. `.avro.json` has no fingerprint, so it changes only when the record's data or shape
changes.

Goldens live at `fixtures/src/test/resources/golden/<family>/<case>.<ext>`. Binary goldens are
lowercase hex, 32 bytes per line.

### How a case is checked

A case declares one outcome per format: lossless, expected-after-trip, or not applicable. Each
applicable pair gets two tests.

- **forward**: serialize the built record and compare with the golden. JSON is compared after both
  sides are parsed to a tree and pretty-printed, so member order and value types count and whitespace
  does not. Binary is compared byte for byte.
- **reverse**: deserialize the golden and compare with the built record. A format that drops
  information by design compares with the case's *expected-after-trip* record instead, for example a
  `json_ignored` field, or the unknown-field carrier under proto3 JSON.

The protobuf binary reverse check also parses the golden with protobuf-java and requires it to
re-serialize to the same bytes. A pair the format does not apply to shows as **not applicable**, with
its reason. It is skipped, never passed.

```mermaid
flowchart TB
  R["Built record<br/>(GoldenCase)"]
  PB[".pb.hex golden"]
  PJ[".proto3.json golden"]
  JJ[".jackson.json golden"]
  AH[".avro.hex golden"]
  AJ[".avro.json golden"]
  RR["Record read back"]
  PO["protobuf-java parse + re-serialize"]
  OK["Pass: forward equal, reverse equal"]

  R -->|"codec encode"| PB
  PB -->|"codec decode"| RR
  PB -->|"protobuf-java oracle"| PO
  R -->|"Interop.to + JsonFormat print"| PJ
  PJ -->|"JsonFormat parse + Interop.from"| RR
  R -->|"Jackson mapper"| JJ
  JJ -->|"Jackson mapper"| RR
  R -->|"Avro converter + binary encoder"| AH
  AH -->|"Avro decoder + converter"| RR
  R -->|"Avro converter + JSON encoder"| AJ
  AJ -->|"Avro JSON decoder + converter"| RR
  RR --> OK
  PO --> OK

  classDef golden fill:#ffffff,stroke:#333333,color:#000000
  classDef step fill:#eeeeff,stroke:#6666aa,color:#000000
  class PB,PJ,JJ,AH,AJ golden
  class R,RR,PO,OK step
```

The forward check compares each golden with the output of the arrow leaving the built record.

### Adding a case

1. Add the case to its family's `*Cases` source, a `GoldenCaseSource` (usually extending
   `JacksonGoldenCases`, which fixes the five formats). Declare an outcome for each format, then build
   the case against `formats()`.
2. Register a new source in `GoldenCaseRegistry.sources()`. The seeder walks only registered sources.
3. Make sure a `@TestFactory` runs it: `GoldenMatrix.of(GoldenStore.classpath(), source.formats()).tests(source.cases())`.
4. Seed the missing goldens (below), review them, and commit them with the case.

### Seeding goldens

```bash
./gradlew :recordbuf-fixtures:seedGoldens
```

The task writes each missing golden and lists the existing ones as skipped. It never overwrites, and
`check` does not run it. Review the report before committing: each Jackson golden it creates is
flagged `REVIEW`.

A `.pb.hex` golden is protobuf-java's encoding of the record's own bytes. An encoder that drops a field
therefore seeds the same dropped bytes. Only the reverse check catches that, when the golden no longer
decodes to the built record.

### Gaps

Constructs and conformance scenarios that recordbuf does not satisfy yet are tracked in the
[gap ledger](fixtures/src/test/resources/golden/gap-ledger.md). A construct gap has a `GAP(<id>)`
marker in a vendored proto under `fixtures/src/main/proto`. The construct is commented out there when
it does not generate, or left active with the marker above it when it generates but is wrong in one
format. `GapLedgerTest` fails when a marker has no row, a construct row has no marker, or an id
repeats.

Each gap closes in its own change: uncomment or fix the construct, fix the generator, seed its goldens
in every applicable format, and remove the row and its marker. A conformance entry that is listed as a
known gap fails once its case starts passing, so its entry goes in the same change.

Generator findings that are not proto constructs are in [docs/known-findings.md](docs/known-findings.md).

### Conformance mirror

[`conformance-manifest.md`](fixtures/src/test/resources/golden/conformance-manifest.md) inventories the
proto3 scenario groups of the official protobuf conformance suite at tag `v36.2`. Each group is
covered, a gap, or not applicable, and `GapLedgerTest` cross-checks the manifest against the ledger.
The scenarios are mirrored as Java tests in `fixtures/src/test/java/bijnagte/recordbuf/fixture/conformance/`.
Google's C++ runner is not used.

- **Binary** scenarios decode with recordbuf and compare with protobuf-java. Inputs the suite rejects
  must throw in recordbuf. Where protobuf-java accepts an input the suite rejects (the `BadTag` cases),
  the mirror asserts the reference's acceptance and records recordbuf's acceptance as a gap.
- **JSON** scenarios run `JsonFormat` → protobuf-java message → `Interop.from` → record → `Interop.to` →
  `JsonFormat`, for both halves. A scenario that names a commented-out construct aborts its recordbuf
  half with that construct's gap id. A scenario the record path still gets wrong runs and aborts with
  its gap id, listed in `KNOWN_GAPS` in `JsonConformance`.
- Groups that only exercise `JsonFormat`'s own parse rejection are not applicable: they belong to Google.

### Coverage gate

`fixtures/build.gradle` measures the fixtures test run with JaCoCo over the runtime, json and avro
classes and the module's `.rec` output. The vendored corpus package is excluded as new scope. `check`
runs `jacocoTestCoverageVerification`, whose minimums are line 0.8 and
branch 0.7 (raised from the pre-restructure baseline). Those minimums do not go down. Report: `./gradlew :recordbuf-fixtures:jacocoTestReport`.

## Samples

[`samples/petstore`](./samples/petstore/README.md) is a Spring Boot pet store that serves one set of
generated records over REST, gRPC and Avro, with a schema-evolution test. It is a standalone build
that includes this repository, and `./gradlew build` runs it (the `petstoreSample` task).

## Project layout

Nine co-versioned subprojects (`io.github.bijnagte.recordbuf:<version>`) live in role-named directories under the
repo root. The root `build.gradle.kts` is an aggregator that also applies the shared quality gates.

| Dir | Project | Role |
|---|---|---|
| `generator/` | `:recordbuf-generator` | The plugin (`bijnagte.recordbuf.plugin.Main`). `model/` (proto model records), `types/` (type and WKT mapping), `writer/` (source mappings), `bridge/` (Avro and GraphQL bridges). `com/google/protobuf/compiler/` holds the protoc plugin-protocol shim, which is protocol glue and should not be refactored. |
| `codegen/` | `:recordbuf-codegen` | Generator-only, dependency-free Java source AST + `SourceRenderer` (import collection, Javadoc, formatting SPI). |
| `runtime/` | `:recordbuf-runtime` | What generated code calls: `Decoder`/`Wire` framing, `UnknownFields`, `ProtobufMessage`, `ProtobufMarshaller`, `Bytes`, `FieldMask`, `Empty`, `wkt.Wkt`, `validation.ViolationCollector`. |
| `json/` | `:recordbuf-json` | Jackson support: temporal / bytes / `FieldMask` / `Empty` (de)serializers, oneof reading, dynamic WKT bridging, the JSON envelope, `JsonViolations`. |
| `graphql/` | `:recordbuf-graphql` | GraphQL runtime for the generated wiring: the shared scalars and the federation `@link` schema, edge and entity lookups over DataLoaders, and `RecordbufGraphQl`. |
| `avro/` | `:recordbuf-avro` | Avro runtime support: WKT ↔ Avro conversions (`WktAvroBridge`). |
| `options/` | `:recordbuf-options` | `recordbuf_options.proto`, consumed as a protoc `-I` include, not as a Gradle dependency. |
| `benchmarks/` | `:recordbuf-benchmarks` | JMH throughput and allocation benchmarks comparing recordbuf codecs and interop against protobuf-java (`./gradlew :recordbuf-benchmarks:jmh`), plus a one-command profiler (`./gradlew :recordbuf-benchmarks:profile -Pbench=<regex>`, see [Profiling](#profiling)). Not published; baselines are kept in `benchmarks/results/`. |
| `fixtures/` | `:recordbuf-fixtures` | Per-feature `.proto` fixtures generated through the real launcher, and the [compatibility suite](#compatibility-suite): a golden matrix over five formats, checked against protobuf-java 4.36.2 and Avro, plus a protobuf conformance mirror. Its Gradle script is Groovy because of the protobuf-gradle-plugin's DSL. |

`samples/petstore/` is the pet store sample, a standalone build outside this table's subprojects.

Other files: `gradle/libs.versions.toml` (the version catalog, where versions are bumped),
`config/checkstyle/checkstyle.xml` (shared Checkstyle config), `docs/plans/` (implementation plans),
and `docs/solutions/` (documented learnings; see [docs/README.md](./docs/README.md)).


## Profiling

`:recordbuf-benchmarks:profile` runs one JMH benchmark under JFR and prints the top CPU and allocation frames as text, so it needs no GUI.

```bash
./gradlew :recordbuf-benchmarks:profile -Pbench=ConformanceBenchmark.decode          # full run
./gradlew :recordbuf-benchmarks:profile -Pbench=ConformanceBenchmark.decode -PprofileQuick   # shorter
```

- `-Pbench` is a JMH include regex (a class, or `Class.method`). `-PprofileQuick` shortens warmup and measurement.
- The task prints `jfr view hot-methods` and `jfr view allocation-by-site`, and lists the artifacts under `benchmarks/build/profiles/<bench>/` (`profile.jfr`, never committed). Open the `.jfr` in JDK Mission Control if you want a GUI.
- To add an async-profiler CPU flame graph, download a release from <https://github.com/async-profiler/async-profiler/releases> and set `ASYNC_PROFILER_LIB` to its `libasyncProfiler.dylib` (macOS) or `libasyncProfiler.so` (Linux). The task uses it when the file exists and says which profilers ran. On macOS it samples with itimer, since there is no perf_events.
- `./gradlew :recordbuf-benchmarks:jmh` is unchanged and keeps its `-prof gc` allocation numbers.

## Development

`./gradlew build` runs every gate. Each applies to every Java subproject, and they also cover
the generated fixture output:

- **Spotless + Google Java Format.** Run `./gradlew spotlessApply` before committing.
- **Checkstyle.** A curated, non-formatting rule set.
- **Error Prone + NullAway.** NullAway runs at error severity on `@NullMarked` packages.
- **`-Werror`.** Every javac warning, including deprecation, fails the build.
- **JaCoCo (fixtures only).** The coverage minimums in `fixtures/build.gradle` are part of `check`. See [Compatibility suite](#compatibility-suite).

Generation is cached. Changing the generator re-runs fixture generation automatically, because
`installDist` is a tracked input. Use `--rerun-tasks` only to bypass the cache. To see the
plugin's debug logs, set `-Dorg.slf4j.simpleLogger.defaultLogLevel=debug` (they go to stderr only).

## Publishing

The consumer modules publish to Maven Central through the Central Portal under `io.github.bijnagte.recordbuf`:
`recordbuf-runtime`, `recordbuf-json`, `recordbuf-avro`, `recordbuf-graphql`, `recordbuf-codegen`, `recordbuf-generator` and `recordbuf-options`.
`fixtures/` is never published.
`recordbuf-options` is a jar whose only content is `recordbuf_options.proto` at its root. Consumers who import
`recordbuf_options.proto` get it by adding the jar's contents to their `protoc -I` path (for example, unzip it into
a directory and pass that directory with `-I`). It imports `google/protobuf/descriptor.proto`, which protoc provides itself.
Publishing uses Gradle's built-in `maven-publish` to stage every module into one directory (wiring in the root
`build.gradle.kts`), and [JReleaser](https://jreleaser.org/guide/latest/reference/deploy/maven/maven-central.html) to sign
the staged files and upload them to the Central Portal (wiring at the end of `generator/build.gradle.kts`). There is no other
publishing plugin.

To release, push a version tag. The tag is the version, so `v0.0.2` publishes `0.0.2`:

```bash
git tag v0.0.2
git push origin v0.0.2
```

The `publish` workflow (`.github/workflows/publish.yml`) runs on every `v*` tag. It rejects tags that are not
`v<major>.<minor>.<patch>[-qualifier]`, builds the project, and uploads all seven modules to the Central Portal as one
deployment. Then, in the [Central Portal](https://central.sonatype.com/publishing/deployments), open the new deployment,
check it, and click **Publish**. Nothing reaches Central until you do (the deployer runs with `stage = UPLOAD`).
Central never overwrites a version, so a tag that published something wrong needs a new version, not a re-push of the
same tag.

The same tag also triggers `.github/workflows/release.yml`, which creates the GitHub release and attaches the
platform zips described under [Download a release](#download-a-release). The two workflows are independent: a failure
in one does not stop the other. The release workflow needs no secrets beyond the built-in `GITHUB_TOKEN`.

The zips are built by [JReleaser](https://jreleaser.org/guide/latest/reference/assemble/jlink.html) (its jlink
assembler), configured at the end of `generator/build.gradle.kts`. Each platform's zip is built on a runner of that
platform (a matrix in `release.yml`), so the runtime inside it is that platform's own Temurin build, and each zip is
smoke-tested there. A final job attaches the four zips to the release. To build the zip for your own platform locally,
run `./gradlew :recordbuf-generator:jreleaserAssemble`.

Local builds use `0.0.1-SNAPSHOT` unless you pass `-PreleaseVersion=x.y.z`.

One-time setup (repository secrets, used by `.github/workflows/publish.yml`):

| Secret | Value |
|---|---|
| `MAVEN_CENTRAL_USERNAME` / `MAVEN_CENTRAL_PASSWORD` | A user token from the Central Portal (Account → Generate User Token). Not your login password. |
| `GPG_PRIVATE_KEY` | `gpg --armor --export-secret-keys <KEY_ID>` (ASCII-armored secret key). |
| `GPG_PASSPHRASE` | The key's passphrase. Leave empty if the key has none. |

The namespace `io.github.bijnagte` must be verified in the Central Portal before the first upload. Create a key with
`gpg --full-generate-key`, and publish its public part to a keyserver such as `keys.openpgp.org`, or Central cannot
verify the signatures. (JReleaser reads the key ID from the key itself, so there is no key-ID secret.)

The workflow maps those secrets onto the variables JReleaser reads: `JRELEASER_MAVENCENTRAL_SONATYPE_USERNAME` and
`_PASSWORD`, and `JRELEASER_GPG_SECRET_KEY` and `JRELEASER_GPG_PASSPHRASE`. Signing is on only when
`JRELEASER_GPG_SECRET_KEY` is set, so the GitHub release workflow and local runs need no key.

Local checks, which need no key and no credentials:
- `./gradlew publishToMavenLocal` installs every module into `~/.m2`.
- `./gradlew publishAllPublicationsToStagingRepository` stages them into `build/staging-deploy`, which is what the
  deployment uploads.


## License

MIT. See [LICENSE](./LICENSE).
