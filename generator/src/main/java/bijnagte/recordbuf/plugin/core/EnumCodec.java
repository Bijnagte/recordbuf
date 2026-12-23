package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The codec of an enum field, singular or repeated: a varint through the enum's {@code
 * forNumberOrNull}, packed unless {@code [packed = false]}. A number no constant has stays in the
 * unknown-field carrier.
 */
final class EnumCodec implements FieldCodec {

  static final EnumCodec INSTANCE = new EnumCodec();

  private EnumCodec() {}

  @Override
  public Element writeSlot(Field f) {
    return f.isRepeated() ? emitRepeatedEnumEncode(f) : emitEnumEncode(f);
  }

  @Override
  public Element sizeSlot(Field f) {
    return f.isRepeated() ? sizeRepeatedEnumEncode(f) : sizeEnumEncode(f);
  }

  @Override
  public Element decodeLocal(Field f) {
    return J.local(
        f.type(), CodecTraits.local(f.javaName()), "@E0", f.isNullable() ? J.raw("null") : zero(f));
  }

  @Override
  public Case decodeCase(Field f) {
    return f.isRepeated() ? emitRepeatedEnumDecodeCase(f) : emitEnumDecodeCase(f);
  }

  @Override
  public int wireType(Field f) {
    return 0;
  }

  @Override
  public boolean catchesViolations(Field f) {
    return false;
  }

  @Override
  public Element writeValue(Field f, RawExpr value) {
    return J.expr("out.writeEnum(@L0, @E1.getNumber())", f.number(), value);
  }

  @Override
  public Element sizeValue(Field f, RawExpr value) {
    return J.expr(
        "size += @T0.computeInt32Size(@L1, @E2.getNumber())",
        TypeRefs.CODED_OUTPUT_STREAM,
        f.number(),
        value);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<RawExpr, Element> assign) {
    // A number no constant has stays in the unknown-field carrier, so it re-emits on encode. It
    // replaces the member read before it, as any member does, unless the enum is closed.
    Element keep = J.expr("unknown.addVarint(@L0, _n)", f.number());
    return J.caseArm(
        String.valueOf(f.number()),
        J.local(TypeRef.Primitive.INT, "_n", "in.readEnum()"),
        J.var("_e", "@T0.forNumberOrNull(_n)", f.type()),
        J.ifThen("_e == null")
            .body(
                f.facts().closedEnum() ? List.of(keep) : List.of(keep, assign.apply(J.raw("null"))))
            .else_(assign.apply(J.raw("_e")))
            .build());
  }

  /** Singular ENUM encode: skip null, else writeEnum with getNumber(). */
  private static Element emitEnumEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    int num = f.number();
    return enumPresent(f, getter)
        .body(J.expr("out.writeEnum(@L0, @E1.getNumber())", num, getter))
        .build();
  }

  /** Repeated ENUM encode: one writeEnum per element. */
  private static Element emitRepeatedEnumEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    int num = f.number();
    if (f.facts().unpacked()) {
      return J.forEachVar("_e", "@E0", getter)
          .body(J.expr("out.writeEnum(@L0, _e.getNumber())", num))
          .build();
    }
    // Packed (the proto3 default): one length-delimited group of the enum numbers.
    List<Element> body = new ArrayList<>(ScalarCodec.summedBodySize(getter, enumElementSize()));
    body.add(J.expr("out.writeTag(@L0, 2)", num));
    body.add(J.expr("out.writeUInt32NoTag(bodySize)"));
    body.add(
        J.forEachVar("_x", "@E0", getter)
            .body(J.expr("out.writeEnumNoTag(_x.getNumber())"))
            .build());
    return J.ifThen("!@E0.isEmpty()", getter).body(body.toArray(new Element[0])).build();
  }

  private static Element sizeEnumEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    return enumPresent(f, getter)
        .body(
            J.expr(
                "size += @T0.computeInt32Size(@L1, @E2.getNumber())",
                TypeRefs.CODED_OUTPUT_STREAM,
                f.number(),
                getter))
        .build();
  }

  private static Element sizeRepeatedEnumEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    if (!f.facts().unpacked()) {
      List<Element> body = new ArrayList<>(ScalarCodec.summedBodySize(getter, enumElementSize()));
      body.add(J.expr("size += @T1.lenDelimSize(@L0, bodySize)", f.number(), TypeRefs.WIRE));
      return J.ifThen("!@E0.isEmpty()", getter).body(body.toArray(new Element[0])).build();
    }
    return J.forEachVar("_e", "@E0", getter)
        .body(
            J.expr(
                "size += @T0.computeInt32Size(@L1, _e.getNumber())",
                TypeRefs.CODED_OUTPUT_STREAM,
                f.number()))
        .build();
  }

  /** Singular ENUM decode: assign EnumName.forNumber(in.readEnum()). */
  private static Case emitEnumDecodeCase(Field f) {
    int num = f.number();
    String local = CodecTraits.local(f.javaName());
    if (f.facts().closedEnum()) {
      return J.caseArm(
          String.valueOf(num),
          J.expr(
              "@N0 = @T1.closedEnum(unknown, @L2, in.readEnum(), @T3::forNumberOrNull, @N0)",
              local,
              TypeRefs.WIRE,
              num,
              f.elementType()));
    }
    // A number no constant has stays in the unknown-field carrier, so it re-emits on encode.
    return J.caseArm(
        String.valueOf(num),
        J.expr(
            f.isNullable()
                ? "@N0 = @T1.enumOrUnknown(unknown, @L2, in.readEnum(), @T3::forNumberOrNull, @E4)"
                : "@N0 = @T1.enumOrZero(unknown, @L2, in.readEnum(), @T3::forNumberOrNull, @E4)",
            local,
            TypeRefs.WIRE,
            num,
            f.elementType(),
            f.isNullable() ? J.raw("null") : zero(f)));
  }

  /** Repeated ENUM decode: add EnumName.forNumber(in.readEnum()) to the list. */
  private static Case emitRepeatedEnumDecodeCase(Field f) {
    int num = f.number();
    String local = CodecTraits.local(f.javaName());
    // A packed group (wire type 2) or one tagged element, whichever the writer chose.
    return J.caseArm(
        String.valueOf(num),
        ScalarCodec.packedOrSingle(
            J.expr(
                "@T0.addEnum(unknown, @L1, in.readEnum(), @T2::forNumberOrNull, @N3)",
                TypeRefs.WIRE,
                num,
                f.elementType(),
                local)));
  }

  /**
   * The value of an unset plain enum: the zero constant, as protobuf-java reads it. A closed proto2
   * enum with no zero constant gives its first one.
   */
  static RawExpr zero(Field f) {
    return J.raw("@T0.forNumber(0)", f.type());
  }

  /** The packed size of one enum element, reading it as {@code _x}. */
  private static RawExpr enumElementSize() {
    return J.raw("@T0.computeEnumSizeNoTag(_x.getNumber())", TypeRefs.CODED_OUTPUT_STREAM);
  }

  /**
   * The guard for a singular enum: an {@code optional} (presence-tracking) field is written
   * whenever it is set, and a plain proto3 field only when it is not its default, as protobuf-java
   * does.
   */
  private static If.Builder enumPresent(Field f, RawExpr getter) {
    return f.isNullable()
        ? J.ifThen("@E0 != null", getter)
        : J.ifThen("@E0.getNumber() != 0", getter);
  }
}
