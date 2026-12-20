---
icon: material/tune
---
#:material-tune: Plugin parameters

Pass these as comma-separated `key=value` pairs, e.g. `--recordbuf_out=package_suffix=.rec,avro=off:src/main/java`.

With the [Gradle plugin](../setup/gradle.md#settings) every parameter below has a typed property in the `recordbuf` block, named in the second column. Switches take `true` and `false` there instead of `on` and `off`. A parameter the plugin does not yet have a property for can still be passed with `option("key=value")`, written as here. The [Maven plugin](../setup/maven.md#settings) has the same settings under the same names, in its `<configuration>` (and as `-Drecordbuf.<name>` properties), and takes the other parameters as `<option>key=value</option>` entries.

| Parameter | Gradle property and Maven setting | Effect |
|---|---|---|
| `package_suffix=.rec` | `packageSuffix` | Appends a suffix to every file's Java package, so records can live next to protobuf-java classes generated from the same `.proto`. |
| `avro=on\|off` | `avro` | Global default for the Avro bridge (built-in default: **on**). A per-file `recordbuf.avro` option overrides it. |
| `avro_native=on\|off` | `avroNative` | Run-wide switch for the Avro output (built-in default: **off**). Off generates a [wrapper](bindings.md#avro-wrappers) per message. On generates Avro's own `SpecificCompiler` classes plus a `<Name>AvroConverter` per message instead. There is no file option, because both modes claim the same class names; `avro` still turns the bridge on or off per file. |
| `graphql=on\|off` | `graphql` | Global default for the GraphQL bridge (built-in default: **off**). A per-file `recordbuf.graphql` option overrides it. |
| `grpc=on\|off` | `grpc` | Global default for [gRPC stubs](grpc.md) on files that declare a `service` (built-in default: **on**). A per-file `recordbuf.grpc` option overrides it. |
| `jsonschema=on\|off` | `jsonSchema` | Global default for the [JSON Schema bridge](json-schema.md) (built-in default: **off**). A per-file `recordbuf.json_schema` option overrides it. Needs the Jackson surface. |
| `jsonschema_version=latest\|2020-12` | `jsonSchemaVersion` | The JSON Schema spec version to emit (default: `latest`, the newest supported). |
| `native_image=on\|off` | `nativeImage` | [GraalVM native-image metadata](native-image.md) for the generated classes (built-in default: **off**; there is no file option). |
| `micronaut_serde=on\|off` | `micronautSerde` | **Experimental.** Shapes the generated Jackson surface for [Micronaut Serialization (micronaut-serde)](https://micronaut-projects.github.io/micronaut-serde/latest/guide/) instead of Jackson databind (built-in default: **off**; there is no file option, and it does nothing for a file with `recordbuf.jackson = false`). The records omit every `@JsonSerialize`/`@JsonDeserialize` with `using`, `contentUsing` or `keyUsing` and every `@JsonSetter(nulls = …)`, which Serde's annotation processor rejects, so temporals, `bytes`, 64-bit integers and the other proto3 JSON formats are whatever Serde does by default. Each message record gets a `@JsonClassDescription` so Serde introspects it without `@Serdeable`; `jsonExtras` loses its `@JsonIgnore`; the JSON creator's repeated and map parameters become `@Nullable`; and a oneof is written through per-member getters. It does not add Serde beans for the proto3 JSON rules (enums by number, `bytes` as base64, …): see the [Micronaut sample's SERDE.md]({{ repo_url }}/blob/main/samples/petstore-micronaut/SERDE{{ ".md" }}). |
| `avro_logical_types=on\|off` | `avroLogicalTypes` | Global default for [Avro logical types](options.md#avro-logical-types) on format fields (built-in default: **on**; `off` opts out). A per-file `recordbuf.avro_logical_types` option overrides it. |
| `view_prefix=<text>` / `view_suffix=<text>` | `viewPrefix` / `viewSuffix` | The global rule for naming [view interfaces](options.md#naming-the-view-interface): `<prefix><Message><suffix>` (built-in default: no prefix, suffix `View`). Each is resolved on its own, and an empty value (`view_suffix=`) means none. A file's `recordbuf.view_naming` member overrides it, and a view's own `name` overrides both. |
| `graphql_plain_types=<type>+<type>` | `graphqlPlainTypes` | Java types the GraphQL bridge keeps as `String` instead of giving them a scalar, joined with `+`. See [Opting out of a scalar](graphql.md#opting-out-of-a-scalar). |
