package bijnagte.recordbuf.plugin.types;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.types.WellKnownTypes.Kind;
import org.jspecify.annotations.Nullable;

/**
 * One protobuf <em>well-known type</em> (WKT) the generator knows: its canonical FQN, how it is
 * handled ({@link Kind}), the native Java type it resolves to, and (for a wrapper / bytes wrapper)
 * {@link #wire} &mdash; the scalar it frames on the wire. A constant is a registry row; {@link
 * WellKnownTypes#resolve} looks one up by type-URL.
 *
 * <p>The enum carries only data every format shares. What a format does with a constant stays in
 * that format's package, as a {@code switch} over the constants.
 *
 * <p>{@code nodeType} is the Jackson databind node type a field of this WKT resolves to on a {@code
 * recordbuf.jackson}-enabled file &mdash; set for the dynamic entries only ({@code Struct}/{@code
 * Value}/{@code ListValue}/{@code Any}/{@code NullValue}); every other classification resolves to
 * its {@link #javaType} regardless of the toggle.
 *
 * <p>{@code runtimeStem} names the {@code bijnagte.recordbuf.runtime.wkt.Wkt} method family of a
 * structured WKT ({@code timestamp}, {@code timestampSize}, {@code writeTimestamp}, {@code
 * parseTimestamp}); it is {@code null} for every other classification.
 *
 * <p>The {@code TypeRef} fields are immutable sealed records of the codegen AST, which Error Prone
 * cannot see because the interface carries no {@code @Immutable} annotation.
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum WellKnownType {
  TIMESTAMP("google.protobuf.Timestamp", TypeRefs.INSTANT, "Instant.EPOCH", "timestamp"),
  DURATION("google.protobuf.Duration", TypeRefs.DURATION, "Duration.ZERO", "duration"),
  FIELD_MASK("google.protobuf.FieldMask", TypeRefs.FIELD_MASK, "FieldMask.empty()", "fieldMask"),
  EMPTY("google.protobuf.Empty", TypeRefs.EMPTY, "Empty.INSTANCE", "empty"),

  BOOL_VALUE("google.protobuf.BoolValue", Kind.WRAPPER, TypeRef.BOOLEAN, WireScalar.BOOL),
  INT32_VALUE("google.protobuf.Int32Value", Kind.WRAPPER, TypeRef.INTEGER, WireScalar.INT32),
  UINT32_VALUE("google.protobuf.UInt32Value", Kind.WRAPPER, TypeRef.INTEGER, WireScalar.UINT32),
  INT64_VALUE("google.protobuf.Int64Value", Kind.WRAPPER, TypeRef.LONG, WireScalar.INT64),
  UINT64_VALUE("google.protobuf.UInt64Value", Kind.WRAPPER, TypeRef.LONG, WireScalar.UINT64),
  FLOAT_VALUE("google.protobuf.FloatValue", Kind.WRAPPER, TypeRef.FLOAT, WireScalar.FLOAT),
  DOUBLE_VALUE("google.protobuf.DoubleValue", Kind.WRAPPER, TypeRef.DOUBLE, WireScalar.DOUBLE),
  STRING_VALUE("google.protobuf.StringValue", Kind.WRAPPER, TypeRef.STRING, WireScalar.STRING),
  BYTES_VALUE("google.protobuf.BytesValue", Kind.BYTES_WRAPPER, TypeRefs.BYTES, WireScalar.BYTES),

  STRUCT("google.protobuf.Struct", TypeRefs.OBJECT_NODE),
  VALUE("google.protobuf.Value", TypeRefs.JSON_NODE),
  LIST_VALUE("google.protobuf.ListValue", TypeRefs.ARRAY_NODE),
  ANY("google.protobuf.Any", TypeRefs.JSON_NODE),
  NULL_VALUE("google.protobuf.NullValue", TypeRefs.NULL_NODE);

  private final String fqn;
  private final Kind kind;
  private final @Nullable TypeRef javaType;
  private final @Nullable WireScalar wire;
  private final @Nullable String zeroDefault;
  private final @Nullable TypeRef nodeType;
  private final @Nullable String runtimeStem;

  /** A structured WKT: a native type, a non-null zero default and a runtime method stem. */
  WellKnownType(String fqn, TypeRef javaType, String zeroDefault, String runtimeStem) {
    this.fqn = fqn;
    this.kind = Kind.STRUCTURED;
    this.javaType = javaType;
    this.wire = null;
    this.zeroDefault = zeroDefault;
    this.nodeType = null;
    this.runtimeStem = runtimeStem;
  }

  /** A wrapper or bytes wrapper: a boxed native type framed as one wire scalar. */
  WellKnownType(String fqn, Kind kind, TypeRef javaType, WireScalar wire) {
    this.fqn = fqn;
    this.kind = kind;
    this.javaType = javaType;
    this.wire = wire;
    this.zeroDefault = null;
    this.nodeType = null;
    this.runtimeStem = null;
  }

  /** A dynamic WKT: no native type, only the Jackson node type it resolves to. */
  WellKnownType(String fqn, TypeRef nodeType) {
    this.fqn = fqn;
    this.kind = Kind.DYNAMIC_UNSUPPORTED;
    this.javaType = null;
    this.wire = null;
    this.zeroDefault = null;
    this.nodeType = nodeType;
    this.runtimeStem = null;
  }

  /** The canonical protobuf FQN, e.g. {@code google.protobuf.Timestamp}. */
  public String fqn() {
    return fqn;
  }

  /** How this WKT's native type and wire framing are handled. */
  public Kind kind() {
    return kind;
  }

  /** The native Java type; {@code null} for a dynamic WKT. */
  public @Nullable TypeRef javaType() {
    return javaType;
  }

  /** The scalar a wrapper or bytes wrapper frames on the wire; {@code null} otherwise. */
  public @Nullable WireScalar wire() {
    return wire;
  }

  /**
   * The non-null zero value expression used as this WKT's record-field default and decode default.
   * Uses the field's resolved (imported) simple type name. Null when the field is {@code @Nullable}
   * instead.
   */
  public @Nullable String zeroDefault() {
    return zeroDefault;
  }

  /** The Jackson node type on a jackson-enabled file; {@code null} for a non-dynamic WKT. */
  public @Nullable TypeRef nodeType() {
    return nodeType;
  }

  /** The {@code Wkt} method stem of a structured WKT; {@code null} otherwise. */
  public @Nullable String runtimeStem() {
    return runtimeStem;
  }

  /** The {@code Wkt} method that encodes a structured WKT to bytes, e.g. {@code timestamp}. */
  public @Nullable String encodeMethod() {
    return runtimeStem;
  }

  /** The {@code Wkt} method that sizes a structured WKT, e.g. {@code timestampSize}. */
  public @Nullable String sizeMethod() {
    return runtimeStem == null ? null : runtimeStem + "Size";
  }

  /**
   * The {@code Wkt} method that writes a structured WKT to a stream, e.g. {@code writeTimestamp}.
   */
  public @Nullable String writeMethod() {
    return runtimeStem == null ? null : "write" + capitalize(runtimeStem);
  }

  /** The {@code Wkt} method that parses a structured WKT, e.g. {@code parseTimestamp}. */
  public @Nullable String parseMethod() {
    return runtimeStem == null ? null : "parse" + capitalize(runtimeStem);
  }

  /** Whether a reference to this WKT in a field fails loud at generation. */
  public boolean isDynamic() {
    return kind == Kind.DYNAMIC_UNSUPPORTED;
  }

  /**
   * Whether the record's field for this WKT holds a non-null zero value when absent (a structured /
   * empty WKT), as opposed to a {@code @Nullable} presence value (a wrapper / bytes wrapper).
   */
  public boolean hasZeroDefault() {
    return kind == Kind.STRUCTURED;
  }

  private static String capitalize(String s) {
    return Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }
}
