package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.For;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.LocalVar;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import java.util.function.Function;

/**
 * The codec of a generated-message field, singular or repeated: length-delimited, through the
 * message record's own nested codec. Decoding it can report the nested record's violations.
 */
final class MessageCodec implements FieldCodec {

  static final MessageCodec INSTANCE = new MessageCodec();

  private MessageCodec() {}

  @Override
  public Element writeSlot(Field f) {
    return f.isRepeated() ? emitRepeatedMessageEncode(f) : emitMessageEncode(f);
  }

  @Override
  public Element sizeSlot(Field f) {
    return f.isRepeated() ? sizeRepeatedMessageEncode(f) : sizeMessageEncode(f);
  }

  @Override
  public Element decodeLocal(Field f) {
    return LocalVar.builder(f.type(), f.javaName()).assigned(RawExpr.of("null"));
  }

  @Override
  public Case decodeCase(Field f) {
    return f.isRepeated() ? emitRepeatedMessageDecodeCase(f) : emitMessageDecodeCase(f);
  }

  @Override
  public int wireType(Field f) {
    return 2;
  }

  @Override
  public boolean catchesViolations(Field f) {
    return true;
  }

  @Override
  public Element writeValue(Field f, String value) {
    return Element.expr("@1.encodeTo(out, @0, @2)", f.number(), codecRef(f), value);
  }

  @Override
  public Element sizeValue(Field f, String value) {
    return Element.expr(
        "size += Wire.lenDelimSize(@0, @1.getSerializedSize(@2))", f.number(), codecRef(f), value);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<Object, Element> assign) {
    // A message that occurs again merges into the one the oneof already holds.
    return Case.of(
        String.valueOf(f.number()),
        assign.apply(RawExpr.of("@0.decodeInto(@1, in.readByteArray())", codecRef(f), held)));
  }

  /** Singular MESSAGE encode: skip null, else encodeTo(out, tag, Codec, v). */
  private static Element emitMessageEncode(Field f) {
    return If.condition("v.@0() != null", f.javaName())
        .body(Element.expr("@1.encodeTo(out, @0, v.@2())", f.number(), codecRef(f), f.javaName()))
        .build();
  }

  /** Repeated MESSAGE encode: one encodeTo per element. */
  private static Element emitRepeatedMessageEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    return For.enhanced("var _m", getter)
        .body(Element.expr("@1.encodeTo(out, @0, _m)", f.number(), codecRef(f)))
        .build();
  }

  private static Element sizeMessageEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    return If.condition("@0 != null", getter)
        .body(
            Element.expr(
                "size += Wire.lenDelimSize(@0, @1.getSerializedSize(@2))",
                f.number(),
                codecRef(f),
                getter))
        .build();
  }

  private static Element sizeRepeatedMessageEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    return For.enhanced("var _m", getter)
        .body(
            Element.expr(
                "size += Wire.lenDelimSize(@0, @1.getSerializedSize(_m))", f.number(), codecRef(f)))
        .build();
  }

  /** Singular MESSAGE decode: read length-delimited and decode via the codec. */
  private static Case emitMessageDecodeCase(Field f) {
    return Case.of(
        String.valueOf(f.number()),
        Element.expr("@0 = @1.decodeInto(@0, in.readByteArray())", f.javaName(), codecRef(f)));
  }

  /** Repeated MESSAGE decode: read length-delimited, add to the list. */
  private static Case emitRepeatedMessageDecodeCase(Field f) {
    return Case.of(
        String.valueOf(f.number()),
        Element.expr("@0.add(@1.decode(in.readByteArray()))", f.javaName(), codecRef(f)));
  }

  /**
   * The typed reference a codec body expression uses for a message field: the {@code
   * <Element>Codec} nested inside the element's type. The renderer resolves the reference (import,
   * collision, in-scope drop); no name string is built here.
   */
  static TypeRef codecRef(Field f) {
    TypeRef element = FieldCodecs.elementType(f);
    if (element instanceof TypeRef.Named n) {
      // The codec is nested inside the element's own type: <Element>.<Element>Codec.
      return n.sub(n.shortName() + "Codec");
    }
    return element;
  }
}
