package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.CommaList;
import bijnagte.recordbuf.codegen.source.Constructor;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.For;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.LocalVar;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.Try;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.codegen.source.While;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldKind;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WireScalar;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Maps a proto {@link Message} model into a nested {@link ClassSpec} {@code Codec} node for the
 * source AST. Handles all field families: scalars, repeated scalars, optional scalars/strings,
 * maps, nested messages, singular/repeated enums, oneofs, and WKT fields.
 *
 * <p>Wires into {@code RecordSourceMapping} by appending {@code .nested(codec)} to the record's
 * member list.
 */
public final class CodecSourceMapping {

  private CodecSourceMapping() {}

  /** The shared instance of {@link UnmigratedCodec}. */
  static final UnmigratedCodec UNMIGRATED = new UnmigratedCodec();

  /**
   * The strategy for the shapes that have none of their own yet. It holds the dispatch the enum,
   * message, well-known-type and map families still run through, and goes as each moves into its
   * own strategy.
   */
  static final class UnmigratedCodec implements FieldCodec {

    private UnmigratedCodec() {}

    @Override
    public Element writeSlot(Field f) {
      return switch (f.shape()) {
        case FieldShape.Wkt wkt -> WktSourceMapping.emitEncode(f, wkt.wkt(), "out", "v");
        case FieldShape.Map _ -> emitMapEncode(f);
        case FieldShape.Message _ ->
            f.isRepeated() ? emitRepeatedMessageEncode(f) : emitMessageEncode(f);
        case FieldShape.Enum _ -> f.isRepeated() ? emitRepeatedEnumEncode(f) : emitEnumEncode(f);
        case FieldShape.Scalar _ -> throw scalar(f);
      };
    }

    @Override
    public Element sizeSlot(Field f) {
      return switch (f.shape()) {
        case FieldShape.Wkt wkt -> sizeWktEncode(f, wkt.wkt());
        case FieldShape.Map _ -> sizeMapEncode(f);
        case FieldShape.Message _ ->
            f.isRepeated() ? sizeRepeatedMessageEncode(f) : sizeMessageEncode(f);
        case FieldShape.Enum _ -> f.isRepeated() ? sizeRepeatedEnumEncode(f) : sizeEnumEncode(f);
        case FieldShape.Scalar _ -> throw scalar(f);
      };
    }

    @Override
    public Element decodeLocal(Field f) {
      return switch (f.shape()) {
        case FieldShape.Wkt wkt -> WktSourceMapping.localInitElement(f, wkt.wkt());
        case FieldShape.Message _, FieldShape.Enum _ ->
            LocalVar.builder(f.type(), f.javaName()).assigned(RawExpr.of("null"));
        case FieldShape.Map _ ->
            throw new IllegalStateException("a map's local is a lazy collection: " + f.name());
        case FieldShape.Scalar _ -> throw scalar(f);
      };
    }

    @Override
    public Case decodeCase(Field f) {
      return switch (f.shape()) {
        case FieldShape.Wkt wkt -> WktSourceMapping.emitDecodeCase(f, wkt.wkt(), "in");
        case FieldShape.Map _ -> emitMapDecodeCase(f);
        case FieldShape.Message _ ->
            f.isRepeated() ? emitRepeatedMessageDecodeCase(f) : emitMessageDecodeCase(f);
        case FieldShape.Enum _ ->
            f.isRepeated() ? emitRepeatedEnumDecodeCase(f) : emitEnumDecodeCase(f);
        case FieldShape.Scalar _ -> throw scalar(f);
      };
    }

    @Override
    public int wireType(Field f) {
      return switch (f.shape()) {
        case FieldShape.Wkt _, FieldShape.Message _, FieldShape.Map _ -> 2;
        case FieldShape.Enum _ -> 0;
        case FieldShape.Scalar _ -> throw scalar(f);
      };
    }

    @Override
    public boolean catchesViolations(Field f) {
      return switch (f.shape()) {
        case FieldShape.Wkt _, FieldShape.Enum _ -> false;
        case FieldShape.Map _ ->
            f.mapKeyJavaType() != null
                || f.mapValueJavaType() != null
                || f.mapValueKind() == FieldKind.MESSAGE;
        case FieldShape.Message _ -> true;
        case FieldShape.Scalar _ -> throw scalar(f);
      };
    }

    private static IllegalStateException scalar(Field f) {
      return new IllegalStateException("scalar field " + f.name() + " goes through ScalarCodec");
    }
  }

  /**
   * Map a message model to a nested {@code Codec} class node. The codec is scoped statically inside
   * the enclosing record (attached via {@link RecordSpec#nested}), and has a private constructor +
   * a static {@code encode} + a static {@code decode}.
   *
   * @param m the message model
   * @return the nested {@code ClassSpec} codec node
   */
  public static ClassSpec toCodec(Message m) {
    return doToCodec(m, false);
  }

  /**
   * The nested codec for a Jackson-enabled record. On decode the record's canonical constructor is
   * passed a {@code null} extras argument, which normalizes to a fresh empty map. The {@code
   * jsonExtras} component is JSON-only: encode never writes it to the wire, so a property name can
   * never occupy or collide with a field number. The binary unknown-field carrier round-trips as
   * before.
   */
  public static ClassSpec toCodec(Message m, boolean jackson) {
    return doToCodec(m, jackson);
  }

  private static ClassSpec doToCodec(Message m, boolean jackson) {
    // Type references in the codec body are TypeRef arguments of RawExpr, so the renderer's
    // collect walk registers and resolves them.
    String recName = m.type().shortName();
    String codecName = recName + "Codec";
    TypeRef.Named codecType = m.type().sub(codecName);
    return ClassSpec.named(codecType)
        .public_()
        .static_()
        .final_()
        .javadoc(GeneratedDocs.type(null, "Wire codec for the " + recName + " record."))
        .constructor(Constructor.builder().private_().build())
        .method(encode(m))
        .method(encodeTo(m))
        .method(writeBody(m))
        .method(getSerializedSize(m))
        .method(chunkParts(m).toArray(new Method[0]))
        .method(scopedDecode(m.type(), codecType).toArray(new Method[0]))
        .method(decodeParts(m).toArray(new Method[0]))
        .method(decodeBody(m, jackson))
        .build();
  }

  /**
   * The {@code byte[] encode(Message v)} method: pre-allocated buffer, delegates to {@code
   * writeBody}.
   */
  private static Method encode(Message m) {
    return Method.named("encode")
        .public_()
        .static_()
        .returnType(TypeRef.BYTES)
        .param(m.type(), "v")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(
            Element.expr("int size = getSerializedSize(v)"),
            Element.expr("byte[] buf = new byte[size]"),
            Element.expr("var out = @0.newInstance(buf)", TypeRefs.CODED_OUTPUT_STREAM),
            Element.expr("writeBody(out, v)"),
            Element.expr("out.checkNoSpaceLeft()"),
            Element.ret("buf"))
        .build();
  }

  /** Write slots in ascending field-number order. */
  private static List<EncodeSlot> writeSlots(Message m) {
    List<EncodeSlot> slots = new ArrayList<>();
    for (Field f : m.fields()) {
      slots.add(new EncodeSlot(f.number(), FieldCodecs.of(f).writeSlot(f)));
    }
    for (Oneof o : m.oneofs()) {
      slots.addAll(oneofEncodeSlots(o));
    }
    slots.sort(Comparator.comparingInt(EncodeSlot::number));
    return slots;
  }

  /** Size slots in ascending field-number order. */
  private static List<EncodeSlot> sizeSlots(Message m) {
    List<EncodeSlot> slots = new ArrayList<>();
    for (Field f : m.fields()) {
      slots.add(new EncodeSlot(f.number(), FieldCodecs.of(f).sizeSlot(f)));
    }
    for (Oneof o : m.oneofs()) {
      slots.addAll(oneofSizeSlots(o));
    }
    slots.sort(Comparator.comparingInt(EncodeSlot::number));
    return slots;
  }

  /** The bounded {@code writeBodyPartN} / {@code sizePartN} helpers of a wide message. */
  private static List<Method> chunkParts(Message m) {
    List<Method> parts = new ArrayList<>();
    List<EncodeSlot> w = writeSlots(m);
    if (w.size() <= CodecTraits.CHUNK_SLOTS) {
      return parts;
    }
    for (int i = 0; i * CodecTraits.CHUNK_SLOTS < w.size(); i++) {
      var write =
          Method.named("writeBodyPart" + i)
              .private_()
              .static_()
              .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
              .param(m.type(), "v")
              .thrown(TypeRef.IO_EXCEPTION);
      for (EncodeSlot slot :
          w.subList(
              i * CodecTraits.CHUNK_SLOTS, Math.min(w.size(), (i + 1) * CodecTraits.CHUNK_SLOTS))) {
        write.body(slot.element());
      }
      parts.add(write.build());
    }
    List<EncodeSlot> z = sizeSlots(m);
    for (int i = 0; i * CodecTraits.CHUNK_SLOTS < z.size(); i++) {
      var size =
          Method.named("sizePart" + i)
              .private_()
              .static_()
              .returnType(TypeRef.Primitive.INT)
              .param(m.type(), "v")
              .thrown(TypeRef.IO_EXCEPTION)
              .body(Element.expr("int size = 0"));
      for (EncodeSlot slot :
          z.subList(
              i * CodecTraits.CHUNK_SLOTS, Math.min(z.size(), (i + 1) * CodecTraits.CHUNK_SLOTS))) {
        size.body(slot.element());
      }
      size.body(Element.ret("size"));
      parts.add(size.build());
    }
    return parts;
  }

  /**
   * The {@code void encodeTo(CodedOutputStream out, int fieldNum, Message v)} method: writes the
   * tag, length prefix, and body directly to {@code out} without allocating an intermediate {@code
   * byte[]}. Used by the parent codec for nested message fields.
   */
  private static Method encodeTo(Message m) {
    return Method.named("encodeTo")
        .public_()
        .static_()
        .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
        .param(TypeRef.Primitive.INT, "fieldNum")
        .param(m.type(), "v")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(
            Element.expr("int size = getSerializedSize(v)"),
            Element.expr("out.writeTag(fieldNum, 2)"),
            Element.expr("out.writeUInt32NoTag(size)"),
            Element.expr("writeBody(out, v)"))
        .build();
  }

  /**
   * The private {@code writeBody(CodedOutputStream out, Message v)} method: writes all fields
   * directly to {@code out}. Shared by {@link #encode} and {@link #encodeTo}.
   */
  private static Method writeBody(Message m) {
    var method =
        Method.named("writeBody")
            .private_()
            .static_()
            .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
            .param(m.type(), "v")
            .thrown(TypeRef.IO_EXCEPTION);

    List<EncodeSlot> slots = writeSlots(m);
    if (slots.size() <= CodecTraits.CHUNK_SLOTS) {
      for (EncodeSlot slot : slots) {
        method.body(slot.element());
      }
    } else {
      // Wide message: HotSpot does not JIT-compile a method over 8000 bytecodes by default
      // (HugeMethodLimit), so split the field writes into bounded private parts that the main
      // method calls in order.
      for (int i = 0; i * CodecTraits.CHUNK_SLOTS < slots.size(); i++) {
        method.body(Element.expr("writeBodyPart@0(out, v)", i));
      }
    }

    // Re-emit the unknown-fields carrier, if any, so unknown fields round-trip in wire order.
    Element unknownArm =
        If.condition("!v.unknownFields().isEmpty()")
            .body(Element.expr("v.unknownFields().writeTo(out)"))
            .build();
    method.body(unknownArm);
    return method.build();
  }

  /** The {@code int getSerializedSize(Message v)} method body. */
  private static Method getSerializedSize(Message m) {
    var method =
        Method.named("getSerializedSize")
            .public_()
            .static_()
            .returnType(TypeRef.Primitive.INT)
            .param(m.type(), "v")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(Element.expr("int size = 0"));

    List<EncodeSlot> slots = sizeSlots(m);
    if (slots.size() <= CodecTraits.CHUNK_SLOTS) {
      for (EncodeSlot slot : slots) {
        method.body(slot.element());
      }
    } else {
      for (int i = 0; i * CodecTraits.CHUNK_SLOTS < slots.size(); i++) {
        method.body(Element.expr("size += sizePart@0(v)", i));
      }
    }

    method.body(Element.expr("size += v.unknownFields().getSerializedSize()"), Element.ret("size"));
    return method.build();
  }

  /**
   * Size-computation slots for oneof members: mirrors {@link #oneofEncodeSlots} but emits {@code
   * size += CodedOutputStream.computeXxxSize(...)} instead of {@code out.writeXxx(...)}.
   */
  private static List<EncodeSlot> oneofSizeSlots(Oneof o) {
    String getter = "v." + o.componentName() + "()";
    List<EncodeSlot> slots = new ArrayList<>();
    for (Field f : o.members()) {
      String bnd = String.valueOf(f.name().charAt(0)) + "_";
      Object recName = caseType(o, f);
      WellKnownType wktMember = WktSourceMapping.resolve(f);
      boolean deferred = f.kind() == FieldKind.MAP;
      String cond = deferred ? "@0 instanceof @1" : "@0 instanceof @1 " + bnd;
      Element size;
      if (deferred) {
        size = Element.comment("oneof size for " + f.name() + " deferred");
      } else if (wktMember != null) {
        // A WKT member writes through the same expression the encode arm uses (Wkt.<method>,
        // Wkt.wrap, or DynamicWkt.encode), so its size is tag + length + those encoded bytes.
        size =
            Element.expr(
                "size += Wire.lenDelimSize(@0, @1)",
                f.number(),
                WktSourceMapping.sizeValue(f, wktMember, bnd + ".value()"));
      } else {
        size =
            switch (f.kind()) {
              case FieldKind.MESSAGE ->
                  Element.expr(
                      "size += Wire.lenDelimSize(@0, @1.getSerializedSize(@2))",
                      f.number(),
                      codecRef(f),
                      memberValue(o, f, bnd));
              case FieldKind.ENUM ->
                  Element.expr(
                      "size += @0.computeInt32Size(@1, @2.getNumber())",
                      TypeRefs.CODED_OUTPUT_STREAM,
                      f.number(),
                      memberValue(o, f, bnd));
              case FieldKind.SCALAR -> {
                WireScalar wire = ScalarCodec.wireScalar(f);
                if (wire == WireScalar.BYTES) {
                  yield Element.expr(
                      "size += @0.computeTagSize(@1) + @0.computeInt32Size(1, @2.size()) - 1"
                          + " + @2.size()",
                      TypeRefs.CODED_OUTPUT_STREAM,
                      f.number(),
                      memberValue(o, f, bnd));
                }
                if (CodecTraits.isFormatField(f)) {
                  yield Element.expr(
                      "size += Wire.lenDelimSize(@0, @1)",
                      f.number(),
                      FormatConversions.formatWireBytes(f, memberValue(o, f, bnd)));
                }
                String call = ScalarCodec.sizeCall(wire);
                yield Element.expr(
                    "size += @0.@1(@2, @3)",
                    TypeRefs.CODED_OUTPUT_STREAM,
                    call,
                    f.number(),
                    memberValue(o, f, bnd));
              }
              default -> Element.comment("unsupported oneof size kind " + f.kind());
            };
      }
      slots.add(new EncodeSlot(f.number(), If.condition(cond, getter, recName).body(size).build()));
    }
    return slots;
  }

  /**
   * The public {@code Message decode(byte[] inBytes) throws IOException} method. It hands the
   * {@code decodeBody} tag loop to {@code DecodeScope}, which bounds nesting depth and nested
   * bytes.
   */
  private static List<Method> scopedDecode(TypeRef returnType, TypeRef.Named codecType) {
    return List.of(
        Method.named("decode")
            .public_()
            .static_()
            .returnType(returnType)
            .param(TypeRef.BYTES, "inBytes")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                Element.ret("@0.decode(inBytes, @1::decodeBody)", TypeRefs.DECODE_SCOPE, codecType))
            .build(),
        // Protobuf merges a message field that occurs again on the wire into the one already
        // read, which is parsing the two serialized forms one after the other: the later
        // occurrence's set fields override, its repeated fields append, and the unknown fields of
        // both are kept.
        Method.named("decodeInto")
            .public_()
            .static_()
            .returnType(returnType)
            .param(Param.of(returnType, "base", Annotation.NULLABLE))
            .param(TypeRef.BYTES, "inBytes")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                Element.ret(
                    "base == null ? decode(inBytes) : decode(@0.concat(encode(base), inBytes))",
                    TypeRefs.WIRE))
            .build());
  }

  /** A field's decode arm, first allocating its collection local if it is still null. */
  private static Case lazyGuarded(Field f, Case c) {
    if (!CodecTraits.isLazyCollection(f)) {
      return c;
    }
    TypeRef impl = f.kind() == FieldKind.MAP ? TypeRefs.HASH_MAP : TypeRefs.ARRAY_LIST;
    List<Element> body = new ArrayList<>();
    body.add(
        If.condition("@0 == null", f.javaName())
            .body(Element.expr("@0 = new @1<>()", f.javaName(), impl))
            .build());
    body.addAll(c.body());
    return new Case(c.patterns(), body);
  }

  /**
   * One decode arm: the field number it matches, the local it assigns, the case itself, and whether
   * it reports violations (it catches a nested record's or a format value's).
   */
  private record DecodeArm(int number, String local, Case arm, boolean catches) {}

  /** The decode arms of every field, then every oneof member, in declaration order. */
  private static List<DecodeArm> decodeArms(Message m) {
    List<DecodeArm> arms = new ArrayList<>();
    for (Field f : m.fields()) {
      Case c = FieldCodecs.of(f).decodeCase(f);
      boolean catches = CodecTraits.catches(f);
      Case arm = catches ? catching(m, f, f.javaName(), c) : c;
      arms.add(
          new DecodeArm(f.number(), f.javaName(), wireGuarded(f, lazyGuarded(f, arm)), catches));
    }
    for (Oneof o : m.oneofs()) {
      for (Case c : emitOneofDecodeCase(o, m.type())) {
        int number = Integer.parseInt(c.patterns().get(0));
        Field member =
            o.members().stream().filter(x -> x.number() == number).findFirst().orElseThrow();
        boolean catches = CodecTraits.catches(member);
        Case arm = catches ? catching(m, member, member.javaName(), c) : c;
        arms.add(new DecodeArm(number, o.componentName(), wireGuarded(member, arm), catches));
      }
    }
    return arms;
  }

  /**
   * The arm with its body guarded: a violation raised while decoding the value is recorded under
   * the field (a repeated field's under the element index) and decoding continues.
   */
  private static Case catching(Message m, Field f, String property, Case c) {
    RawExpr report =
        f.isRepeated()
            ? RawExpr.of(
                "@0 = @1.nestedElement(@0, @2.class, \"@3\", @4.size(), violation$)",
                CodecTraits.VIOLATIONS,
                TypeRefs.VIOLATION_COLLECTOR,
                m.type(),
                property,
                f.javaName())
            : RawExpr.of(
                "@0 = @1.nested(@0, @2.class, \"@3\", violation$)",
                CodecTraits.VIOLATIONS,
                TypeRefs.VIOLATION_COLLECTOR,
                m.type(),
                property);
    return new Case(
        c.patterns(),
        List.of(
            Try.of(
                c.body(),
                TypeRefs.RECORD_VIOLATION_EXCEPTION,
                "violation$",
                List.of(Element.expr(report)))));
  }

  /**
   * The arm behind a wire-type check: a known field number arriving with another wire type is kept
   * as an unknown field, as protobuf-java does, instead of being misread.
   */
  private static Case wireGuarded(Field f, Case c) {
    int wt = FieldCodecs.of(f).wireType(f);
    // A repeated field that is not length-delimited (a numeric scalar or an enum) may arrive
    // packed.
    boolean packable = f.isRepeated() && wt != 2;
    RawExpr mismatch =
        packable
            ? RawExpr.of(
                "@0.tagWireType(tag) != @1 && @0.tagWireType(tag) != 2",
                TypeRefs.WIRE,
                String.valueOf(wt))
            : RawExpr.of("@0.tagWireType(tag) != @1", TypeRefs.WIRE, String.valueOf(wt));
    return new Case(
        c.patterns(),
        List.of(
            new If.Builder(mismatch)
                .body(Element.expr("unknown.add(in, tag)"))
                .else_(c.body())
                .build()));
  }

  /** The initializer of a field's decode local in a narrow message. */
  private static Element decodeLocal(Field f) {
    if (CodecTraits.isLazyCollection(f)) {
      return LocalVar.builder(f.type(), f.javaName()).assigned(RawExpr.of("null"));
    }
    if (WktSourceMapping.isWkt(f) && CodecTraits.isRequired(f)) {
      // A not_null well-known type starts absent, so a missing value reaches the constructor.
      return LocalVar.builder(f.type(), f.javaName()).assigned(RawExpr.of("null"));
    }
    return FieldCodecs.of(f).decodeLocal(f);
  }

  /** The record-constructor argument for a lazy collection: the local, or an immutable empty. */
  private static Object lazyResult(Field f) {
    TypeRef empty = f.kind() == FieldKind.MAP ? TypeRefs.MAP : TypeRefs.LIST;
    return RawExpr.of("@0 == null ? @1.of() : @0", f.javaName(), empty);
  }

  /**
   * A wide message's {@code decodeBody}: the tag loop writes into the message's {@code Builder} (a
   * mutable carrier, unlike the method locals the narrow path uses) so the field arms can be split
   * across bounded {@code decodePartN} methods that HotSpot can compile.
   */
  private static Method decodeWideBody(Message m) {
    return Method.named("decodeBody")
        .private_()
        .static_()
        .returnType(m.type())
        .param(TypeRef.BYTES, "inBytes")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(
            Element.expr("var dec = @0.start(inBytes)", TypeRefs.DECODER),
            Element.expr("var in = dec.in()"),
            Element.expr("var decodeCarrier = new @0()", m.type().sub("Builder")),
            Element.expr("var unknown = @0.builder()", TypeRefs.UNKNOWN_FIELDS),
            While.condition("true")
                .body(
                    LocalVar.builder(TypeRef.Primitive.INT, "tag")
                        .assigned("@0.readTag(in)", TypeRefs.WIRE),
                    If.condition("tag == 0").body(Element.of("break;")).build(),
                    If.condition(
                            "!decodeField(in, @0.tagFieldNumber(tag), tag, unknown, decodeCarrier)",
                            TypeRefs.WIRE)
                        .body(Element.expr("unknown.add(in, tag)"))
                        .build())
                .build(),
            Element.expr("decodeCarrier.unknownFields = unknown.build()"))
        .body(
            construct(
                m,
                RawExpr.of("decodeCarrier.build()"),
                "decodeCarrier." + CodecTraits.CARRIER_VIOLATIONS))
        .build();
  }

  /**
   * The statements that build the decoded record from {@code construction}: plain when decode
   * cannot report violations; otherwise the decode's violations ({@code violations}) are thrown
   * together with any the constructor reports for a missing not_null field.
   */
  private static List<Element> construct(Message m, RawExpr construction, String violations) {
    if (CodecTraits.hasRequired(m)) {
      return List.of(
          new LocalVar(List.of(Annotation.NULLABLE), m.type(), "decoded$", RawExpr.of("null")),
          Try.of(
              List.of(Element.expr(RawExpr.of("decoded$ = @0", construction))),
              TypeRefs.RECORD_VIOLATION_EXCEPTION,
              "violation$",
              List.of(
                  Element.expr(
                      RawExpr.of(
                          "@0 = @1.merge(@0, @2.class, violation$)",
                          violations,
                          TypeRefs.VIOLATION_COLLECTOR,
                          m.type())))),
          Element.ret(
              RawExpr.of("@0.result(@1, decoded$)", TypeRefs.VIOLATION_COLLECTOR, violations)));
    }
    if (CodecTraits.collectsDecode(m)) {
      return List.of(
          Element.expr(RawExpr.of("@0.throwIfAny(@1)", TypeRefs.VIOLATION_COLLECTOR, violations)),
          Element.ret(construction));
    }
    return List.of(Element.ret(construction));
  }

  /** The decode arms of a wide message, sorted by field number and chunked. */
  private static List<List<DecodeArm>> decodeChunks(Message m) {
    List<DecodeArm> arms = new ArrayList<>(decodeArms(m));
    arms.sort(Comparator.comparingInt(DecodeArm::number));
    List<List<DecodeArm>> chunks = new ArrayList<>();
    for (int i = 0; i < arms.size(); i += CodecTraits.CHUNK_SLOTS) {
      chunks.add(arms.subList(i, Math.min(arms.size(), i + CodecTraits.CHUNK_SLOTS)));
    }
    return chunks;
  }

  /**
   * {@code decodeField} (routes a field number to the part that owns its range) and the {@code
   * decodePartN} methods. Each arm reads its field out of the builder into a local, runs the
   * ordinary decode arm on it, and writes it back.
   */
  private static List<Method> decodeParts(Message m) {
    List<Method> methods = new ArrayList<>();
    if (!CodecTraits.isWide(m)) {
      return methods;
    }
    TypeRef.Named builder = m.type().sub("Builder");
    List<List<DecodeArm>> chunks = decodeChunks(m);
    var route =
        Method.named("decodeField")
            .private_()
            .static_()
            .returnType(TypeRef.Primitive.BOOLEAN)
            .param(TypeRefs.CODED_INPUT_STREAM, "in")
            .param(TypeRef.Primitive.INT, "decodeFieldNo")
            .param(TypeRef.Primitive.INT, "tag")
            .param(TypeRefs.UNKNOWN_FIELDS_BUILDER, "unknown")
            .param(builder, "decodeCarrier")
            .thrown(TypeRef.IO_EXCEPTION);
    for (int i = 0; i < chunks.size(); i++) {
      List<DecodeArm> chunk = chunks.get(i);
      if (i < chunks.size() - 1) {
        route.body(
            If.condition("decodeFieldNo <= @0", chunk.get(chunk.size() - 1).number())
                .body(
                    Element.ret("decodePart@0(in, decodeFieldNo, tag, unknown, decodeCarrier)", i))
                .build());
      } else {
        route.body(Element.ret("decodePart@0(in, decodeFieldNo, tag, unknown, decodeCarrier)", i));
      }

      Switch.Builder sw = Switch.on("decodeFieldNo");
      for (DecodeArm a : chunk) {
        List<Element> body = new ArrayList<>();
        body.add(Element.expr("var @0 = decodeCarrier.@0", a.local()));
        if (a.catches()) {
          body.add(
              Element.expr(
                  "var @0 = decodeCarrier.@1",
                  CodecTraits.VIOLATIONS,
                  CodecTraits.CARRIER_VIOLATIONS));
        }
        body.addAll(a.arm().body());
        body.add(Element.expr("decodeCarrier.@0 = @0", a.local()));
        if (a.catches()) {
          body.add(
              Element.expr(
                  "decodeCarrier.@1 = @0", CodecTraits.VIOLATIONS, CodecTraits.CARRIER_VIOLATIONS));
        }
        body.add(Element.ret("true"));
        sw.caseArm(new Case(a.arm().patterns(), body));
      }
      methods.add(
          Method.named("decodePart" + i)
              // Each arm reads its field's current value into a local the arm may only overwrite.
              .annotation(Annotation.suppressWarnings("UnusedVariable"))
              .private_()
              .static_()
              .returnType(TypeRef.Primitive.BOOLEAN)
              .param(TypeRefs.CODED_INPUT_STREAM, "in")
              .param(TypeRef.Primitive.INT, "decodeFieldNo")
              .param(TypeRef.Primitive.INT, "tag")
              .param(TypeRefs.UNKNOWN_FIELDS_BUILDER, "unknown")
              .param(builder, "decodeCarrier")
              .thrown(TypeRef.IO_EXCEPTION)
              .body(sw.build(), Element.ret("false"))
              .build());
    }
    methods.add(0, route.build());
    return methods;
  }

  /** The private {@code decodeBody} the scoped {@code decode} runs: one level's tag loop. */
  private static Method decodeBody(Message m, boolean jackson) {
    if (CodecTraits.isWide(m)) {
      return decodeWideBody(m);
    }
    var method =
        Method.named("decodeBody")
            .private_()
            .static_()
            .returnType(m.type())
            .param(TypeRef.BYTES, "inBytes")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                Element.expr("var dec = @0.start(inBytes)", TypeRefs.DECODER),
                Element.expr("var in = dec.in()"))

            // The unknown-fields accumulator, as a fresh builder.
            .body(Element.expr("var unknown = @0.builder()", TypeRefs.UNKNOWN_FIELDS));

    // Per-field local default-init. Repeated and map locals start null and are allocated on the
    // first element (see lazyGuarded); an absent collection is passed as an immutable empty one.
    for (Field f : m.fields()) {
      method.body(decodeLocal(f));
    }

    // Oneof locals: each defaults to null (the absent case). Proto3 oneof semantics: last
    // same-tag member seen wins, so a repeated same-tag member overwrites the prior value.
    for (Oneof o : m.oneofs()) {
      method.body(Element.expr("@0 @1 = null", o.iface(), o.componentName()));
    }
    if (CodecTraits.collectsDecode(m) || CodecTraits.hasRequired(m)) {
      // Created on the first violation only, so a valid decode allocates nothing for it.
      method.body(
          new LocalVar(
              List.of(Annotation.NULLABLE),
              TypeRefs.VIOLATION_COLLECTOR,
              CodecTraits.VIOLATIONS,
              RawExpr.of("null")));
    }

    // Tag loop: a while-loop wrapping a pattern-matching switch of tag-case arms.

    Switch.Builder switchB = Switch.on("@0.tagFieldNumber(tag)", TypeRefs.WIRE);
    for (DecodeArm a : decodeArms(m)) {
      switchB.caseArm(a.arm());
    }
    // Unknown fields go to the accumulator.
    switchB.defaultBody(Element.expr("unknown.add(in, tag)"));

    method.body(
        While.condition("true")
            .body(
                LocalVar.builder(TypeRef.Primitive.INT, "tag")
                    .assigned("@0.readTag(in)", TypeRefs.WIRE),
                If.condition("tag == 0").body(Element.of("break;")).build(),
                switchB.build())
            .build());

    // Construct the record, passing the carrier as the last argument.
    List<Object> allNames = new ArrayList<>();
    for (Field f : m.fields())
      allNames.add(CodecTraits.isLazyCollection(f) ? lazyResult(f) : f.javaName());
    // oneof components: pass the oneof local (assigned in the tag loop, or null).
    for (var oneof : m.oneofs()) allNames.add(oneof.componentName());
    if (jackson) allNames.add("null");
    allNames.add("unknown.build()");
    if (CodecTraits.hasRequired(m)) {
      // A missing not_null field reaches its @NonNull component as null; the constructor reports
      // it at runtime, merged with the decode's own violations below.
      method.annotation(Annotation.suppressWarnings("NullAway"));
    }
    RawExpr construction = RawExpr.of("new @0(@1)", m.type(), CommaList.of(allNames));
    return method.body(construct(m, construction, CodecTraits.VIOLATIONS)).build();
  }

  // --- Per-field encode ---

  // --- Per-field MESSAGE encode/decode ---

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
            codecRef(f)));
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
                codecRef(f),
                local)));
  }

  // --- Per-field MESSAGE decode case ---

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
   * The typed reference a codec body expression uses for a message/enum field, derived from the
   * field's typed model: a message field references the {@code <Element>Codec} nested inside the
   * element's type (a field's {@code type} is {@code List<Element>} for a repeated field, so the
   * element is its generic argument — NOT the {@code List} itself), and an enum field references
   * the type itself. The renderer resolves the reference (import, collision, in-scope drop); no
   * name string is built here.
   */
  private static TypeRef codecRef(Field f) {
    TypeRef element = f.type();
    if (f.label() == FieldLabel.REPEATED && element instanceof TypeRef.Named n) {
      // A repeated field's type is List<Element> with the element as its generic argument.
      // (A hand-built test field may omit it; then the element IS the type.)
      element = n.generics().isEmpty() ? element : n.generics().get(0);
    }
    if (f.kind() == FieldKind.MESSAGE && element instanceof TypeRef.Named n) {
      // The codec is nested inside the element's own type: <Element>.<Element>Codec.
      return n.sub(n.shortName() + "Codec");
    }
    return element;
  }

  // --- Per-field decode case ---

  /** MAP encode: iterate the map's entry set, encode each entry via its entry codec. */
  private static Element emitMapEncode(Field f) {
    String entryName = mapEntryName(f);
    return For.enhanced("var _e", "v.@0().entrySet()", f.javaName())
        .body(
            Element.expr(
                "@1.@1Codec.encodeTo(out, @0, new @1(_e.getKey(), _e.getValue()))",
                f.number(),
                entryName))
        .build();
  }

  // --- Helpers ---

  /** The entry record name for a MAP field: <CapitalizedFieldName>Entry. */
  private static String mapEntryName(Field f) {
    String javaName = f.javaName();
    String entryName =
        javaName.isEmpty() ? "" : Character.toUpperCase(javaName.charAt(0)) + javaName.substring(1);
    return entryName + "Entry";
  }

  /** Size computation for a WKT field: mirrors {@code WktSourceMapping.emitEncode}. */
  private static Element sizeWktEncode(Field f, WellKnownType entry) {
    int num = f.number();
    String getter = "v." + f.javaName() + "()";
    if (entry.nodeType() != null) {
      // A dynamic WKT writes through DynamicWkt.encode("<fqn>", value) (the same expression the
      // encode arm uses), so its size is tag + length + those encoded bytes.
      if (f.label() == FieldLabel.REPEATED) {
        return For.enhanced("var e", getter)
            .body(
                Element.expr(
                    "size += Wire.lenDelimSize(@0, @1.length)",
                    num,
                    WktSourceMapping.encodeValue(f, entry, "e")))
            .build();
      }
      return If.condition("@0 != null", getter)
          .body(
              Element.expr(
                  "size += Wire.lenDelimSize(@0, @1.length)",
                  num,
                  WktSourceMapping.encodeValue(f, entry, getter)))
          .build();
    }
    String methodName = entry.sizeMethod();
    if (f.label() == FieldLabel.REPEATED) {
      if (entry.hasZeroDefault()) {
        return For.enhanced("var e", getter)
            .body(
                Element.expr(
                    "size += Wire.lenDelimSize(@0, @1.@2(e))", num, TypeRefs.WKT, methodName))
            .build();
      }
      String kind = WktSourceMapping.wrapKind(entry);
      return For.enhanced("var e", getter)
          .body(
              Element.expr(
                  "size += Wire.lenDelimSize(@0, @1.wrapSize(@1.Wrap.@2, e))",
                  num,
                  TypeRefs.WKT,
                  kind))
          .build();
    }
    String sizeExpr;
    if (entry.hasZeroDefault()) {
      sizeExpr = "size += Wire.lenDelimSize(@1, @2.@3(@4))";
      Object[] args = {TypeRefs.CODED_OUTPUT_STREAM, num, TypeRefs.WKT, methodName, getter};
      String def = Objects.requireNonNull(entry.zeroDefault());
      return If.condition("@0 != null && !@0.equals(@1)", getter, def)
          .body(Element.expr(sizeExpr, args))
          .build();
    }
    sizeExpr = "size += Wire.lenDelimSize(@1, @2.wrapSize(@2.Wrap.@3, @4))";
    String kind = WktSourceMapping.wrapKind(entry);
    return If.condition("@0 != null", getter)
        .body(Element.expr(sizeExpr, TypeRefs.CODED_OUTPUT_STREAM, num, TypeRefs.WKT, kind, getter))
        .build();
  }

  /** Size computation for a MAP field: mirrors {@link #emitMapEncode}. */
  private static Element sizeMapEncode(Field f) {
    String entryName = mapEntryName(f);
    return For.enhanced("var _e", "v.@0().entrySet()", f.javaName())
        .body(
            Element.expr(
                "size += Wire.lenDelimSize(@0, @1.@1Codec.getSerializedSize(new @1(_e.getKey(), _e.getValue())))",
                f.number(),
                entryName))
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

  // --- Repeated scalar encode / decode ---

  /** Decode case for a MAP field: read the length-delimited entry, decode via its entry codec. */
  private static Case emitMapDecodeCase(Field f) {
    String entryName = mapEntryName(f);
    String local = f.javaName();
    int num = f.number();
    return Case.of(
        String.valueOf(num),
        Element.expr("var _entry = @0.@0Codec.decode(in.readByteArray())", entryName),
        Element.expr("@0.put(_entry.key(), _entry.value())", local));
  }

  // --- Oneof encode / decode ---

  /** One field's (or one oneof member's) encode statement, keyed by its field number. */
  private record EncodeSlot(int number, Element element) {}

  /**
   * One encode slot per oneof member: {@code if (v.<oneof>() instanceof <Wrapper> x_) { write }}.
   * Guarded writes (rather than one {@code switch} over the component) let each member sit at its
   * own field number among the regular fields, so the wire order matches protobuf-java's. Message
   * members dispatch through their nested codec; scalar / enum / well-known-type members through
   * the wire primitive (or Wkt bridge) that matches their field type.
   */
  private static List<EncodeSlot> oneofEncodeSlots(Oneof o) {
    String getter = "v." + o.componentName() + "()";
    List<EncodeSlot> slots = new ArrayList<>();
    for (Field f : o.members()) {
      String bnd = String.valueOf(f.name().charAt(0)) + "_";
      Object recName = caseType(o, f);
      WellKnownType wktMember = WktSourceMapping.resolve(f);
      Element write;
      if (wktMember != null) {
        // A well-known-type member: its native value through the Wkt / DynamicWkt bridge, written
        // whenever set (a oneof member has presence -- no default elision).
        String wm = wktMember.writeMethod();
        if (wktMember.nodeType() != null) {
          write =
              Element.expr(
                  "out.writeByteArray(@0, @1.encode(\"" + f.typeUrl() + "\", @2.value()))",
                  f.number(),
                  TypeRefs.DYNAMIC_WKT,
                  bnd);
        } else if (wm != null) {
          write = Element.expr("@0.@1(out, @2, @3.value())", TypeRefs.WKT, wm, f.number(), bnd);
        } else {
          write =
              Element.expr(
                  "@0.writeWrap(out, @1, @0.Wrap.@2, @3.value())",
                  TypeRefs.WKT,
                  f.number(),
                  WktSourceMapping.wrapKind(wktMember),
                  bnd);
        }
      } else if (f.isMessage()) {
        write =
            Element.expr(
                "@1.encodeTo(out, @0, @2)", f.number(), codecRef(f), memberValue(o, f, bnd));
      } else if (f.kind() == FieldKind.ENUM) {
        write =
            Element.expr("out.writeEnum(@0, @1.getNumber())", f.number(), memberValue(o, f, bnd));
      } else if (CodecTraits.isFormatField(f)) {
        // A format member writes the registry-formatted string: the wire stays STRING.
        write =
            Element.expr(
                "out.@0(@1, @2)",
                ScalarCodec.encodeCall(ScalarCodec.wireScalar(f)),
                f.number(),
                FormatConversions.formatWrite(f, memberValue(o, f, bnd)));
      } else {
        WireScalar wire = ScalarCodec.wireScalar(f);
        write =
            Element.expr(
                "out.@0(@1, @2" + (wire == WireScalar.BYTES ? ".toByteArray()" : "") + ")",
                ScalarCodec.encodeCall(wire),
                f.number(),
                memberValue(o, f, bnd));
      }
      slots.add(
          new EncodeSlot(
              f.number(),
              If.condition("@0 instanceof @1 @2", getter, recName, bnd).body(write).build()));
    }
    return slots;
  }

  /**
   * Emit the decode case for each member of the oneof: a {@code case fieldNumber -> { ...}} that
   * assigns the oneof's shared local. A message member decodes via its nested codec; a scalar/enum
   * member decodes via the wire read primitive and wraps in the per-member record.
   */
  private static List<Case> emitOneofDecodeCase(Oneof o, TypeRef.Named recordRef) {
    String cmp = o.componentName();
    List<Case> arms = new ArrayList<>();
    for (Field f : o.members()) {
      if (f.kind() == FieldKind.ENUM && WktSourceMapping.resolve(f) == null) {
        // A number no constant has stays in the unknown-field carrier and leaves the oneof as it
        // was, so it re-emits on encode.
        TypeRef wrapper = recordRef.sub(o.ifaceName()).sub(Oneof.valueRecordName(f));
        arms.add(
            Case.of(
                String.valueOf(f.number()),
                Element.expr("int _n = in.readEnum()"),
                Element.expr("var _e = @0.forNumberOrNull(_n)", f.type()),
                If.condition("_e == null")
                    .body(Element.expr("unknown.addVarint(@0, _n)", f.number()))
                    .else_(
                        o.isIdentity(f)
                            ? Element.expr("@0 = _e", cmp)
                            : Element.expr("@0 = new @1(_e)", cmp, wrapper))
                    .build()));
        continue;
      }
      arms.add(
          Case.of(
              String.valueOf(f.number()),
              Element.expr("@0 = @1", cmp, oneofDecodeRhs(o, f, recordRef))));
    }
    return arms;
  }

  /**
   * The arm's member value: the wrapper's {@code value()}, or the binding itself for an identity
   * case, whose binding already is the member value.
   */
  private static String memberValue(Oneof o, Field f, String bnd) {
    return o.isIdentity(f) ? bnd : bnd + ".value()";
  }

  /**
   * The type an arm tests and builds: the member's own type for an identity case, else the member's
   * wrapper record.
   */
  private static Object caseType(Oneof o, Field f) {
    return o.isIdentity(f) ? f.type() : o.ifaceName() + "." + Oneof.valueRecordName(f);
  }

  /**
   * The right-hand side of a oneof member's decode assignment: the per-member wrapper record's
   * constructor call carrying the decoded value.
   */
  private static RawExpr oneofDecodeRhs(Oneof o, Field f, TypeRef.Named recordRef) {
    String iface = o.ifaceName();
    // The per-member wrapper record, nested as <Record>.<Iface>.<Name>Value. The renderer drops
    // the in-scope enclosing segment, so it renders as <Iface>.<Name>Value.
    TypeRef wrapper = recordRef.sub(iface).sub(Oneof.valueRecordName(f));
    WellKnownType wktMember = WktSourceMapping.resolve(f);
    if (wktMember != null) {
      return RawExpr.of(
          "new @0(@1)", wrapper, WktSourceMapping.decodeValue(f, wktMember, "in.readByteArray()"));
    }
    if (o.isIdentity(f)) {
      // An identity case decodes straight to the member's own type: there is no wrapper to build.
      return f.isMessage()
          ? RawExpr.of(
              "@1.decodeInto(@2 instanceof @0 _w ? _w : null, in.readByteArray())",
              f.type(),
              codecRef(f),
              o.componentName())
          : RawExpr.of("@0.forNumber(in.readEnum())", f.type());
    }
    if (f.isMessage()) {
      // A message member that occurs again merges into the one the oneof already holds.
      return RawExpr.of(
          "new @0(@1.decodeInto(@2 instanceof @0 _w ? _w.value() : null, in.readByteArray()))",
          wrapper,
          codecRef(f),
          o.componentName());
    }
    // Scalar or enum member: wrap the decoded value in the per-member record.
    if (f.kind() == FieldKind.ENUM) {
      // The field's model type is the record enum, resolved in-package by the renderer.
      return RawExpr.of("new @0(@1.forNumber(in.readEnum()))", wrapper, f.type());
    }
    // Scalar member.
    WireScalar wire = ScalarCodec.wireScalar(f);
    String readCall = ScalarCodec.decodeCall(wire);
    return switch (wire) {
      case STRING ->
          CodecTraits.isFormatField(f)
              ? RawExpr.of(
                  "new @0(@1)",
                  wrapper,
                  FormatConversions.formatParse(f, RawExpr.of("in.readStringRequireUtf8()")))
              : RawExpr.of("new @0(in.readStringRequireUtf8())", wrapper);
      case BYTES ->
          RawExpr.of("new @0(@1.of(in.readBytes().toByteArray()))", wrapper, TypeRefs.BYTES);
      default -> RawExpr.of("new @0(@1)", wrapper, readCall);
    };
  }
}
