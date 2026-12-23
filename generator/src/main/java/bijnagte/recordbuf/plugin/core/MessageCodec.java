package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.List;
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
    return J.local(f.type(), CodecTraits.local(f.javaName()), "null");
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
  public Element writeValue(Field f, RawExpr value) {
    return J.expr("@E0", nestedWrite(f, "out", value));
  }

  /** The call that writes {@code value} as a length-delimited field to the stream {@code out}. */
  static RawExpr nestedWrite(Field f, String out, RawExpr value) {
    return J.raw("@T0.writeNested(@N1, @L2, @E3, sizes)", codecRef(f), out, f.number(), value);
  }

  /** The size of {@code value} without a tag or length. */
  static RawExpr nestedSize(Field f, RawExpr value) {
    return J.raw("@T0.nestedSize(@E1, sizes)", codecRef(f), value);
  }

  @Override
  public Element sizeValue(Field f, RawExpr value) {
    return J.expr(
        "size += @T3.lenDelimSize(@L0, @T1.nestedSize(@E2, sizes))",
        f.number(),
        codecRef(f),
        value,
        TypeRefs.WIRE);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<RawExpr, Element> assign) {
    String local = "_held" + f.number();
    return J.caseArm(
        String.valueOf(f.number()),
        J.var(local, "@E0", held),
        J.ifThen("@N0 == null", local)
            .body(assign.apply(J.raw("@T0.decodeNested(@E1)", codecRef(f), GroupCodec.source(f))))
            .else_(List.of(mergeLater(f, local)))
            .build());
  }

  /** A message that occurs again is collected, to be merged after the last field. */
  private static Element mergeLater(Field f, String held) {
    return J.expr(
        "@N0 = @T1.add(@N0, @L2, @N3, @T4::encode, @E5)",
        CodecTraits.MERGES,
        TypeRefs.PENDING_MERGES,
        f.number(),
        held,
        codecRef(f),
        GroupCodec.source(f));
  }

  /** Singular MESSAGE encode: skip null, else encodeTo(out, tag, Codec, v). */
  private static Element emitMessageEncode(Field f) {
    return J.ifThen("v.@N0() != null", f.javaName())
        .body(
            J.expr(
                "@T1.writeNested(out, @L0, v.@N2(), sizes)", f.number(), codecRef(f), f.javaName()))
        .build();
  }

  /** Repeated MESSAGE encode: one encodeTo per element. */
  private static Element emitRepeatedMessageEncode(Field f) {
    return J.forEachVar("_m", "@E0", CodecTraits.accessor(f.javaName()))
        .body(J.expr("@T1.writeNested(out, @L0, _m, sizes)", f.number(), codecRef(f)))
        .build();
  }

  private static Element sizeMessageEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    return J.ifThen("@E0 != null", getter)
        .body(
            J.expr(
                "size += @T3.lenDelimSize(@L0, @T1.nestedSize(@E2, sizes))",
                f.number(),
                codecRef(f),
                getter,
                TypeRefs.WIRE))
        .build();
  }

  private static Element sizeRepeatedMessageEncode(Field f) {
    return J.forEachVar("_m", "@E0", CodecTraits.accessor(f.javaName()))
        .body(
            J.expr(
                "size += @T2.lenDelimSize(@L0, @T1.nestedSize(_m, sizes))",
                f.number(),
                codecRef(f),
                TypeRefs.WIRE))
        .build();
  }

  /** Singular MESSAGE decode: read the value, or collect a later occurrence to merge. */
  private static Case emitMessageDecodeCase(Field f) {
    return J.caseArm(
        String.valueOf(f.number()),
        J.ifThen("@N0 == null", CodecTraits.local(f.javaName()))
            .body(
                J.expr(
                    "@N0 = @T1.decodeNested(@E2)",
                    CodecTraits.local(f.javaName()),
                    codecRef(f),
                    GroupCodec.source(f)))
            .else_(List.of(mergeLater(f, CodecTraits.local(f.javaName()))))
            .build());
  }

  /** Repeated MESSAGE decode: read length-delimited, add to the list. */
  private static Case emitRepeatedMessageDecodeCase(Field f) {
    return J.caseArm(
        String.valueOf(f.number()),
        J.expr(
            "@N0.add(@T1.decodeNested(@E2))",
            CodecTraits.local(f.javaName()),
            codecRef(f),
            GroupCodec.source(f)));
  }

  /**
   * The typed reference a codec body expression uses for a message field: the {@code
   * <Element>Codec} nested inside the element's type. The renderer resolves the reference (import,
   * collision, in-scope drop); no name string is built here.
   */
  static TypeRef codecRef(Field f) {
    TypeRef element = f.elementType();
    if (element instanceof TypeRef.Named n) {
      // The codec is nested inside the element's own type: <Element>.<Element>Codec.
      return n.sub(n.shortName() + "Codec");
    }
    return element;
  }
}
