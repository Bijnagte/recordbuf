---
icon: material/link
---
#:material-link: Bindings

What each format adds to a record, and where its rules are.

| Format | Generated | Default | Runtime | Rules |
|---|---|---|---|---|
| Protobuf wire | a codec in each record | always | `recordbuf-runtime` | [Generated output](generated-output.md) |
| protobuf-java interop | an `Interop` converter in each record | off: `proto_mode` `native` or `both` | `recordbuf-runtime` | [Coming from protobuf-java](../guides/protobuf-java.md) |
| JSON | Jackson 3 annotations on the record | on | `recordbuf-json` | [below](#json) |
| JSON Schema | a `.schema.json` per file, with output and input definitions | off | none | [JSON Schema bridge](json-schema.md) |
| Avro | a `.avsc` schema and an `<Name>Avro` wrapper per message | on | `recordbuf-avro` | [Avro wrappers](avro.md) |
| GraphQL | a `.graphqls` schema and a wiring class per file | off | `recordbuf-graphql` | [GraphQL bridge](graphql.md) |
| gRPC | a `<Service>Grpc` class per service: server base class, blocking and async stubs | on, for a file with a `service` | `recordbuf-grpc` | [gRPC stubs](grpc.md) |

The [plugin parameters](plugin-parameters.md) turn a format on or off for a run, and the
[file options](options.md) for one file. GraphQL and JSON Schema need the Jackson surface.

## What each format keeps

| | Protobuf wire | JSON | Avro |
|---|---|---|---|
| Shape | protobuf's | flat: a oneof is a `<oneofName>` discriminator and its member, and views are flattened | structural: nested records, a oneof is a union |
| Wire fields the schema does not know | kept in `unknownFields` | not written | kept, as an `unknownFields` array |
| JSON properties the schema does not know | not written | kept in `jsonExtras` | not written |

The codec is byte-identical to protobuf-java {{ protobuf_version }}, and `runtime.ProtobufMarshaller` adapts any record to a
gRPC-style marshaller.

## JSON

[JSON](../features/json.md) shows the generated surface and the JSON it produces. The rules:

- **Names.** Each component has a `@JsonProperty` with its JSON name.
- **`Timestamp` and `Duration`** are ISO-8601 text, such as `2026-01-02T03:04:05Z` and `PT1.5S`, and only that reads.
- **Oneofs** have one of [two styles](../features/json.md#inline-oneof-members): a set message member is a property beside the
  discriminator, or its fields are.
- **`FieldMask`** is a JSON array of lowerCamel paths, and `JsonFieldMaskFilter` projects a JSON tree onto a mask.
- **No module for generated records.** Each field carries its own serializer annotations, so a plain
  `JsonMapper` works. Your own classes holding `Bytes`, `FieldMask` or `Empty` need the module:

```java
JsonMapper mapper = JsonMapper.builder().addModule(new RecordbufJsonModule()).build();
// or .findAndAddModules(), since Jackson 3 discovers modules only when asked
```
