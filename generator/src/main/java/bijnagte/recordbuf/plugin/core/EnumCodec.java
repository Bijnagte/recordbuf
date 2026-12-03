package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.For;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.LocalVar;
import bijnagte.recordbuf.codegen.source.RawExpr;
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
    return LocalVar.builder(f.type(), f.javaName()).assigned(RawExpr.of("null"));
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
  public Element writeValue(Field f, String value) {
    return Element.expr("out.writeEnum(@0, @1.getNumber())", f.number(), value);
  }

  @Override
  public Element sizeValue(Field f, String value) {
    return Element.expr(
        "size += @0.computeInt32Size(@1, @2.getNumber())",
        TypeRefs.CODED_OUTPUT_STREAM,
        f.number(),
        value);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<Object, Element> assign) {
    // A number no constant has stays in the unknown-field carrier and leaves the oneof as it was,
    // so it re-emits on encode.
    return Case.of(
        String.valueOf(f.number()),
        Element.expr("int _n = in.readEnum()"),
        Element.expr("var _e = @0.forNumberOrNull(_n)", f.type()),
        If.condition("_e == null")
            .body(Element.expr("unknown.addVarint(@0, _n)", f.number()))
            .else_(assign.apply("_e"))
            .build());
  }

  /** Singular ENUM encode: skip null, else writeEnum with getNumber(). */
  private static Element emitEnumEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    int num = f.number();
    return enumPresent(f, getter)
        .body(Element.expr("out.writeEnum(@0, @1.getNumber())", num, getter))
        .build();
  }

  /** Repeated ENUM encode: one writeEnum per element. */
  private static Element emitRepeatedEnumEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    int num = f.number();
    if (f.unpacked()) {
      return For.enhanced("var _e", getter)
          .body(Element.expr("out.writeEnum(@0, _e.getNumber())", num))
          .build();
    }
    // Packed (the proto3 default): one length-delimited group of the enum numbers.
    List<Element> body =
        new ArrayList<>(
            ScalarCodec.summedBodySize(getter, "@0.computeEnumSizeNoTag(_x.getNumber())"));
    body.add(Element.expr("byte[] bodyBuf = new byte[bodySize]"));
    body.add(Element.expr("var _o = @0.newInstance(bodyBuf)", TypeRefs.CODED_OUTPUT_STREAM));
    body.add(
        For.enhanced("var _x", getter)
            .body(Element.expr("_o.writeEnumNoTag(_x.getNumber())"))
            .build());
    body.add(Element.expr("out.writeByteArray(@0, bodyBuf)", num));
    return If.condition("!@0.isEmpty()", getter).body(body.toArray(new Element[0])).build();
  }

  private static Element sizeEnumEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    return enumPresent(f, getter)
        .body(
            Element.expr(
                "size += @0.computeInt32Size(@1, @2.getNumber())",
                TypeRefs.CODED_OUTPUT_STREAM,
                f.number(),
                getter))
        .build();
  }

  private static Element sizeRepeatedEnumEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    if (!f.unpacked()) {
      List<Element> body =
          new ArrayList<>(
              ScalarCodec.summedBodySize(getter, "@0.computeEnumSizeNoTag(_x.getNumber())"));
      body.add(Element.expr("size += Wire.lenDelimSize(@0, bodySize)", f.number()));
      return If.condition("!@0.isEmpty()", getter).body(body.toArray(new Element[0])).build();
    }
    return For.enhanced("var _e", getter)
        .body(
            Element.expr(
                "size += @0.computeInt32Size(@1, _e.getNumber())",
                TypeRefs.CODED_OUTPUT_STREAM,
                f.number()))
        .build();
  }

  /** Singular ENUM decode: assign EnumName.forNumber(in.readEnum()). */
  private static Case emitEnumDecodeCase(Field f) {
    int num = f.number();
    String local = f.javaName();
    // A number no constant has stays in the unknown-field carrier, so it re-emits on encode.
    return Case.of(
        String.valueOf(num),
        Element.expr(
            "@0 = @1.enumOrUnknown(unknown, @2, in.readEnum(), @3::forNumberOrNull, @0)",
            local,
            TypeRefs.WIRE,
            num,
            FieldCodecs.elementType(f)));
  }

  /** Repeated ENUM decode: add EnumName.forNumber(in.readEnum()) to the list. */
  private static Case emitRepeatedEnumDecodeCase(Field f) {
    int num = f.number();
    String local = f.javaName();
    // A packed group (wire type 2) or one tagged element, whichever the writer chose.
    return Case.of(
        String.valueOf(num),
        ScalarCodec.packedOrSingle(
            Element.expr(
                "@0.addEnum(unknown, @1, in.readEnum(), @2::forNumberOrNull, @3)",
                TypeRefs.WIRE,
                num,
                FieldCodecs.elementType(f),
                local)));
  }

  /**
   * The guard for a singular enum: an {@code optional} (presence-tracking) field is written
   * whenever it is set, and a plain proto3 field only when it is not its default, as protobuf-java
   * does.
   */
  private static If.Builder enumPresent(Field f, String getter) {
    return f.isNullable()
        ? If.condition("@0 != null", getter)
        : If.condition("@0 != null && @0.getNumber() != 0", getter);
  }
}
