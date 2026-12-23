package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.types.TypeRefs;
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
    String entryName = RecordSourceMapping.mapEntryName(f);
    return J.forEachVar("_e", "@E0.entrySet()", written(f))
        .body(
            J.expr(
                holdsMessages(f)
                    ? "@N1.@N1Codec.writeNested(out, @L0, new @N1(_e.getKey(), _e.getValue()), sizes)"
                    : "@N1.@N1Codec.encodeTo(out, @L0, new @N1(_e.getKey(), _e.getValue()))",
                f.number(),
                entryName))
        .build();
  }

  /**
   * The map to write. A key whose enum number is unknown has it in the unknown fields, which are
   * written too, so the map leaves that key out.
   */
  private static RawExpr written(Field f) {
    return Unrecognized.isEnumMap(f)
        ? Unrecognized.recognized(f, J.raw("v"))
        : J.raw("v.@N0()", f.javaName());
  }

  /** Size computation for a MAP field: mirrors {@link #writeSlot}. */
  @Override
  public Element sizeSlot(Field f) {
    String entryName = RecordSourceMapping.mapEntryName(f);
    return J.forEachVar("_e", "@E0.entrySet()", written(f))
        .body(
            J.expr(
                holdsMessages(f)
                    ? "size += @T2.lenDelimSize(@L0, @N1.@N1Codec.nestedSize(new @N1(_e.getKey(),"
                        + " _e.getValue()), sizes))"
                    : "size += @T2.lenDelimSize(@L0, @N1.@N1Codec.getSerializedSize(new @N1("
                        + "_e.getKey(), _e.getValue())))",
                f.number(),
                entryName,
                TypeRefs.WIRE))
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
    String entryName = RecordSourceMapping.mapEntryName(f);
    String local = CodecTraits.local(f.javaName());
    int num = f.number();
    if (Unrecognized.isEnumMap(f)) {
      return J.caseArm(
          String.valueOf(num),
          J.var("_entry", "@T0.read(in, @E1)", TypeRefs.ENUM_ENTRY, Unrecognized.mapKey(f)),
          f.facts().closedEnum()
              ? Unrecognized.putClosed(f, local)
              : J.expr(
                  "@N0.put(_entry.key(), @T1.value(unknown, @L2, @E3, _entry, @T4::forNumberOrNull,"
                      + " @E5))",
                  local,
                  TypeRefs.UNRECOGNIZED_ENUMS,
                  num,
                  Unrecognized.mapKey(f),
                  f.mapValueType(),
                  Unrecognized.absent(f)));
    }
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
}
