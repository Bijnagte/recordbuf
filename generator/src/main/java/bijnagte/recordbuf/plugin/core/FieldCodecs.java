package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;

/** Picks the {@link FieldCodec} of a field: the one place codec writers dispatch on its shape. */
public final class FieldCodecs {

  private FieldCodecs() {}

  /** The strategy that encodes, sizes and decodes {@code f}, by its shape. */
  static FieldCodec of(Field f) {
    return switch (f.shape()) {
      case FieldShape.Scalar _ -> ScalarCodec.INSTANCE;
      case FieldShape.Enum _ -> EnumCodec.INSTANCE;
      case FieldShape.Message _ -> MessageCodec.INSTANCE;
      case FieldShape.Wkt _ -> WktCodec.INSTANCE;
      case FieldShape.Map _ -> MapCodec.INSTANCE;
    };
  }

  /**
   * The Java type of one value of a field: for a repeated field the generic argument of its {@code
   * List<Element>} type, else the type itself. (A hand-built test field may omit the argument; then
   * the element is the type.)
   */
  public static TypeRef elementType(Field f) {
    TypeRef element = f.type();
    if (f.isRepeated() && element instanceof TypeRef.Named n && !n.generics().isEmpty()) {
      return n.generics().get(0);
    }
    return element;
  }
}
