package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.FieldShape.ElementShape;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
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
 * @param kind scalar / message / enum / map
 * @param typeUrl the wire token the field's encoding dispatches on: a scalar name such as {@code
 *     int32}, or the fully-qualified proto type name for a message or enum. Java types come from
 *     {@link #type()}
 * @param type the field's Java type as a {@link TypeRef}: a primitive/boxed scalar, a {@code
 *     List<T>}/{@code Map<K,V>} for repeated/map fields, the referenced record/enum's fully-typed
 *     {@link TypeRef.Named} (the class the field comes from), or a well-known type's native Java
 *     type
 * @param mapValue for MAP, the value's wire token: a proto scalar name, or the fully-qualified
 *     proto type name of a message/enum value
 * @param mapValueKind for MAP, whether the value is a scalar, message or enum; {@code null} for any
 *     other field. The value's Java type is the second generic argument of {@link #type()}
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
 * @param javaType the resolved {@code recordbuf.java_type} option — the fully-qualified Java type
 *     the generated record holds for this field instead of {@code String} — or {@code null} when
 *     absent. A format field is a singular or repeated {@code string} scalar that is not a map
 *     value (the loader fails loud otherwise). {@link #isNullable()} is true for a singular format
 *     field whatever the {@code optional} keyword says, and false for a repeated one, whose list is
 *     always present
 * @param mapKeyJavaType for MAP, the resolved {@code recordbuf.key_java_type} option — the
 *     fully-qualified Java type the record's map holds for its {@code string} keys — or {@code
 *     null}. The wire token {@link #mapKey()} stays {@code "string"}; only {@link #type()} and the
 *     surfaces' conversions change
 * @param mapValueJavaType for MAP, the resolved {@code recordbuf.value_java_type} option, the
 *     value-side twin of {@code mapKeyJavaType}; {@code null} when absent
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
    FieldKind kind,
    String typeUrl,
    TypeRef type,
    @Nullable String mapKey,
    @Nullable String mapValue,
    @Nullable FieldKind mapValueKind,
    boolean proto3Optional,
    @Nullable Object defaultValue,
    @Nullable String comment,
    boolean deprecated,
    @Nullable JacksonTemporalFormat jacksonFormat,
    String jsonName,
    boolean jsonIgnored,
    boolean unpacked,
    @Nullable String javaType,
    @Nullable String mapKeyJavaType,
    @Nullable String mapValueJavaType,
    @Nullable Constraints constraints,
    @Nullable Ref ref) {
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
    if (kind == FieldKind.MAP
        && type instanceof TypeRef.Named named
        && named.generics().size() == 2) {
      return named.generics().get(index);
    }
    throw new IllegalStateException("field " + name + " is not a Map<K, V> field: " + type);
  }

  /**
   * What one value of this field is, derived from the components. The label stays separate: a
   * repeated field has the shape of one element, and a map is never repeated.
   *
   * <p>A message field whose type is a well-known type is a {@link FieldShape.Wkt}; every other
   * message is a {@link FieldShape.Message}. An enum field is always a {@link FieldShape.Enum}.
   *
   * @throws IllegalStateException for a MAP field without a {@code Map<K, V>} type, a scalar key,
   *     or a value kind and type
   */
  public FieldShape shape() {
    return switch (kind) {
      case SCALAR -> new FieldShape.Scalar(ProtoScalar.of(typeUrl), javaType);
      case ENUM -> new FieldShape.Enum(typeUrl);
      case MESSAGE -> messageShape(typeUrl);
      case MAP -> mapShape();
    };
  }

  private static ElementShape messageShape(String protoFqn) {
    WellKnownType wkt = WellKnownTypes.resolve(protoFqn);
    return wkt != null ? new FieldShape.Wkt(wkt) : new FieldShape.Message(protoFqn);
  }

  private FieldShape.Map mapShape() {
    mapKeyType(); // fails loud when the type is not a Map<K, V>
    if (mapKey == null || mapValue == null || mapValueKind == null) {
      throw new IllegalStateException("field " + name + " is a map without a key or value type");
    }
    ElementShape value =
        switch (mapValueKind) {
          case SCALAR -> new FieldShape.Scalar(ProtoScalar.of(mapValue), mapValueJavaType);
          case ENUM -> new FieldShape.Enum(mapValue);
          case MESSAGE -> messageShape(mapValue);
          case MAP -> throw new IllegalStateException("field " + name + " has a map as map value");
        };
    return new FieldShape.Map(new FieldShape.Scalar(ProtoScalar.of(mapKey), mapKeyJavaType), value);
  }

  /**
   * Whether this field is a map. Reads {@link #kind()}, not the shape: a hand-built map field with
   * no {@code Map<K, V>} type (several format tests) has no derivable shape, and this question must
   * not throw for it. The shape component replaces both once it is stored.
   */
  public boolean isMap() {
    return kind == FieldKind.MAP;
  }

  /** Whether this field holds a message: a generated message or a well-known type. */
  public boolean isMessage() {
    return switch (shape()) {
      case FieldShape.Message _, FieldShape.Wkt _ -> true;
      case FieldShape.Scalar _, FieldShape.Enum _, FieldShape.Map _ -> false;
    };
  }

  public boolean isScalar() {
    return shape() instanceof FieldShape.Scalar;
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
    return switch (shape()) {
      case FieldShape.Message _, FieldShape.Wkt _ -> label != FieldLabel.REPEATED;
      case FieldShape.Scalar scalar ->
          label != FieldLabel.REPEATED && (proto3Optional || scalar.formatJavaType() != null);
      case FieldShape.Enum _ -> label != FieldLabel.REPEATED && proto3Optional;
      case FieldShape.Map _ -> false;
    };
  }
}
