package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import org.jspecify.annotations.Nullable;

/**
 * What one value of a {@link Field} is. {@link Field#label()} stays separate and says optional,
 * required or repeated: the shape describes a single value, so {@link Map} is never repeated.
 *
 * <p>A well-known type is its own variant ({@link Wkt}), not a {@link Message} with an extra
 * attribute, so a writer that handles a nested record cannot treat one as an ordinary message by
 * forgetting a check. A map's value is an {@link ElementShape}: one of the four shapes a map can
 * hold.
 */
public sealed interface FieldShape {

  /**
   * The shapes a map value can have: everything but a map.
   *
   * <p>Sealed under {@link FieldShape} so that a {@code switch} over a field's shape and one over a
   * map's value are both exhaustive without a {@code default}.
   */
  sealed interface ElementShape extends FieldShape {}

  /**
   * A proto scalar.
   *
   * @param proto the proto scalar type
   * @param formatJavaType for a {@code string}, the fully-qualified Java type named by {@code
   *     recordbuf.java_type} ({@code key_java_type} / {@code value_java_type} on a map), or {@code
   *     null}
   */
  record Scalar(ProtoScalar proto, @Nullable String formatJavaType) implements ElementShape {}

  /**
   * A generated message: any message type that is not a well-known type.
   *
   * @param protoFqn the fully-qualified proto name of the message
   */
  record Message(String protoFqn) implements ElementShape {}

  /**
   * A generated enum.
   *
   * @param protoFqn the fully-qualified proto name of the enum
   */
  @SuppressWarnings("AvoidCommonTypeNames")
  record Enum(String protoFqn) implements ElementShape {}

  /**
   * A well-known type from the registry, including the dynamic family.
   *
   * @param wkt the registry member
   */
  record Wkt(WellKnownType wkt) implements ElementShape {}

  /**
   * A map field.
   *
   * @param key the key: a scalar, with its {@code key_java_type} when set
   * @param value the value: a scalar (with its {@code value_java_type} when set), message, enum or
   *     well-known type
   */
  record Map(Scalar key, ElementShape value) implements FieldShape {}
}
