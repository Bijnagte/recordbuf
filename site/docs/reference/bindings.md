# Bindings

- **Protobuf wire.** Always on. The codec is byte-identical to protobuf-java 4.36.2, and
  `runtime.ProtobufMarshaller` adapts any record to a gRPC-style marshaller.
- **gRPC.** Default on for files that declare a `service`. Each service gets a `<Service>Grpc`
  class (server base class, blocking and async stubs) over the records, served by
  `recordbuf-grpc`. See [gRPC stubs](grpc.md).
- **protobuf-java interop.** Turned on per message with `protobuf_java`. `Sub.Interop.from(x)` / `Sub.Interop.to(r)`
  convert field by field, including oneofs.
- **Avro.** Default on. For each message it emits a `.avsc` schema and a generated **wrapper**,
  `SubAvro`, in the message's proto package: a specific record that wraps the record and writes and
  reads it directly on Avro's encoder and decoder. The Avro output is a *structural* mapping: maps,
  oneofs (unions), nested messages, enums and `uint64` map structurally, and the unknown-field carrier
  travels as an `unknownFields` array, so unknown fields survive an Avro round trip. See
  [Avro wrappers](#avro-wrappers) below.
- **JSON (Jackson 3).** Default on. Adds `@JsonProperty` wire names, keeps unknown JSON properties
  in a `jsonExtras` map (JSON only: never written to the wire), flattens oneofs with a `<oneofName>` discriminator, and
  (de)serializes temporal fields per `jackson_format`. Generated records need no module
  registration (each field carries its own (de)serializer annotations): use a plain `JsonMapper`.
  Each record reads JSON through a public static `@JsonCreator`, `fromJson`, which takes the proto fields,
  each oneof's discriminator and one parameter per oneof member, and no carrier: unknown properties reach
  `jsonExtras` through its any-setter, after the creator has run.
  Your own classes holding `Bytes`, `FieldMask` or `Empty` need
  `JsonMapper.builder().findAndAddModules()` (Jackson 3 discovery is opt-in) or `addModule(new
  RecordbufJsonModule())`. A `FieldMask` is a JSON array of lowerCamel paths, and
  `JsonFieldMaskFilter` projects a JSON tree onto a mask.

- **GraphQL.** Off by default. For each enabled file it emits a `.graphqls` schema and a wiring class for graphql-java, served by `recordbuf-graphql`. It needs the Jackson surface. See [GraphQL bridge](graphql.md).

## Avro wrappers

With the Avro bridge on (the default), each message gets `<protoPackage>.<Name>Avro`, named exactly as
its Avro schema names the record. It extends `bijnagte.recordbuf.avro.wrapper.RecordWrapper`, which
extends Avro's `SpecificRecordBase`, and the generated record itself gains nothing Avro-specific.

```java
SubAvro avro = SubAvro.of(sub);                 // wrap a record
Sub back = avro.record();                       // unwrap it

ByteBuffer bytes = avro.toByteBuffer();         // single-object encoding
Sub decoded = SubAvro.fromByteBuffer(bytes).record();

SubAvro.getEncoder();                           // the BinaryMessageEncoder and
SubAvro.getDecoder();                           // BinaryMessageDecoder for this class
SubAvro.createDecoder(schemaStore);             // a decoder that finds writer schemas in a SchemaStore
Schema schema = SubAvro.getClassSchema();
```

A wrapper works anywhere Avro takes a specific record: `SpecificDatumWriter`, `SpecificDatumReader`,
`DataFileWriter` and `DataFileReader`, and the Confluent and Apicurio serdes. Its schema, record names
and namespaces are the ones the earlier `SpecificCompiler` classes had, so the bytes (single-object
encoding included, whose header holds the schema's fingerprint) are identical to what those classes
wrote.

**Fast path.** Each wrapper has its own Avro model with custom coders on. A writer or reader built from
the class (`new SpecificDatumWriter<>(SubAvro.class)`, or from its schema, the way the serdes do) takes
that model, so the wrapper writes the record straight to the encoder and reads straight into the
record's builder, with no intermediate copy. Code that uses Avro's default model, such as
`SpecificData.get()`, takes the indexed `get` and `put` path instead, which produces the same bytes.

**Shared records.** Records that are not messages (the unknown-field entry, the oneof value record,
the dynamic well-known-type envelope, map pair entries, and the `bijnagte.recordbuf.avro.wkt`
`Duration` and `Empty`) get small generated carrier classes, so Avro can find them by name. You never
use one directly.

**Trusting the package.** Avro refuses to instantiate a class it was not told to trust. Trust the
proto package, which is the Avro namespace and the package the wrappers and carriers are generated
into: not the `java_package` and not the `package_suffix` package (`.rec` by default), which hold the
records. Also trust `bijnagte.recordbuf.avro.wkt` if you use `Duration` or `Empty`, with
`-Dorg.apache.avro.SERIALIZABLE_PACKAGES=<package>[,<package>]` or `ClassSecurityValidator.setGlobal(...)`.
This is the same requirement the earlier classes had.

**Cross-package graphs.** A message may refer to a message from another proto package: the wrappers of
both packages are generated. A graph that cannot be mapped fails generation with an error naming the
file and the message, instead of silently producing no Avro output. A oneof with two cases of the same
message type gets a dedicated value record for that oneof.

### Native mode

`avro_native=on` (plugin parameter; `--avro-native` on the [command line](../setup/cli.md);
`avroNative = true` in the [Gradle plugin](../setup/gradle.md)) switches the whole run to Avro's own
classes: the `SpecificCompiler` output `SubAvro`, plus a `SubAvroConverter` (`toRecord` /
`fromRecord`) next to the record. The wire output is identical. The switch is run-wide and has no file
option, because a wrapper and a native class would claim the same name; the per-file `avro` option
still turns the bridge on or off. See [Plugin parameters](plugin-parameters.md).

### Migrating from the converters

| Before | Now |
|---|---|
| `SubAvroConverter.fromRecord(r)` | `SubAvro.of(r)` |
| `SubAvroConverter.toRecord(a)` | `a.record()` |
| `a.toByteBuffer()`, `SubAvro.fromByteBuffer(b)` | the same calls, on the wrapper |

Or set `avroNative = true` to keep the previous classes and converters.

Throughput of the wrappers against the converter path and native Avro classes is recorded in
[`benchmarks/results/avro-wrappers.md`]({{ repo_url }}/blob/main/benchmarks/results/avro-wrappers.md).
