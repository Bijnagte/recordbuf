package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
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
    return J.forEachVar("_e", "v.@N0().entrySet()", f.javaName())
        .body(
            J.expr(
                holdsMessages(f)
                    ? "@N1.@N1Codec.writeNested(out, @L0, new @N1(_e.getKey(), _e.getValue()), sizes)"
                    : "@N1.@N1Codec.encodeTo(out, @L0, new @N1(_e.getKey(), _e.getValue()))",
                f.number(),
                entryName))
        .build();
  }

  /** Size computation for a MAP field: mirrors {@link #writeSlot}. */
  @Override
  public Element sizeSlot(Field f) {
    String entryName = mapEntryName(f);
    return J.forEachVar("_e", "v.@N0().entrySet()", f.javaName())
        .body(
            J.expr(
                holdsMessages(f)
                    ? "size += Wire.lenDelimSize(@L0, @N1.@N1Codec.nestedSize(new @N1(_e.getKey(),"
                        + " _e.getValue()), sizes))"
                    : "size += Wire.lenDelimSize(@L0, @N1.@N1Codec.getSerializedSize(new @N1("
                        + "_e.getKey(), _e.getValue())))",
                f.number(),
                entryName))
        .build();
  }

  /** Whether the map's values are messages, which the entry sizes through the size cache. */
  private static boolean holdsMessages(Field f) {
    return f.shape() instanceof FieldShape.Map map && map.value() instanceof FieldShape.Message;
  }

  @Override
  public Element decodeLocal(Field f) {
    throw new IllegalStateException("a map's local is a lazy collection: " + f.name());
  }

  /** Decode case for a MAP field: read the length-delimited entry, decode via its entry codec. */
  @Override
  public Case decodeCase(Field f) {
    String entryName = mapEntryName(f);
    String local = CodecTraits.local(f.javaName());
    int num = f.number();
    return J.caseArm(
        String.valueOf(num),
        J.var("_entry", "@N0.@N0Codec.decodeFrom(in)", entryName),
        J.expr("@N0.put(_entry.key(), _entry.value())", local));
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
  public Element writeValue(Field f, RawExpr value) {
    throw notAOneofMember(f);
  }

  @Override
  public Element sizeValue(Field f, RawExpr value) {
    throw notAOneofMember(f);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<RawExpr, Element> assign) {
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
    String javaName = CodecTraits.local(f.javaName());
    String entryName =
        javaName.isEmpty() ? "" : Character.toUpperCase(javaName.charAt(0)) + javaName.substring(1);
    return entryName + "Entry";
  }
}
