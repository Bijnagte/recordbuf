package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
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
 * @param facts what the file's syntax and settings mean for the field, such as its presence; see
 *     {@link #isNullable()}
 * @param comment the field's own leading doc comment, if captured
 * @param deprecated {@code option deprecated = true} on the field (rendered as a bare
 *     {@code @Deprecated} on the record component)
 * @param jsonAliases the {@code recordbuf.json_alias} names: what the JSON property, and for a
 *     oneof member the discriminator, is read by besides {@code jsonName}. Empty with Jackson off
 * @param jsonOmitDefault the {@code recordbuf.json_omit_default} option: the JSON has no property
 *     for the default. {@code false} with Jackson off
 * @param constraints the resolved {@code recordbuf.constraints} option — the Jakarta Bean
 *     Validation constraints the generated record component carries — or {@code null} when absent
 *     or empty
 * @param ref the resolved {@code recordbuf.ref} option — this field holds the id (or ids) of
 *     another message — or {@code null} when absent
 * @param javaAnnotations the {@code recordbuf.field_java_annotation} values converted, in
 *     declaration order (never {@code null}); the record component carries them after the
 *     annotations recordbuf emits itself
 * @param flatten the {@code recordbuf.flatten} option: the field's view is flattened into its
 *     message. The loader allows it only on a singular message field that is not a oneof member
 * @param flattened the resolved view of a {@link #flatten} field, set by {@link Views}; {@code
 *     null} for every field that is not flattened
 */
@RecordBuilder
public record Field(
    String name,
    String javaName,
    int number,
    FieldLabel label,
    FieldShape shape,
    TypeRef type,
    FieldFacts facts,
    @Nullable String comment,
    boolean deprecated,
    String jsonName,
    List<String> jsonAliases,
    boolean jsonOmitDefault,
    @Nullable Constraints constraints,
    @Nullable Ref ref,
    List<JavaAnnotation> javaAnnotations,
    boolean flatten,
    @Nullable FlattenedView flattened) {
  /**
   * @throws IllegalStateException for a shape and label the loader cannot produce: a repeated map,
   *     a format Java type on a scalar that is not {@code string}, or a map key that is not an
   *     integral, {@code bool} or {@code string} scalar
   */
  public Field {
    facts = (facts == null) ? FieldFacts.PLAIN : facts;
    jsonAliases = (jsonAliases == null) ? List.of() : List.copyOf(jsonAliases);
    javaAnnotations = (javaAnnotations == null) ? List.of() : List.copyOf(javaAnnotations);
    if (shape instanceof FieldShape.Map map) {
      if (label == FieldLabel.REPEATED) {
        throw new IllegalStateException("field " + name + " is a repeated map");
      }
      requireProtoMapKey(name, map.key().proto());
      requireStringFormat(name, map.key());
      if (map.value() instanceof FieldShape.Scalar value) {
        requireStringFormat(name, value);
      }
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

  /**
   * The Java type of one value of this field: for a repeated field the generic argument of its
   * {@code List<Element>} type, else the type itself. (A hand-built test field may omit the
   * argument; then the element is the type.)
   */
  public TypeRef elementType() {
    if (isRepeated() && type instanceof TypeRef.Named n && !n.generics().isEmpty()) {
      return n.generics().get(0);
    }
    return type;
  }

  private TypeRef mapTypeArgument(int index) {
    if (shape instanceof FieldShape.Map
        && type instanceof TypeRef.Named named
        && named.generics().size() == 2) {
      return named.generics().get(index);
    }
    throw new IllegalStateException("field " + name + " is not a Map<K, V> field: " + type);
  }

  /**
   * The proto FQN of the message this field flattens, or {@code null} when it is not a {@link
   * #flatten} message field.
   */
  public @Nullable String flattenTarget() {
    return flatten && shape instanceof FieldShape.Message message ? message.protoFqn() : null;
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
   * Whether the field's Java record component is a boxed or {@code @Nullable} reference rather than
   * a fixed default-valued component.
   *
   * <p>A singular <em>message</em> always carries presence; a singular
   * <em>scalar</em>/<em>enum</em> when the schema says so ({@link FieldFacts#presence()}, in proto3
   * the {@code optional} keyword) — or a singular {@code java_type} format field (absent decodes to
   * null). Repeated fields (including a repeated format field, whose list is always present) and
   * maps default to empty containers and never carry presence.
   */
  public boolean isNullable() {
    return switch (shape) {
      case FieldShape.Message _, FieldShape.Wkt _ -> label != FieldLabel.REPEATED;
      case FieldShape.Scalar scalar ->
          label != FieldLabel.REPEATED && (facts.presence() || scalar.formatJavaType() != null);
      case FieldShape.Enum _ -> label != FieldLabel.REPEATED && facts.presence();
      case FieldShape.Map _ -> false;
    };
  }
}
