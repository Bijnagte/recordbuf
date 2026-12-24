package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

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

  /**
   * The runtime API level the generated code needs: {@code RuntimeApi.LEVEL} of the runtime
   * released with this generator. Raise both in the change that makes generated code call a runtime
   * member older runtimes lack.
   */
  private static final int RUNTIME_API_LEVEL = 1;

  private static ClassSpec doToCodec(Message m, boolean jackson) {
    // Type references in the codec body are TypeRef arguments of RawExpr, so the renderer's
    // collect walk registers and resolves them.
    String recName = m.type().shortName();
    String codecName = recName + "Codec";
    TypeRef.Named codecType = m.type().sub(codecName);
    return J.classType(codecType)
        .public_()
        .static_()
        .final_()
        .javadoc(J.doc("Wire codec for the @S0 record.", recName))
        .staticBlock(
            J.staticBlock(J.expr("@T0.require(@L1)", TypeRefs.RUNTIME_API, RUNTIME_API_LEVEL)))
        .constructor(J.constructor().private_().build())
        .method(encode(m))
        .method(encodeTo(m))
        .method(nestedSize(m.type()), writeNested(m.type()))
        .method(writeBody(m))
        .method(getSerializedSize(m.type()))
        .method(bodySize(m))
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
    return J.method("encode")
        .public_()
        .static_()
        .returns(TypeRef.BYTES)
        .param(m.type(), "v")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(
            J.var("sizes", "new @T0()", TypeRefs.SIZE_CACHE),
            J.local(TypeRef.Primitive.INT, "size", "bodySize(v, sizes)"),
            J.local(TypeRef.BYTES, "buf", "new byte[size]"),
            J.var("out", "@T0.newInstance(buf)", TypeRefs.CODED_OUTPUT_STREAM),
            J.expr("writeBody(out, v, sizes)"),
            J.expr("out.checkNoSpaceLeft()"),
            J.ret("buf"))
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
          J.method("writeBodyPart" + i)
              .annotation(J.suppressWarnings("UnusedVariable"))
              .private_()
              .static_()
              .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
              .param(m.type(), "v")
              .param(TypeRefs.SIZE_CACHE, "sizes")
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
          J.method("sizePart" + i)
              .annotation(J.suppressWarnings("UnusedVariable"))
              .private_()
              .static_()
              .returns(TypeRef.Primitive.INT)
              .param(m.type(), "v")
              .param(TypeRefs.SIZE_CACHE, "sizes")
              .thrown(TypeRef.IO_EXCEPTION)
              .body(J.local(TypeRef.Primitive.INT, "size", "0"));
      for (EncodeSlot slot :
          z.subList(
              i * CodecTraits.CHUNK_SLOTS, Math.min(z.size(), (i + 1) * CodecTraits.CHUNK_SLOTS))) {
        size.body(slot.element());
      }
      size.body(J.ret("size"));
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
    return J.method("encodeTo")
        .public_()
        .static_()
        .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
        .param(TypeRef.Primitive.INT, "fieldNum")
        .param(m.type(), "v")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(
            J.var("sizes", "new @T0()", TypeRefs.SIZE_CACHE),
            J.expr("nestedSize(v, sizes)"),
            J.expr("writeNested(out, fieldNum, v, sizes)"))
        .build();
  }

  /**
   * The {@code int nestedSize(Message v, SizeCache sizes)} method: the body size of a nested
   * message, recorded for {@code writeNested}.
   */
  static Method nestedSize(TypeRef type) {
    return J.method("nestedSize")
        .public_()
        .static_()
        .returns(TypeRef.Primitive.INT)
        .param(type, "v")
        .param(TypeRefs.SIZE_CACHE, "sizes")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(
            J.local(TypeRef.Primitive.INT, "slot", "sizes.reserve()"),
            J.local(TypeRef.Primitive.INT, "size", "bodySize(v, sizes)"),
            J.expr("sizes.set(slot, size)"),
            J.ret("size"))
        .build();
  }

  /** The nested write matching {@code nestedSize}: the length prefix comes from the cache. */
  static Method writeNested(TypeRef type) {
    return J.method("writeNested")
        .public_()
        .static_()
        .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
        .param(TypeRef.Primitive.INT, "fieldNum")
        .param(type, "v")
        .param(TypeRefs.SIZE_CACHE, "sizes")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(
            J.expr("out.writeTag(fieldNum, 2)"),
            J.expr("out.writeUInt32NoTag(sizes.next())"),
            J.expr("writeBody(out, v, sizes)"))
        .build();
  }

  /**
   * The private {@code writeBody(CodedOutputStream out, Message v)} method: writes all fields
   * directly to {@code out}. Shared by {@link #encode} and {@link #encodeTo}.
   */
  private static Method writeBody(Message m) {
    var method =
        J.method("writeBody")
            // Unused when the message has no nested message.
            .annotation(J.suppressWarnings("UnusedVariable"))
            .private_()
            .static_()
            .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
            .param(m.type(), "v")
            .param(TypeRefs.SIZE_CACHE, "sizes")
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
        method.body(J.expr("writeBodyPart@L0(out, v, sizes)", i));
      }
    }

    // Re-emit the unknown-fields carrier, if any, so unknown fields round-trip in wire order.
    Element unknownArm =
        J.ifThen("!v.unknownFields().isEmpty()")
            .body(J.expr("v.unknownFields().writeTo(out)"))
            .build();
    method.body(unknownArm);
    return method.build();
  }

  /** The public {@code int getSerializedSize(Message v)} method. */
  static Method getSerializedSize(TypeRef type) {
    return J.method("getSerializedSize")
        .public_()
        .static_()
        .returns(TypeRef.Primitive.INT)
        .param(type, "v")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(J.ret("bodySize(v, new @T0())", TypeRefs.SIZE_CACHE))
        .build();
  }

  /** The {@code int bodySize(Message v, SizeCache sizes)} method body. */
  private static Method bodySize(Message m) {
    var method =
        J.method("bodySize")
            .annotation(J.suppressWarnings("UnusedVariable"))
            .private_()
            .static_()
            .returns(TypeRef.Primitive.INT)
            .param(m.type(), "v")
            .param(TypeRefs.SIZE_CACHE, "sizes")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(J.local(TypeRef.Primitive.INT, "size", "0"));

    List<EncodeSlot> slots = sizeSlots(m);
    if (slots.size() <= CodecTraits.CHUNK_SLOTS) {
      for (EncodeSlot slot : slots) {
        method.body(slot.element());
      }
    } else {
      for (int i = 0; i * CodecTraits.CHUNK_SLOTS < slots.size(); i++) {
        method.body(J.expr("size += sizePart@L0(v, sizes)", i));
      }
    }

    method.body(J.expr("size += v.unknownFields().getSerializedSize()"), J.ret("size"));
    return method.build();
  }

  /**
   * Size-computation slots for oneof members: mirrors {@link #oneofEncodeSlots} but emits {@code
   * size += CodedOutputStream.computeXxxSize(...)} instead of {@code out.writeXxx(...)}.
   */
  private static List<EncodeSlot> oneofSizeSlots(Oneof o) {
    RawExpr getter = CodecTraits.accessor(o.componentName());
    List<EncodeSlot> slots = new ArrayList<>();
    for (Field f : o.members()) {
      String bnd = String.valueOf(f.name().charAt(0)) + "_";
      Element size = FieldCodecs.of(f).sizeValue(f, memberValue(o, f, bnd));
      slots.add(
          new EncodeSlot(
              f.number(),
              J.ifThen("@E0 instanceof @E1 @N2", getter, caseType(o, f), bnd).body(size).build()));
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
        J.method("decode")
            .public_()
            .static_()
            .returns(returnType)
            .param(TypeRef.BYTES, "inBytes")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(J.ret("@T0.decode(inBytes, @T1::decodeBody)", TypeRefs.DECODE_SCOPE, codecType))
            .build(),
        // A nested message is read in place from the parent's input.
        J.method("decodeNested")
            .public_()
            .static_()
            .returns(returnType)
            .param(TypeRefs.CODED_INPUT_STREAM, "in")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(J.ret("@T0.nested(in, @T1::decodeBody)", TypeRefs.DECODE_SCOPE, codecType))
            .build(),
        // Protobuf merges by parsing the two serialized forms one after the other: the later bytes'
        // set fields override, their repeated fields append, and the unknown fields of both are
        // kept. Field decoding collects its repeats instead (PendingMerges), to merge them once.
        J.method("decodeInto")
            .public_()
            .static_()
            .returns(returnType)
            .param(J.param(returnType, "base", Annotation.NULLABLE))
            .param(TypeRef.BYTES, "inBytes")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                J.ret(
                    "base == null ? decode(inBytes) : decode(@T0.concat(encode(base), inBytes))",
                    TypeRefs.WIRE))
            .build());
  }

  /** A field's decode arm, first allocating its collection local if it is still null. */
  private static Case lazyGuarded(Field f, Case c) {
    if (!CodecTraits.isLazyCollection(f)) {
      return c;
    }
    TypeRef impl = f.isMap() ? TypeRefs.HASH_MAP : TypeRefs.ARRAY_LIST;
    List<Element> body = new ArrayList<>();
    body.add(
        J.ifThen("@N0 == null", CodecTraits.local(f.javaName()))
            .body(J.expr("@N0 = new @T1<>()", CodecTraits.local(f.javaName()), impl))
            .build());
    body.addAll(c.body());
    return J.caseArm(c.patterns(), body.toArray(new Element[0]));
  }

  /**
   * One decode arm: the field number it matches, the local it assigns, the case itself, and whether
   * it reports violations (it catches a nested record's or a format value's).
   */
  private record DecodeArm(
      int number,
      String local,
      Case arm,
      boolean catches,
      boolean merges,
      @Nullable TypeRef localType) {}

  /** The decode arms of every field, then every oneof member, in declaration order. */
  private static List<DecodeArm> decodeArms(Message m) {
    List<DecodeArm> arms = new ArrayList<>();
    for (Field f : m.fields()) {
      Case c = FieldCodecs.of(f).decodeCase(f);
      boolean catches = CodecTraits.catches(f);
      Case arm = catches ? catching(m, f, f.javaName(), c) : c;
      arms.add(
          new DecodeArm(
              f.number(),
              f.javaName(),
              wireGuarded(f, lazyGuarded(f, arm)),
              catches,
              CodecTraits.mergedFields(m).contains(f),
              f.type()));
    }
    for (Oneof o : m.oneofs()) {
      for (Case c : emitOneofDecodeCase(o, m.type())) {
        int number = Integer.parseInt(c.patterns().get(0));
        Field member =
            o.members().stream().filter(x -> x.number() == number).findFirst().orElseThrow();
        boolean catches = CodecTraits.catches(member);
        Case guarded = catches ? catching(m, member, member.javaName(), c) : c;
        Case arm = discardingSiblings(o, member, guarded);
        boolean merges = o.members().stream().anyMatch(CodecTraits.mergedFields(m)::contains);
        arms.add(
            new DecodeArm(
                number, o.componentName(), wireGuarded(member, arm), catches, merges, null));
      }
    }
    return arms;
  }

  /** A oneof member's arm, first dropping what is pending for the members it replaces. */
  private static Case discardingSiblings(Oneof o, Field member, Case c) {
    List<Element> discards = new ArrayList<>();
    for (Field sibling : o.members()) {
      if (sibling.number() != member.number() && sibling.shape() instanceof FieldShape.Message) {
        discards.add(J.expr("@N0.discard(@L1)", CodecTraits.MERGES, sibling.number()));
      }
    }
    if (discards.isEmpty()) {
      return c;
    }
    List<Element> body = new ArrayList<>();
    body.add(J.ifThen("@N0 != null", CodecTraits.MERGES).body(discards).build());
    body.addAll(c.body());
    return J.caseArm(c.patterns(), body.toArray(new Element[0]));
  }

  /**
   * After the last field: decodes each field that occurred more than once from all its occurrences.
   *
   * @param target what the decoded values are assigned through: empty for locals, the carrier's
   *     name and a dot in a wide message
   * @param merges the expression holding the pending merges
   * @param violations the expression holding the violation collector
   */
  private static List<Element> applyMerges(
      Message m, String target, String merges, String violations) {
    List<Element> merged = new ArrayList<>();
    for (Field f : CodecTraits.mergedFields(m)) {
      TypeRef codec = MessageCodec.codecRef(f);
      Element assign = mergedAssignment(m, f, target, merges, codec);
      if (CodecTraits.catches(f)) {
        assign =
            J.tryCatch(
                List.of(assign),
                TypeRefs.RECORD_VIOLATION_EXCEPTION,
                "violation$",
                List.of(
                    J.expr(
                        "@N0 = @T1.nested(@N0, @T2.class, @S3, violation$)",
                        violations,
                        TypeRefs.VIOLATION_COLLECTOR,
                        m.type(),
                        f.javaName())));
      }
      merged.add(J.ifThen("@N0.holds(@L1)", merges, f.number()).body(assign).build());
    }
    if (merged.isEmpty()) {
      return List.of();
    }
    return List.of(J.ifThen("@N0 != null", merges).body(merged).build());
  }

  private static Element mergedAssignment(
      Message m, Field f, String target, String merges, TypeRef codec) {
    RawExpr decoded = J.raw("@T0.decode(@N1.bytes(@L2))", codec, merges, f.number());
    for (Oneof o : m.oneofs()) {
      if (o.members().contains(f)) {
        String held =
            target.isEmpty() ? CodecTraits.local(o.componentName()) : target + o.componentName();
        return o.isIdentity(f)
            ? J.expr("@N0 = @E1", held, decoded)
            : J.expr(
                "@N0 = new @T1(@E2)",
                held,
                m.type().sub(o.ifaceName()).sub(Oneof.valueRecordName(f)),
                decoded);
      }
    }
    return J.expr(
        "@N0 = @E1",
        target.isEmpty() ? CodecTraits.local(f.javaName()) : target + f.javaName(),
        decoded);
  }

  /**
   * The arm with its body guarded: a violation raised while decoding the value is recorded under
   * the field (a repeated field's under the element index) and decoding continues.
   */
  private static Case catching(Message m, Field f, String property, Case c) {
    RawExpr report =
        f.isRepeated()
            ? J.raw(
                "@N0 = @T1.nestedElement(@N0, @T2.class, @S3, @N4.size(), violation$)",
                CodecTraits.VIOLATIONS,
                TypeRefs.VIOLATION_COLLECTOR,
                m.type(),
                property,
                CodecTraits.local(f.javaName()))
            : J.raw(
                "@N0 = @T1.nested(@N0, @T2.class, @S3, violation$)",
                CodecTraits.VIOLATIONS,
                TypeRefs.VIOLATION_COLLECTOR,
                m.type(),
                property);
    return J.caseArm(
        c.patterns(),
        J.tryCatch(
            c.body(), TypeRefs.RECORD_VIOLATION_EXCEPTION, "violation$", List.of(J.expr(report))));
  }

  /**
   * The arm behind a wire-type check: a known field number arriving with another wire type is kept
   * as an unknown field, as protobuf-java does, instead of being misread.
   */
  private static Case wireGuarded(Field f, Case c) {
    int wt = FieldCodecs.of(f).wireType(f);
    // A repeated field that is not length-delimited (a numeric scalar or an enum) may arrive
    // packed.
    boolean packable = f.isRepeated() && wt != 2 && wt != GroupCodec.WIRE_TYPE;
    RawExpr mismatch =
        packable
            ? J.raw("@T0.tagWireType(tag) != @L1 && @T0.tagWireType(tag) != 2", TypeRefs.WIRE, wt)
            : J.raw("@T0.tagWireType(tag) != @L1", TypeRefs.WIRE, wt);
    List<Element> body = new ArrayList<>(c.body());
    if (f.facts().delimited()) {
      body.add(0, GroupCodec.readGroup());
    }
    return J.caseArm(
        c.patterns(), J.ifThen(mismatch).body(J.expr("unknown.add(in, tag)")).else_(body).build());
  }

  /** The initializer of a field's decode local in a narrow message. */
  private static Element decodeLocal(Field f) {
    if (CodecTraits.isLazyCollection(f)) {
      return J.local(f.type(), CodecTraits.local(f.javaName()), "null");
    }
    return FieldCodecs.of(f).decodeLocal(f);
  }

  /** The record-constructor argument for a lazy collection: the local, or an immutable empty. */
  private static RawExpr lazyResult(Field f) {
    TypeRef empty = f.isMap() ? TypeRefs.MAP : TypeRefs.LIST;
    return J.raw("@N0 == null ? @T1.of() : @N0", CodecTraits.local(f.javaName()), empty);
  }

  /**
   * A wide message's {@code decodeBody}: the tag loop writes into the message's {@code Builder} (a
   * mutable carrier, unlike the method locals the narrow path uses) so the field arms can be split
   * across bounded {@code decodePartN} methods that HotSpot can compile.
   */
  private static Method decodeWideBody(Message m) {
    return J.method("decodeBody")
        .private_()
        .static_()
        .returns(m.type())
        .param(TypeRefs.CODED_INPUT_STREAM, "in")
        .thrown(TypeRef.IO_EXCEPTION)
        .body(
            J.var("decodeCarrier", "new @T0()", m.type().sub("Builder")),
            J.var("unknown", "@T0.builder()", TypeRefs.UNKNOWN_FIELDS),
            J.whileLoop("true")
                .body(
                    J.local(TypeRef.Primitive.INT, "tag", "@T0.readTag(in)", TypeRefs.WIRE),
                    J.ifThen("tag == 0").body(J.breakLoop()).build(),
                    J.ifThen(
                            "!decodeField(in, @T0.tagFieldNumber(tag), tag, unknown, decodeCarrier)",
                            TypeRefs.WIRE)
                        .body(J.expr("unknown.add(in, tag)"))
                        .build())
                .build(),
            J.expr("decodeCarrier.unknownFields = unknown.build()"))
        .body(
            applyMerges(
                m,
                "decodeCarrier.",
                "decodeCarrier." + CodecTraits.CARRIER_MERGES,
                "decodeCarrier." + CodecTraits.CARRIER_VIOLATIONS))
        .body(
            construct(
                m,
                J.raw("decodeCarrier.build()"),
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
          J.local(m.type(), "decoded$", "null").annotation(Annotation.NULLABLE),
          J.tryCatch(
              List.of(J.expr("decoded$ = @E0", construction)),
              TypeRefs.RECORD_VIOLATION_EXCEPTION,
              "violation$",
              List.of(
                  J.expr(
                      "@N0 = @T1.merge(@N0, @T2.class, violation$)",
                      violations,
                      TypeRefs.VIOLATION_COLLECTOR,
                      m.type()))),
          J.ret("@T0.result(@N1, decoded$)", TypeRefs.VIOLATION_COLLECTOR, violations));
    }
    if (CodecTraits.collectsDecode(m)) {
      return List.of(
          J.expr("@T0.throwIfAny(@N1)", TypeRefs.VIOLATION_COLLECTOR, violations),
          J.ret(construction));
    }
    return List.of(J.ret(construction));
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
        J.method("decodeField")
            .private_()
            .static_()
            .returns(TypeRef.Primitive.BOOLEAN)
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
            J.ifThen("decodeFieldNo <= @L0", chunk.get(chunk.size() - 1).number())
                .body(J.ret("decodePart@L0(in, decodeFieldNo, tag, unknown, decodeCarrier)", i))
                .build());
      } else {
        route.body(J.ret("decodePart@L0(in, decodeFieldNo, tag, unknown, decodeCarrier)", i));
      }

      Switch.Builder sw = J.switchOn("decodeFieldNo");
      for (DecodeArm a : chunk) {
        List<Element> body = new ArrayList<>();
        body.add(
            a.localType() != null
                ? J.local(
                    a.localType(), CodecTraits.local(a.local()), "decodeCarrier.@N0", a.local())
                : J.var(CodecTraits.local(a.local()), "decodeCarrier.@N0", a.local()));
        if (a.catches()) {
          body.add(
              J.var(CodecTraits.VIOLATIONS, "decodeCarrier.@N0", CodecTraits.CARRIER_VIOLATIONS));
        }
        if (a.merges()) {
          body.add(J.var(CodecTraits.MERGES, "decodeCarrier.@N0", CodecTraits.CARRIER_MERGES));
        }
        body.addAll(a.arm().body());
        body.add(J.expr("decodeCarrier.@N0 = @N1", a.local(), CodecTraits.local(a.local())));
        if (a.merges()) {
          body.add(
              J.expr("decodeCarrier.@N0 = @N1", CodecTraits.CARRIER_MERGES, CodecTraits.MERGES));
        }
        if (a.catches()) {
          body.add(
              J.expr(
                  "decodeCarrier.@N1 = @N0",
                  CodecTraits.VIOLATIONS,
                  CodecTraits.CARRIER_VIOLATIONS));
        }
        body.add(J.ret("true"));
        sw.caseArm(J.caseArm(a.arm().patterns(), body.toArray(new Element[0])));
      }
      methods.add(
          J.method("decodePart" + i)
              // Each arm reads its field's current value into a local the arm may only overwrite.
              .annotation(J.suppressWarnings("UnusedVariable"))
              .private_()
              .static_()
              .returns(TypeRef.Primitive.BOOLEAN)
              .param(TypeRefs.CODED_INPUT_STREAM, "in")
              .param(TypeRef.Primitive.INT, "decodeFieldNo")
              .param(TypeRef.Primitive.INT, "tag")
              .param(TypeRefs.UNKNOWN_FIELDS_BUILDER, "unknown")
              .param(builder, "decodeCarrier")
              .thrown(TypeRef.IO_EXCEPTION)
              .body(sw.build(), J.ret("false"))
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
        J.method("decodeBody")
            .private_()
            .static_()
            .returns(m.type())
            .param(TypeRefs.CODED_INPUT_STREAM, "in")
            .thrown(TypeRef.IO_EXCEPTION)

            // The unknown-fields accumulator, as a fresh builder.
            .body(J.var("unknown", "@T0.builder()", TypeRefs.UNKNOWN_FIELDS));

    // Per-field local default-init. Repeated and map locals start null and are allocated on the
    // first element (see lazyGuarded); an absent collection is passed as an immutable empty one.
    for (Field f : m.fields()) {
      method.body(decodeLocal(f));
    }

    // Oneof locals: each defaults to null (the absent case). Proto3 oneof semantics: last
    // same-tag member seen wins, so a repeated same-tag member overwrites the prior value.
    for (Oneof o : m.oneofs()) {
      method.body(J.local(o.iface(), CodecTraits.local(o.componentName()), "null"));
    }
    if (CodecTraits.collectsDecode(m) || CodecTraits.hasRequired(m)) {
      // Created on the first violation only, so a valid decode allocates nothing for it.
      method.body(
          J.local(TypeRefs.VIOLATION_COLLECTOR, CodecTraits.VIOLATIONS, "null")
              .annotation(Annotation.NULLABLE));
    }

    if (!CodecTraits.mergedFields(m).isEmpty()) {
      method.body(
          J.local(TypeRefs.PENDING_MERGES, CodecTraits.MERGES, "null")
              .annotation(Annotation.NULLABLE));
    }

    // Tag loop: a while-loop wrapping a pattern-matching switch of tag-case arms.

    Switch.Builder switchB = J.switchOn("@T0.tagFieldNumber(tag)", TypeRefs.WIRE);
    for (DecodeArm a : decodeArms(m)) {
      switchB.caseArm(a.arm());
    }
    // Unknown fields go to the accumulator.
    switchB.defaultBody(J.expr("unknown.add(in, tag)"));

    method.body(
        J.whileLoop("true")
            .body(
                J.local(TypeRef.Primitive.INT, "tag", "@T0.readTag(in)", TypeRefs.WIRE),
                J.ifThen("tag == 0").body(J.breakLoop()).build(),
                switchB.build())
            .build());
    method.body(applyMerges(m, "", CodecTraits.MERGES, CodecTraits.VIOLATIONS));

    // Construct the record, passing the carrier as the last argument.
    List<Formattable> allNames = new ArrayList<>();
    for (Field f : m.fields()) {
      allNames.add(
          CodecTraits.isLazyCollection(f)
              ? lazyResult(f)
              : J.raw("@N0", CodecTraits.local(f.javaName())));
    }
    // oneof components: pass the oneof local (assigned in the tag loop, or null).
    for (var oneof : m.oneofs()) {
      allNames.add(J.raw("@N0", CodecTraits.local(oneof.componentName())));
    }
    if (jackson) {
      allNames.add(J.raw("null"));
    }
    allNames.add(J.raw("unknown.build()"));
    if (CodecTraits.hasRequired(m)) {
      // A missing not_null field reaches its @NonNull component as null; the constructor reports
      // it at runtime, merged with the decode's own violations below.
      method.annotation(J.suppressWarnings("NullAway"));
    }
    RawExpr construction = J.raw("new @T0(@E1)", m.type(), J.commaList(allNames));
    return method.body(construct(m, construction, CodecTraits.VIOLATIONS)).build();
  }

  // --- Oneof encode / decode ---

  /** One field's (or one oneof member's) encode statement, keyed by its field number. */
  private record EncodeSlot(int number, Element element) {}

  /**
   * One encode slot per oneof member: {@code if (v.<oneof>() instanceof <Wrapper> x_) { write }}.
   * Guarded writes (rather than one {@code switch} over the component) let each member sit at its
   * own field number among the regular fields, so the wire order matches protobuf-java's. The
   * member's value is written by the strategy of its shape.
   */
  private static List<EncodeSlot> oneofEncodeSlots(Oneof o) {
    RawExpr getter = CodecTraits.accessor(o.componentName());
    List<EncodeSlot> slots = new ArrayList<>();
    for (Field f : o.members()) {
      String bnd = String.valueOf(f.name().charAt(0)) + "_";
      Element write = FieldCodecs.of(f).writeValue(f, memberValue(o, f, bnd));
      slots.add(
          new EncodeSlot(
              f.number(),
              J.ifThen("@E0 instanceof @E1 @N2", getter, caseType(o, f), bnd).body(write).build()));
    }
    return slots;
  }

  /**
   * Emit the decode case for each member of the oneof: a {@code case fieldNumber -> { ...}} that
   * assigns the oneof's shared local. The member's shape reads the value; here it is stored as the
   * member's own type for an identity case, else in the member's wrapper record.
   */
  private static List<Case> emitOneofDecodeCase(Oneof o, TypeRef.Named recordRef) {
    String cmp = CodecTraits.local(o.componentName());
    List<Case> arms = new ArrayList<>();
    for (Field f : o.members()) {
      // The per-member wrapper record, nested as <Record>.<Iface>.<Name>Value. The renderer drops
      // the in-scope enclosing segment, so it renders as <Iface>.<Name>Value.
      TypeRef wrapper = recordRef.sub(o.ifaceName()).sub(Oneof.valueRecordName(f));
      boolean identity = o.isIdentity(f);
      RawExpr held =
          identity
              ? J.raw("@N0 instanceof @T1 _w ? _w : null", cmp, f.type())
              : J.raw("@N0 instanceof @T1 _w ? _w.value() : null", cmp, wrapper);
      Function<RawExpr, Element> assign =
          identity
              ? value -> J.expr("@N0 = @E1", cmp, value)
              : value -> J.expr("@N0 = new @T1(@E2)", cmp, wrapper, value);
      arms.add(FieldCodecs.of(f).decodeValueCase(f, held, assign));
    }
    return arms;
  }

  /**
   * The arm's member value: the wrapper's {@code value()}, or the binding itself for an identity
   * case, whose binding already is the member value.
   */
  private static RawExpr memberValue(Oneof o, Field f, String bnd) {
    return o.isIdentity(f) ? J.raw("@N0", bnd) : J.raw("@N0.value()", bnd);
  }

  /**
   * The type an arm tests and builds: the member's own type for an identity case, else the member's
   * wrapper record.
   */
  private static RawExpr caseType(Oneof o, Field f) {
    return o.isIdentity(f)
        ? J.raw("@T0", f.type())
        : J.raw("@N0.@N1", o.ifaceName(), Oneof.valueRecordName(f));
  }
}
