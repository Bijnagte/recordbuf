# Plugin parameters

Pass these as comma-separated `key=value` pairs, e.g. `--recordbuf_out=package_suffix=.rec,avro=off:src/main/java`.

| Parameter | Effect |
|---|---|
| `package_suffix=.rec` | Appends a suffix to every file's Java package, so records can live next to protobuf-java classes generated from the same `.proto`. |
| `avro=on\|off` | Global default for the Avro bridge (built-in default: **on**). A per-file `recordbuf.avro` option overrides it. |
| `graphql=on\|off` | Global default for the GraphQL bridge (built-in default: **off**). A per-file `recordbuf.graphql` option overrides it. |
| `grpc=on\|off` | Global default for [gRPC stubs](grpc.md) on files that declare a `service` (built-in default: **on**). A per-file `recordbuf.grpc` option overrides it. |
| `jsonschema=on\|off` | Global default for the [JSON Schema bridge](json-schema.md) (built-in default: **off**). A per-file `recordbuf.json_schema` option overrides it. Needs the Jackson surface. |
| `jsonschema_version=latest\|2020-12` | The JSON Schema spec version to emit (default: `latest`, the newest supported). |
| `native_image=on\|off` | [GraalVM native-image metadata](native-image.md) for the generated classes (built-in default: **off**; there is no file option). |
| `micronaut_serde=on\|off` | **Experimental.** Shapes the generated Jackson surface for [Micronaut Serialization (micronaut-serde)](https://micronaut-projects.github.io/micronaut-serde/latest/guide/) instead of Jackson databind (built-in default: **off**; there is no file option, and it does nothing for a file with `recordbuf.jackson = false`). The records omit every `@JsonSerialize`/`@JsonDeserialize` with `using`, `contentUsing` or `keyUsing` and every `@JsonSetter(nulls = …)`, which Serde's annotation processor rejects, so temporals, `bytes`, 64-bit integers and the other proto3 JSON formats are whatever Serde does by default. Each message record gets a `@JsonClassDescription` so Serde introspects it without `@Serdeable`; `jsonExtras` loses its `@JsonIgnore`; the JSON creator's repeated and map parameters become `@Nullable`; and a oneof is written through per-member getters. It does not add Serde beans for the proto3 JSON rules (enums by number, `bytes` as base64, …): see the [Micronaut sample's SERDE.md]({{ repo_url }}/blob/main/samples/petstore-micronaut/SERDE.md). |
| `avro_logical_types=on\|off` | Global default for [Avro logical types](options.md#avro-logical-types) on format fields (built-in default: **on**; `off` opts out). A per-file `recordbuf.avro_logical_types` option overrides it. |
| `view_prefix=<text>` / `view_suffix=<text>` | The global rule for naming [view interfaces](options.md#naming-the-view-interface): `<prefix><Message><suffix>` (built-in default: no prefix, suffix `View`). Each is resolved on its own, and an empty value (`view_suffix=`) means none. A file's `recordbuf.view_naming` member overrides it, and a view's own `name` overrides both. |
| `graphql_plain_types=<type>+<type>` | Java types the GraphQL bridge keeps as `String` instead of giving them a scalar, joined with `+`. See [Opting out of a scalar](graphql.md#opting-out-of-a-scalar). |
