package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import java.util.Objects;
import org.apache.avro.Schema;

/**
 * The {@link ValueCoder} of every kind of value, and the choice of one for a field: scalars
 * (including a {@code uint64} as the {@code long} with its bits), strings and format fields, enums,
 * bytes, the well-known types, logical-typed format fields, the dynamic-WKT envelope and nested
 * messages. The value semantics are those of {@link AvroConverterSourceMapping}; the wire calls are
 * the ones Avro's generic writer makes for the same schema.
 */
final class ValueCoders {

  private static final TypeRef UUID = TypeRef.of("java.util.UUID");

  private ValueCoders() {}

  // ---- the choice ----

  /**
   * The coder of one value of a regular field: the field itself, or an element of a repeated one.
   *
   * @param f the field
   * @param valueType the Java type of one value
   * @param logical whether a format field of a type with an Avro logical type is that logical type
   */
  static ValueCoder of(Field f, TypeRef valueType, AvroRegistry registry, boolean logical) {
    if (registry.isEnvelopeField(f)) {
      return envelope(f, registry);
    }
    WellKnownType wkt = AvroSchemaGenerator.typeUrlIfWkt(f);
    if (wkt != null) {
      return wellKnown(wkt);
    }
    return switch (f.shape()) {
      case FieldShape.Scalar scalar -> {
        AvroLogicalTypes.Mapping mapping = logical ? registry.logicalOf(f) : null;
        yield mapping != null
            ? logicalOf(Objects.requireNonNull(scalar.formatJavaType()))
            : scalar(scalar);
      }
      case FieldShape.Enum _ -> new EnumName(valueType);
      case FieldShape.Message(String protoFqn) -> message(protoFqn, registry);
      case FieldShape.Wkt(WellKnownType wkt2) ->
          throw new AvroUnsupportedException(
              wkt2.fqn(), "no Avro mapping for this well-known type");
      case FieldShape.Map _ ->
          throw new IllegalStateException("field " + f.name() + " is a map, not a value");
    };
  }

  /** The coder of a map key or value. */
  static ValueCoder ofMapElement(
      FieldShape.ElementShape shape, TypeRef valueType, AvroRegistry registry) {
    return switch (shape) {
      case FieldShape.Scalar scalar -> scalar(scalar);
      case FieldShape.Enum _ -> new EnumName(valueType);
      case FieldShape.Message(String protoFqn) -> message(protoFqn, registry);
      // The converter has no conversion for a well-known type map value either.
      case FieldShape.Wkt(WellKnownType wkt) ->
          throw new AvroUnsupportedException(
              wkt.fqn(), "a map value of a well-known type has no Avro mapping");
    };
  }

  /**
   * The coder of a oneof member that rides the shared value wrapper: an enum as its number, every
   * other member as the Avro value of its shape (a format field stays a string).
   */
  static ValueCoder ofRider(Field member, AvroRegistry registry) {
    if (member.shape() instanceof FieldShape.Enum) {
      return new EnumNumber(member.type());
    }
    return of(member, member.type(), registry, false);
  }

  private static ValueCoder scalar(FieldShape.Scalar scalar) {
    String format = scalar.formatJavaType();
    if (format != null) {
      return new Format(TypeRef.of(format));
    }
    return switch (scalar.proto()) {
      case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> Primitive.INT;
      case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> Primitive.LONG;
      case FLOAT -> Primitive.FLOAT;
      case DOUBLE -> Primitive.DOUBLE;
      case BOOL -> Primitive.BOOLEAN;
      case STRING -> Text.INSTANCE;
      case BYTES -> BytesValue.INSTANCE;
    };
  }

  private static ValueCoder logicalOf(String javaType) {
    return switch (javaType) {
      case "java.time.LocalDate" -> Date.INSTANCE;
      case "java.time.LocalTime" -> Time.INSTANCE;
      case "java.time.LocalDateTime" -> DateTime.INSTANCE;
      case "java.time.Instant" -> Timestamp.EXACT;
      case "java.util.UUID" -> Uuid.INSTANCE;
      default -> throw new IllegalStateException(javaType + " has no Avro logical type");
    };
  }

  private static ValueCoder wellKnown(WellKnownType wkt) {
    return switch (wkt) {
      case TIMESTAMP -> Timestamp.TRUNCATING;
      case DURATION -> WellKnownDuration.INSTANCE;
      case EMPTY -> WellKnownEmpty.INSTANCE;
      case FIELD_MASK -> FieldMaskValue.INSTANCE;
      case INT32_VALUE, UINT32_VALUE -> Primitive.INT;
      case INT64_VALUE, UINT64_VALUE -> Primitive.LONG;
      case FLOAT_VALUE -> Primitive.FLOAT;
      case DOUBLE_VALUE -> Primitive.DOUBLE;
      case BOOL_VALUE -> Primitive.BOOLEAN;
      case STRING_VALUE -> Text.INSTANCE;
      case BYTES_VALUE -> BytesValue.INSTANCE;
      case STRUCT, VALUE, LIST_VALUE, ANY, NULL_VALUE ->
          throw new AvroUnsupportedException(wkt.fqn(), "no Avro mapping for this type");
    };
  }

  private static ValueCoder envelope(Field f, AvroRegistry registry) {
    String namespace = registry.namespaceOfField(f);
    WellKnownType wkt = ((FieldShape.Wkt) f.shape()).wkt();
    return new Envelope(
        wkt.fqn(),
        Objects.requireNonNull(wkt.nodeType()),
        fullName(namespace, registry.dynamicWktEntryName(namespace)),
        TypeRef.named(namespace, registry.dynamicWktEntryName(namespace)));
  }

  private static ValueCoder message(String protoFqn, AvroRegistry registry) {
    Message target = registry.messageOf(protoFqn);
    String name = registry.nameOf(protoFqn);
    String namespace = registry.namespaceOf(protoFqn);
    if (target == null || name == null || namespace == null) {
      throw new AvroUnsupportedException(protoFqn, "unresolvable message reference");
    }
    return new MessageValue(TypeRef.named(namespace, name), fullName(namespace, name));
  }

  /**
   * The expression that reads one record branch of a oneof's {@code value} union in the form the
   * oneof's {@code pickOf} takes it: a message as its record, a {@code Duration} and an {@code
   * Empty} as their runtime values, the envelope as the envelope record.
   */
  static RawExpr decodedBranch(Schema record, AvroRegistry registry) {
    String fullName = record.getFullName();
    if (fullName.equals(AvroSchemaGenerator.WKT_NAMED_NAMESPACE + ".Duration")) {
      return WellKnownDuration.INSTANCE.read();
    }
    if (fullName.equals(AvroSchemaGenerator.WKT_NAMED_NAMESPACE + ".Empty")) {
      return WellKnownEmpty.INSTANCE.read();
    }
    for (String fqn : registry.protoFqns()) {
      String name = registry.nameOf(fqn);
      String namespace = registry.namespaceOf(fqn);
      if (name != null && namespace != null && fullName(namespace, name).equals(fullName)) {
        return message(fqn, registry).read();
      }
    }
    String namespace = record.getNamespace() == null ? "" : record.getNamespace();
    if (registry.hasEnvelopeIn(namespace)
        && fullName(namespace, registry.dynamicWktEntryName(namespace)).equals(fullName)) {
      return J.raw("@T0.readEnvelope(in)", AvroTypes.WRAPPER_WIRE);
    }
    throw new AvroUnsupportedException(fullName, "a oneof value branch with no wrapper coder");
  }

  /** The Avro full name of a record. */
  static String fullName(String namespace, String name) {
    return namespace.isEmpty() ? name : namespace + "." + name;
  }

  private static RawExpr call(TypeRef owner, String method, RawExpr value) {
    return J.raw("@T0.@N1(@E2)", owner, method, value);
  }

  // ---- the values ----

  /** An {@code int}, {@code long}, {@code float}, {@code double} or {@code boolean}. */
  enum Primitive implements ValueCoder {
    INT("Int", "int"),
    LONG("Long", "long"),
    FLOAT("Float", "float"),
    DOUBLE("Double", "double"),
    BOOLEAN("Boolean", "boolean");

    private final String method;
    private final String branch;

    Primitive(String method, String branch) {
      this.method = method;
      this.branch = branch;
    }

    /** The zero literal, which initializes a map pair's key before its fields are read. */
    RawExpr zero() {
      return switch (this) {
        case INT -> J.raw("0");
        case LONG -> J.raw("0L");
        case FLOAT -> J.raw("0.0F");
        case DOUBLE -> J.raw("0.0");
        case BOOLEAN -> J.raw("false");
      };
    }

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.@N0(@E1)", "write" + method, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("in.@N0()", "read" + method);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return value;
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return this == BOOLEAN
          ? J.raw("(Boolean) @E0", datum)
          : J.raw("((Number) @E0).@N1()", datum, branch + "Value");
    }

    @Override
    public String branch() {
      return branch;
    }

    @Override
    public boolean identityToAvro() {
      return true;
    }
  }

  /** A string. */
  enum Text implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.writeString(@E0)", value);
    }

    @Override
    public RawExpr read() {
      return J.raw("in.readString()");
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return value;
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "string", datum);
    }

    @Override
    public String branch() {
      return "string";
    }

    @Override
    public boolean identityToAvro() {
      return true;
    }
  }

  /** A string field whose record component is a named Java type, through the format registry. */
  record Format(TypeRef type) implements ValueCoder {

    @Override
    public Element write(RawExpr value) {
      return J.expr("@T0.writeFormat(out, @T1.class, @E2)", AvroTypes.WRAPPER_WIRE, type, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.readFormat(in, @T1.class)", AvroTypes.WRAPPER_WIRE, type);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return J.raw("@T0.format(@T1.class).format(@E2)", TypeRefs.FORMAT_REGISTRY, type, value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return J.raw(
          "@T0.format(@T1.class).parse(@T2.string(@E3))",
          TypeRefs.FORMAT_REGISTRY,
          type,
          AvroTypes.WRAPPER_VALUES,
          datum);
    }

    @Override
    public String branch() {
      return "string";
    }
  }

  /** An enum written as its constant's name; an unknown name reads as the first constant. */
  record EnumName(TypeRef type) implements ValueCoder {

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.writeString(@E0.name())", value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.enumByName(@T1.values(), in.readString())", AvroTypes.WRAPPER_VALUES, type);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return J.raw("@E0.name()", value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return J.raw(
          "@T0.enumByName(@T1.values(), @T0.string(@E2))", AvroTypes.WRAPPER_VALUES, type, datum);
    }

    /** The first constant, the proto3 default a null component writes. */
    RawExpr firstConstant() {
      return J.raw("@T0.firstConstant(@T1.values())", AvroTypes.WRAPPER_VALUES, type);
    }

    @Override
    public String branch() {
      return "string";
    }
  }

  /** An enum written as its number, as a oneof member of the shared value wrapper has it. */
  record EnumNumber(TypeRef type) implements ValueCoder {

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.writeInt(@E0.getNumber())", value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.forNumber(in.readInt())", type);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return J.raw("@E0.getNumber()", value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return J.raw("@T0.forNumber(((Number) @E1).intValue())", type, datum);
    }

    @Override
    public String branch() {
      return "int";
    }
  }

  /** Bytes. */
  enum BytesValue implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr("@T0.writeBytes(out, @E1)", AvroTypes.WRAPPER_WIRE, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.readBytes(in)", AvroTypes.WRAPPER_WIRE);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return call(AvroTypes.WRAPPER_VALUES, "byteBuffer", value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "bytes", datum);
    }

    @Override
    public String branch() {
      return "bytes";
    }
  }

  /**
   * An {@code Instant} as {@code timestamp-micros}. A well-known {@code Timestamp} drops the
   * nanosecond remainder; an {@code Instant} format field rejects it.
   */
  enum Timestamp implements ValueCoder {
    TRUNCATING("timestampMicros"),
    EXACT("instantMicros");

    private final String micros;

    Timestamp(String micros) {
      this.micros = micros;
    }

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.writeLong(@T0.@N1(@E2))", AvroTypes.WRAPPER_VALUES, micros, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.instant(in.readLong())", AvroTypes.WRAPPER_VALUES);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return call(AvroTypes.WRAPPER_VALUES, micros, value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "instant", datum);
    }

    @Override
    public String branch() {
      return "long";
    }
  }

  /** A {@code LocalDate} as {@code date}. */
  enum Date implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.writeInt(@T0.epochDay(@E1))", AvroTypes.WRAPPER_VALUES, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.localDate(in.readInt())", AvroTypes.WRAPPER_VALUES);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return call(AvroTypes.WRAPPER_VALUES, "epochDay", value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "localDate", datum);
    }

    @Override
    public String branch() {
      return "int";
    }
  }

  /** A {@code LocalTime} as {@code time-micros}. */
  enum Time implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.writeLong(@T0.timeMicros(@E1))", AvroTypes.WRAPPER_VALUES, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.localTime(in.readLong())", AvroTypes.WRAPPER_VALUES);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return call(AvroTypes.WRAPPER_VALUES, "timeMicros", value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "localTime", datum);
    }

    @Override
    public String branch() {
      return "long";
    }
  }

  /** A {@code LocalDateTime} as {@code local-timestamp-micros}. */
  enum DateTime implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.writeLong(@T0.dateTimeMicros(@E1))", AvroTypes.WRAPPER_VALUES, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.localDateTime(in.readLong())", AvroTypes.WRAPPER_VALUES);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return call(AvroTypes.WRAPPER_VALUES, "dateTimeMicros", value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "localDateTime", datum);
    }

    @Override
    public String branch() {
      return "long";
    }
  }

  /** A {@code UUID} as {@code uuid}, a string. */
  enum Uuid implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr("out.writeString(@E0.toString())", value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.fromString(in.readString())", UUID);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return J.raw("@E0.toString()", value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "uuid", datum);
    }

    @Override
    public String branch() {
      return "string";
    }
  }

  /** A well-known {@code Duration} as the {@code {seconds, nanos}} record, with the floor pair. */
  enum WellKnownDuration implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr("@T0.writeDuration(out, @E1)", AvroTypes.WRAPPER_WIRE, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.readDuration(in)", AvroTypes.WRAPPER_WIRE);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return J.raw("new @T0(@E1.toSeconds(), @E1.toNanosPart())", carrier("Duration"), value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "duration", datum);
    }

    @Override
    public String branch() {
      return AvroSchemaGenerator.WKT_NAMED_NAMESPACE + ".Duration";
    }
  }

  /** A well-known {@code Empty} as the record with no fields. */
  enum WellKnownEmpty implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr("@T0.writeEmpty(out)", AvroTypes.WRAPPER_WIRE);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.readEmpty(in)", AvroTypes.WRAPPER_WIRE);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return J.raw("new @T0()", carrier("Empty"));
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(AvroTypes.WRAPPER_VALUES, "empty", datum);
    }

    @Override
    public String branch() {
      return AvroSchemaGenerator.WKT_NAMED_NAMESPACE + ".Empty";
    }

    @Override
    public boolean usesValue() {
      return false;
    }
  }

  /**
   * A well-known {@code FieldMask}, its paths joined by commas. An empty mask is the empty string,
   * so it stays apart from an absent one (the null branch).
   */
  enum FieldMaskValue implements ValueCoder {
    INSTANCE;

    @Override
    public Element write(RawExpr value) {
      return J.expr(
          "out.writeString(@T0.fieldMaskToAvro(@E1.paths()))", TypeRefs.WKT_AVRO_BRIDGE, value);
    }

    @Override
    public RawExpr read() {
      return J.raw(
          "@T0.of(@T1.fieldMaskFromAvro(in.readString()))",
          TypeRefs.FIELD_MASK,
          TypeRefs.WKT_AVRO_BRIDGE);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return J.raw("@T0.fieldMaskToAvro(@E1.paths())", TypeRefs.WKT_AVRO_BRIDGE, value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return J.raw("@T0.fieldMask(@E1)", AvroTypes.WRAPPER_VALUES, datum);
    }

    @Override
    public String branch() {
      return "string";
    }

    /**
     * An empty mask is written as the empty string, but data an older writer produced holds it as
     * null, so a reader keeps accepting null and reads it as the empty mask.
     */
    @Override
    public boolean mayBeAbsent() {
      return true;
    }

    @Override
    public RawExpr absentElement() {
      return J.raw("@T0.empty()", TypeRefs.FIELD_MASK);
    }
  }

  /** A dynamic well-known type: the Jackson node as the shared envelope record of its namespace. */
  record Envelope(String wktFqn, TypeRef nodeType, String branch, TypeRef carrier)
      implements ValueCoder {

    @Override
    public Element write(RawExpr value) {
      return J.expr(
          "@T0.writeEnvelope(out, @T1.json(@T2.contentType(@S3, @E4), @T2.payload(@E4).jsonText()))",
          AvroTypes.WRAPPER_WIRE,
          AvroTypes.DYNAMIC_ENVELOPE,
          TypeRefs.DYNAMIC_WKT,
          wktFqn,
          value);
    }

    @Override
    public RawExpr read() {
      return node(J.raw("@T0.readEnvelope(in)", AvroTypes.WRAPPER_WIRE));
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return J.raw(
          "new @T0(@S1, @T2.contentType(@S3, @E4), @T2.payload(@E4).jsonText())",
          carrier,
          "json",
          TypeRefs.DYNAMIC_WKT,
          wktFqn,
          value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return node(call(AvroTypes.WRAPPER_VALUES, "envelope", datum));
    }

    private RawExpr node(RawExpr envelope) {
      RawExpr parse =
          J.raw(
              "@T0.node(@T1.of(@E2.payload()))",
              TypeRefs.DYNAMIC_WKT,
              TypeRefs.JSON_PAYLOAD,
              envelope);
      return nodeType.equals(TypeRefs.JSON_NODE) ? parse : J.raw("(@T0) @E1", nodeType, parse);
    }
  }

  /** A nested message: its own wrapper writes and reads it inline. */
  record MessageValue(TypeRef wrapper, String branch) implements ValueCoder {

    @Override
    public Element write(RawExpr value) {
      return J.expr("@T0.write(@E1, out)", wrapper, value);
    }

    @Override
    public RawExpr read() {
      return J.raw("@T0.read(in)", wrapper);
    }

    @Override
    public RawExpr toAvro(RawExpr value) {
      return call(wrapper, "of", value);
    }

    @Override
    public RawExpr fromAvro(RawExpr datum) {
      return call(wrapper, "recordOf", datum);
    }
  }

  /** The generated carrier class of a well-known named record. */
  private static TypeRef carrier(String name) {
    return TypeRef.named(AvroSchemaGenerator.WKT_NAMED_NAMESPACE, name);
  }

  /** The scalar a map pair's key holds, as the coder of its primitive. */
  static Primitive pairKey(ProtoScalar key) {
    return switch (key) {
      case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> Primitive.INT;
      case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> Primitive.LONG;
      case BOOL -> Primitive.BOOLEAN;
      case FLOAT, DOUBLE, STRING, BYTES ->
          throw new IllegalStateException("a " + key + " is not a pair-entry key");
    };
  }
}
