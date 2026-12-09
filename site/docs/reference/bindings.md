# Bindings

- **Protobuf wire.** Always on. The codec is byte-identical to protobuf-java 4.36.2, and
  `runtime.ProtobufMarshaller` adapts any record to a gRPC-style marshaller.
- **gRPC.** Default on for files that declare a `service`. Each service gets a `<Service>Grpc`
  class (server base class, blocking and async stubs) over the records, served by
  `recordbuf-grpc`. See [gRPC stubs](grpc.md).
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
  Each record reads JSON through a public static `@JsonCreator`, `fromJson`, which takes the proto fields,
  each oneof's discriminator and one parameter per oneof member, and no carrier: unknown properties reach
  `jsonExtras` through its any-setter, after the creator has run.
  Your own classes holding `Bytes`, `FieldMask` or `Empty` need
  `JsonMapper.builder().findAndAddModules()` (Jackson 3 discovery is opt-in) or `addModule(new
  RecordbufJsonModule())`. A `FieldMask` is a JSON array of lowerCamel paths, and
  `JsonFieldMaskFilter` projects a JSON tree onto a mask.

- **GraphQL.** Off by default. For each enabled file it emits a `.graphqls` schema and a wiring class for graphql-java, served by `recordbuf-graphql`. It needs the Jackson surface. See [GraphQL bridge](graphql.md).
