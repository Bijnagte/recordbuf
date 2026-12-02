package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.For;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import java.util.function.Function;

/**
 * The codec of a map field: one length-delimited entry per key, through the entry record's own
 * codec ({@link MapEntryCodecSourceMapping} writes that codec). Decoding it can report violations
 * when the key or value is a format field or the value is a nested record.
 */
final class MapCodec implements FieldCodec {

  static final MapCodec INSTANCE = new MapCodec();

  private MapCodec() {}

  /** MAP encode: iterate the map's entry set, encode each entry via its entry codec. */
  @Override
  public Element writeSlot(Field f) {
    String entryName = mapEntryName(f);
    return For.enhanced("var _e", "v.@0().entrySet()", f.javaName())
        .body(
            Element.expr(
                "@1.@1Codec.encodeTo(out, @0, new @1(_e.getKey(), _e.getValue()))",
                f.number(),
                entryName))
        .build();
  }

  /** Size computation for a MAP field: mirrors {@link #writeSlot}. */
  @Override
  public Element sizeSlot(Field f) {
    String entryName = mapEntryName(f);
    return For.enhanced("var _e", "v.@0().entrySet()", f.javaName())
        .body(
            Element.expr(
                "size += Wire.lenDelimSize(@0, @1.@1Codec.getSerializedSize(new @1(_e.getKey(), _e.getValue())))",
                f.number(),
                entryName))
        .build();
  }

  @Override
  public Element decodeLocal(Field f) {
    throw new IllegalStateException("a map's local is a lazy collection: " + f.name());
  }

  /** Decode case for a MAP field: read the length-delimited entry, decode via its entry codec. */
  @Override
  public Case decodeCase(Field f) {
    String entryName = mapEntryName(f);
    String local = f.javaName();
    int num = f.number();
    return Case.of(
        String.valueOf(num),
        Element.expr("var _entry = @0.@0Codec.decode(in.readByteArray())", entryName),
        Element.expr("@0.put(_entry.key(), _entry.value())", local));
  }

  @Override
  public int wireType(Field f) {
    return 2;
  }

  @Override
  public boolean catchesViolations(Field f) {
    FieldShape.Map map = mapShape(f);
    return map.key().formatJavaType() != null
        || switch (map.value()) {
          case FieldShape.Scalar value -> value.formatJavaType() != null;
          case FieldShape.Message _, FieldShape.Wkt _ -> true;
          case FieldShape.Enum _ -> false;
        };
  }

  @Override
  public Element writeValue(Field f, String value) {
    throw notAOneofMember(f);
  }

  @Override
  public Element sizeValue(Field f, String value) {
    throw notAOneofMember(f);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<Object, Element> assign) {
    throw notAOneofMember(f);
  }

  private static UnsupportedOperationException notAOneofMember(Field f) {
    return new UnsupportedOperationException("a map cannot be a oneof member: " + f.name());
  }

  private static FieldShape.Map mapShape(Field f) {
    if (f.shape() instanceof FieldShape.Map map) {
      return map;
    }
    throw new UnsupportedOperationException("not a map field: " + f.name());
  }

  /** The entry record name for a MAP field: <CapitalizedFieldName>Entry. */
  private static String mapEntryName(Field f) {
    String javaName = f.javaName();
    String entryName =
        javaName.isEmpty() ? "" : Character.toUpperCase(javaName.charAt(0)) + javaName.substring(1);
    return entryName + "Entry";
  }
}
