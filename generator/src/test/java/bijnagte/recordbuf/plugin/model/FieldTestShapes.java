package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;

/** Shapes for the {@link Field}s the tests build by hand, named the way the loader names them. */
public final class FieldTestShapes {

  private FieldTestShapes() {}

  /** A scalar of the proto type named {@code protoName}, such as {@code "int32"}. */
  public static FieldShape.Scalar scalar(String protoName) {
    return new FieldShape.Scalar(ProtoScalar.of(protoName), null);
  }

  /** A {@code string} scalar holding {@code formatJavaType}. */
  public static FieldShape.Scalar formatString(String formatJavaType) {
    return new FieldShape.Scalar(ProtoScalar.STRING, formatJavaType);
  }

  /** An enum named by its fully-qualified proto name. */
  public static FieldShape.Enum enumOf(String protoFqn) {
    return new FieldShape.Enum(protoFqn);
  }

  /**
   * A message named by its fully-qualified proto name, the way the loader shapes it: a well-known
   * type is a {@link FieldShape.Wkt}, any other message a {@link FieldShape.Message}.
   */
  public static FieldShape.ElementShape message(String protoFqn) {
    var wkt = WellKnownTypes.resolve(protoFqn);
    return wkt != null ? new FieldShape.Wkt(wkt) : new FieldShape.Message(protoFqn);
  }

  /** A map from {@code key} to {@code value}, neither holding a format Java type. */
  public static FieldShape.Map map(String keyProtoName, FieldShape.ElementShape value) {
    return new FieldShape.Map(scalar(keyProtoName), value);
  }

  /** A map with the given key and value shapes, where either may hold a format Java type. */
  public static FieldShape.Map map(FieldShape.Scalar key, FieldShape.ElementShape value) {
    return new FieldShape.Map(key, value);
  }
}
