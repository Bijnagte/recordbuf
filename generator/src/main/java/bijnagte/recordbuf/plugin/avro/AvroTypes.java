package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.source.TypeRef;

/** The runtime and Avro types the generated wrapper and carrier classes name. */
final class AvroTypes {

  static final TypeRef.Named RECORD_WRAPPER =
      TypeRef.named("bijnagte.recordbuf.avro.wrapper", "RecordWrapper");
  static final TypeRef WRAPPER_WIRE = TypeRef.of("bijnagte.recordbuf.avro.wrapper.WrapperWire");
  static final TypeRef WRAPPER_VALUES = TypeRef.of("bijnagte.recordbuf.avro.wrapper.WrapperValues");
  static final TypeRef WRAPPER_MODEL = TypeRef.of("bijnagte.recordbuf.avro.wrapper.WrapperModel");
  static final TypeRef DYNAMIC_ENVELOPE =
      TypeRef.of("bijnagte.recordbuf.avro.wrapper.DynamicEnvelope");

  static final TypeRef SCHEMA = TypeRef.of("org.apache.avro.Schema");
  static final TypeRef SCHEMA_FIELD = TypeRef.of("org.apache.avro.Schema$Field");
  static final TypeRef JSON_SCHEMA_PARSER = TypeRef.of("org.apache.avro.JsonSchemaParser");
  static final TypeRef AVRO_TYPE_EXCEPTION = TypeRef.of("org.apache.avro.AvroTypeException");
  static final TypeRef ENCODER = TypeRef.of("org.apache.avro.io.Encoder");
  static final TypeRef RESOLVING_DECODER = TypeRef.of("org.apache.avro.io.ResolvingDecoder");
  static final TypeRef INDEXED_RECORD = TypeRef.of("org.apache.avro.generic.IndexedRecord");
  static final TypeRef SPECIFIC_DATA = TypeRef.of("org.apache.avro.specific.SpecificData");
  static final TypeRef SPECIFIC_RECORD_BASE =
      TypeRef.of("org.apache.avro.specific.SpecificRecordBase");
  static final TypeRef.Named BINARY_MESSAGE_ENCODER =
      TypeRef.named("org.apache.avro.message", "BinaryMessageEncoder");
  static final TypeRef.Named BINARY_MESSAGE_DECODER =
      TypeRef.named("org.apache.avro.message", "BinaryMessageDecoder");
  static final TypeRef SCHEMA_STORE = TypeRef.of("org.apache.avro.message.SchemaStore");

  static final TypeRef IO_EXCEPTION = TypeRef.of("java.io.IOException");
  static final TypeRef NULL_MARKED = TypeRef.of("org.jspecify.annotations.NullMarked");

  /** The runtime {@code Empty} value and the generated {@code Empty} record are told apart. */
  static final TypeRef RUNTIME_EMPTY = TypeRef.of("bijnagte.recordbuf.runtime.Empty");

  private AvroTypes() {}
}
