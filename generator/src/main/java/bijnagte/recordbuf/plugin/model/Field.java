package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import io.soabase.recordbuilder.core.RecordBuilder;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view of a single protobuf field. It holds no protobuf classes, so the writers do not
 * depend on them.
 *
 * @param name proto field name (snake_case)
 * @param javaName java field name (from {@code (java_name)} option, else camelCased)
 * @param number field tag
 * @param label optional / required / repeated
 * @param shape what one value of the field is: a scalar, enum, generated message, well-known type
 *     or map. The label stays separate, so a repeated field has the shape of one element and a map
 *     is never repeated. A format field ({@code recordbuf.java_type}, {@code key_java_type}, {@code
 *     value_java_type}) carries its Java type inside the {@link FieldShape.Scalar}. A map's entry
 *     message name is not stored: no reader needs it
 * @param type the field's Java type as a {@link TypeRef}: a primitive/boxed scalar, a {@code
 *     List<T>}/{@code Map<K,V>} for repeated/map fields, the referenced record/enum's fully-typed
 *     {@link TypeRef.Named} (the class the field comes from), or a well-known type's native Java
 *     type
 * @param proto3Optional the raw {@code optional} keyword flag, used (with the kind/label) to decide
 *     presence — see {@link #isNullable()}
 * @param defaultValue textual default (only meaningful for proto2 optionals and for map/scalar
 *     defaults)
 * @param comment the field's own leading doc comment, if captured
 * @param deprecated {@code option deprecated = true} on the field (rendered as a bare
 *     {@code @Deprecated} on the record component)
 * @param unpacked {@code [packed = false]} on a repeated numeric scalar or enum field: the encoder
 *     writes one tagged element each instead of the packed group (the default). The decoder reads
 *     both forms whatever this says
 * @param jacksonFormat the resolved {@code recordbuf.jackson_format} option (temporal rendering on
 *     a {@code recordbuf.jackson}-enabled file), or {@code null} when absent; the loader fails loud
 *     when set on a file without the toggle
 * @param constraints the resolved {@code recordbuf.constraints} option — the Jakarta Bean
 *     Validation constraints the generated record component carries — or {@code null} when absent
 *     or empty
 * @param ref the resolved {@code recordbuf.ref} option — this field holds the id (or ids) of
 *     another message — or {@code null} when absent
 */
@RecordBuilder
public record Field(
    String name,
    String javaName,
    int number,
    FieldLabel label,
    FieldShape shape,
    TypeRef type,
    boolean proto3Optional,
    @Nullable Object defaultValue,
    @Nullable String comment,
    boolean deprecated,
    @Nullable JacksonTemporalFormat jacksonFormat,
    String jsonName,
    boolean jsonIgnored,
    boolean unpacked,
    @Nullable Constraints constraints,
    @Nullable Ref ref) {
  /**
   * @throws IllegalStateException for a shape and label the loader cannot produce: a repeated map,
   *     a format Java type on a scalar that is not {@code string}, or a map key that is not an
   *     integral, {@code bool} or {@code string} scalar
   */
  public Field {
    if (shape instanceof FieldShape.Map map) {
      if (label == FieldLabel.REPEATED) {
        throw new IllegalStateException("field " + name + " is a repeated map");
      }
      requireProtoMapKey(name, map.key().proto());
      requireStringFormat(name, map.key());
      if (map.value() instanceof FieldShape.Scalar value) requireStringFormat(name, value);
    } else if (shape instanceof FieldShape.Scalar scalar) {
      requireStringFormat(name, scalar);
    }
  }

  private static void requireProtoMapKey(String name, ProtoScalar key) {
    switch (key) {
      case FLOAT, DOUBLE, BYTES ->
          throw new IllegalStateException(
              "field " + name + " has a map key of type " + key.protoName());
      default -> {}
    }
  }

  private static void requireStringFormat(String name, FieldShape.Scalar scalar) {
    if (scalar.formatJavaType() != null && scalar.proto() != ProtoScalar.STRING) {
      throw new IllegalStateException(
          "field "
              + name
              + " has a Java type "
              + scalar.formatJavaType()
              + " on a "
              + scalar.proto().protoName()
              + " scalar; only string takes one");
    }
  }

  /**
   * Returns a new {@code FieldBuilder} for {@code Field}; set each component on it, then call
   * {@code build()}.
   */
  public static FieldBuilder builder() {
    return FieldBuilder.builder();
  }

  /** For a MAP field, the Java type of its keys: the first generic argument of {@link #type()}. */
  public TypeRef mapKeyType() {
    return mapTypeArgument(0);
  }

  /**
   * For a MAP field, the Java type of its values: the second generic argument of {@link #type()}.
   */
  public TypeRef mapValueType() {
    return mapTypeArgument(1);
  }

  private TypeRef mapTypeArgument(int index) {
    if (shape instanceof FieldShape.Map
        && type instanceof TypeRef.Named named
        && named.generics().size() == 2) {
      return named.generics().get(index);
    }
    throw new IllegalStateException("field " + name + " is not a Map<K, V> field: " + type);
  }

  /** Whether this field is a map. */
  public boolean isMap() {
    return shape instanceof FieldShape.Map;
  }

  /** Whether this field holds a message: a generated message or a well-known type. */
  public boolean isMessage() {
    return switch (shape) {
      case FieldShape.Message _, FieldShape.Wkt _ -> true;
      case FieldShape.Scalar _, FieldShape.Enum _, FieldShape.Map _ -> false;
    };
  }

  public boolean isScalar() {
    return shape instanceof FieldShape.Scalar;
  }

  public boolean isRepeated() {
    return label == FieldLabel.REPEATED;
  }

  /**
   * Whether this field tracks presence in proto3: whether its Java record component is a boxed or
   * {@code @Nullable} reference rather than a fixed default-valued component.
   *
   * <p>Proto3 presence rules: a singular <em>message</em> always carries presence; a singular
   * <em>scalar</em>/<em>enum</em> carries presence only when the {@code optional} keyword is used —
   * or a singular {@code java_type} format field (absent decodes to null). Repeated fields
   * (including a repeated format field, whose list is always present) and maps default to empty
   * containers and never carry presence.
   */
  public boolean isNullable() {
    return switch (shape) {
      case FieldShape.Message _, FieldShape.Wkt _ -> label != FieldLabel.REPEATED;
      case FieldShape.Scalar scalar ->
          label != FieldLabel.REPEATED && (proto3Optional || scalar.formatJavaType() != null);
      case FieldShape.Enum _ -> label != FieldLabel.REPEATED && proto3Optional;
      case FieldShape.Map _ -> false;
    };
  }

  // --- Legacy accessors, derived from the stored shape for the codec until it reads the shape ---

  /**
   * The legacy field kind. A well-known type is {@link FieldKind#MESSAGE}, as before the shape
   * existed.
   */
  public FieldKind kind() {
    return kindOf(shape);
  }

  /**
   * The legacy wire token: a scalar name such as {@code int32}, or the fully-qualified proto name
   * of an enum, message or well-known type.
   *
   * @throws IllegalStateException for a map, which has no such token
   */
  public String typeUrl() {
    if (shape instanceof FieldShape.ElementShape element) return protoName(element);
    throw new IllegalStateException("field " + name + " is a map and has no type token");
  }

  /** For a map, the key's proto scalar name; {@code null} for any other field. */
  public @Nullable String mapKey() {
    return shape instanceof FieldShape.Map map ? protoName(map.key()) : null;
  }

  /**
   * For a map, the value's proto scalar name or fully-qualified proto type name; {@code null} for
   * any other field.
   */
  public @Nullable String mapValue() {
    return shape instanceof FieldShape.Map map ? protoName(map.value()) : null;
  }

  /**
   * For a map, whether the value is a scalar, message (a well-known type included) or enum; {@code
   * null} for any other field.
   */
  public @Nullable FieldKind mapValueKind() {
    return shape instanceof FieldShape.Map map ? kindOf(map.value()) : null;
  }

  /** The {@code recordbuf.java_type} of a format scalar field; {@code null} for any other field. */
  public @Nullable String javaType() {
    return shape instanceof FieldShape.Scalar scalar ? scalar.formatJavaType() : null;
  }

  /** For a map, its {@code recordbuf.key_java_type}; {@code null} for any other field. */
  public @Nullable String mapKeyJavaType() {
    return shape instanceof FieldShape.Map map ? map.key().formatJavaType() : null;
  }

  /** For a map, its {@code recordbuf.value_java_type}; {@code null} for any other field. */
  public @Nullable String mapValueJavaType() {
    return shape instanceof FieldShape.Map map && map.value() instanceof FieldShape.Scalar value
        ? value.formatJavaType()
        : null;
  }

  private static FieldKind kindOf(FieldShape shape) {
    return switch (shape) {
      case FieldShape.Scalar _ -> FieldKind.SCALAR;
      case FieldShape.Enum _ -> FieldKind.ENUM;
      case FieldShape.Message _, FieldShape.Wkt _ -> FieldKind.MESSAGE;
      case FieldShape.Map _ -> FieldKind.MAP;
    };
  }

  private static String protoName(FieldShape.ElementShape element) {
    return switch (element) {
      case FieldShape.Scalar scalar -> scalar.proto().protoName();
      case FieldShape.Enum enumShape -> enumShape.protoFqn();
      case FieldShape.Message message -> message.protoFqn();
      case FieldShape.Wkt wkt -> wkt.wkt().fqn();
    };
  }
}
