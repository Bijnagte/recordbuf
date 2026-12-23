package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WireScalar;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The codec of a scalar field, singular or repeated: packed and unpacked framing, presence, format
 * fields and defaults. The wire primitives it names are shared with the map-entry codec and the
 * oneof members, which call its static helpers.
 */
final class ScalarCodec implements FieldCodec {

  static final ScalarCodec INSTANCE = new ScalarCodec();

  private ScalarCodec() {}

  @Override
  public Element writeSlot(Field f) {
    return f.isRepeated() ? emitRepeatedScalarEncode(f) : emitScalarEncode(f);
  }

  @Override
  public Element sizeSlot(Field f) {
    return f.isRepeated() ? sizeRepeatedScalarEncode(f) : sizeScalarEncode(f);
  }

  @Override
  public Element decodeLocal(Field f) {
    FieldShape.Scalar scalar = scalarShape(f);
    if (f.isNullable()) {
      // Optional scalar starts at null and is set on its tag.
      TypeRef localType =
          CodecTraits.isFormatField(f) ? f.type() : TypeRef.boxedFor(scalar.proto().protoName());
      return J.local(localType, CodecTraits.local(f.javaName()), "null");
    }
    return J.local(
        decodeLocalType(f),
        CodecTraits.local(f.javaName()),
        "@T0.@N1()",
        TypeRefs.CODEC_DEFAULTS,
        defaultMethod(f));
  }

  @Override
  public Case decodeCase(Field f) {
    return f.isRepeated() ? emitRepeatedScalarDecodeCase(f) : emitScalarDecodeCase(f);
  }

  @Override
  public int wireType(Field f) {
    return wireType(wireScalar(f));
  }

  /** The wire type a scalar is written with. */
  static int wireType(WireScalar wire) {
    return switch (wire) {
      case STRING, BYTES -> 2;
      case DOUBLE, FIXED64 -> 1;
      case FLOAT, FIXED32 -> 5;
      case INT32, UINT32, SINT_32, INT64, UINT64, SINT_64, BOOL -> 0;
    };
  }

  @Override
  public boolean catchesViolations(Field f) {
    return CodecTraits.isFormatField(f);
  }

  @Override
  public Element writeValue(Field f, RawExpr value) {
    WireScalar wire = wireScalar(f);
    if (CodecTraits.isFormatField(f)) {
      // A format member writes the registry-formatted string: the wire stays STRING.
      return J.expr(
          "out.@N0(@L1, @E2)",
          encodeCall(wire),
          f.number(),
          FormatConversions.formatWrite(f, value));
    }
    return J.expr(
        wire == WireScalar.BYTES ? "out.@N0(@L1, @E2.toByteArray())" : "out.@N0(@L1, @E2)",
        encodeCall(wire),
        f.number(),
        value);
  }

  @Override
  public Element sizeValue(Field f, RawExpr value) {
    WireScalar wire = wireScalar(f);
    if (wire == WireScalar.BYTES) {
      return J.expr(
          "size += @T0.computeTagSize(@L1) + @T0.computeInt32Size(1, @E2.size()) - 1 + @E2.size()",
          TypeRefs.CODED_OUTPUT_STREAM,
          f.number(),
          value);
    }
    if (CodecTraits.isFormatField(f)) {
      return J.expr(
          "size += @T2.lenDelimSize(@L0, @E1)",
          f.number(),
          FormatConversions.formatWireBytes(f, value),
          TypeRefs.WIRE);
    }
    return J.expr(
        "size += @T0.@N1(@L2, @E3)",
        TypeRefs.CODED_OUTPUT_STREAM,
        sizeCall(wire),
        f.number(),
        value);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<RawExpr, Element> assign) {
    RawExpr decoded =
        switch (wireScalar(f)) {
          case STRING ->
              CodecTraits.isFormatField(f)
                  ? FormatConversions.formatParse(f, J.raw("in.readStringRequireUtf8()"))
                  : J.raw("in.readStringRequireUtf8()");
          case BYTES -> J.raw("@T0.read(in)", TypeRefs.BYTES);
          case INT32,
              UINT32,
              SINT_32,
              FIXED32,
              INT64,
              UINT64,
              SINT_64,
              FIXED64,
              FLOAT,
              DOUBLE,
              BOOL ->
              decodeCall(wireScalar(f));
        };
    return J.caseArm(String.valueOf(f.number()), assign.apply(decoded));
  }

  private static FieldShape.Scalar scalarShape(Field f) {
    if (f.shape() instanceof FieldShape.Scalar scalar) {
      return scalar;
    }
    throw new UnsupportedOperationException("not a scalar field: " + f.name());
  }

  private static Element emitScalarEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    int num = f.number();
    WireScalar wire = wireScalar(f);
    String call = encodeCall(wire);
    if (f.isNullable()) {
      // Optional scalar or string: @Nullable wrapper, skipped when null.
      return J.ifThen("@E0 != null", getter)
          .body(
              J.expr(
                  "out.@N0(@L1, @E2)",
                  call,
                  num,
                  CodecTraits.isFormatField(f) ? FormatConversions.formatWrite(f, getter) : getter))
          .build();
    }
    Element encoded =
        switch (wire) {
          case STRING ->
              J.ifThen("!@E0.isEmpty()", getter)
                  .body(J.expr("out.@N0(@L1, @E2)", call, num, getter))
                  .build();
          case BYTES ->
              J.ifThen("!@E0.isEmpty()", getter)
                  .body(J.expr("out.@N0(@L1, @E2.toByteArray())", call, num, getter))
                  .build();
          default ->
              nonDefault(f, getter).body(J.expr("out.@N0(@L1, @E2)", call, num, getter)).build();
        };
    return encoded;
  }

  private static Element emitRepeatedScalarEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    int num = f.number();
    WireScalar wire = wireScalar(f);
    // Length-delimited scalars are never packed: one tagged field per element, the empty string /
    // bytes included (unlike a singular field, a repeated element has no default to elide).
    if (wire == WireScalar.STRING || wire == WireScalar.BYTES) {
      if (CodecTraits.isFormatField(f)) {
        // A format element encodes through its rendered wire string (the registry formats it).
        return J.forEachVar("_x", "@E0", getter)
            .body(
                J.expr(
                    "out.@N0(@L1, @E2)",
                    encodeCall(wire),
                    num,
                    FormatConversions.formatWrite(f, J.raw("_x"))))
            .build();
      }
      RawExpr element = wire == WireScalar.BYTES ? J.raw("_x.toByteArray()") : J.raw("_x");
      return J.forEachVar("_x", "@E0", getter)
          .body(J.expr("out.@N0(@L1, @E2)", encodeCall(wire), num, element))
          .build();
    }
    if (f.facts().unpacked()) {
      return J.forEachVar("_x", "@E0", getter)
          .body(J.expr("out.@N0(@L1, _x)", encodeCall(wire), num))
          .build();
    }
    // Packed scalar: emit one length-delimited group when the list is non-empty.
    List<Element> body = new ArrayList<>(packedBodySizeExpr(wire, getter));
    // Straight into the output: the length is known, so no buffer of the body is needed.
    body.add(J.expr("out.writeTag(@L0, 2)", num));
    body.add(J.expr("out.writeUInt32NoTag(bodySize)"));
    body.add(
        J.forEachVar("_x", "@E0", getter).body(J.expr("out.@N0(_x)", packedNoTag(wire))).build());
    return J.ifThen("!@E0.isEmpty()", getter).body(body.toArray(new Element[0])).build();
  }

  private static Element sizeScalarEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    int num = f.number();
    WireScalar wire = wireScalar(f);
    String call = sizeCall(wire);
    if (f.isNullable()) {
      if (CodecTraits.isFormatField(f)) {
        return J.ifThen("@E0 != null", getter)
            .body(
                J.expr(
                    "size += @T2.lenDelimSize(@L0, @E1)",
                    num,
                    FormatConversions.formatWireBytes(f, getter),
                    TypeRefs.WIRE))
            .build();
      }
      return J.ifThen("@E0 != null", getter)
          .body(
              J.expr("size += @T0.@N1(@L2, @E3)", TypeRefs.CODED_OUTPUT_STREAM, call, num, getter))
          .build();
    }
    return switch (wire) {
      case STRING ->
          J.ifThen("!@E0.isEmpty()", getter)
              .body(
                  J.expr(
                      "size += @T0.@N1(@L2, @E3)", TypeRefs.CODED_OUTPUT_STREAM, call, num, getter))
              .build();
      case BYTES ->
          J.ifThen("!@E0.isEmpty()", getter)
              .body(J.expr("size += @T2.lenDelimSize(@L0, @E1.size())", num, getter, TypeRefs.WIRE))
              .build();
      default ->
          nonDefault(f, getter)
              .body(
                  J.expr(
                      "size += @T0.@N1(@L2, @E3)", TypeRefs.CODED_OUTPUT_STREAM, call, num, getter))
              .build();
    };
  }

  private static Element sizeRepeatedScalarEncode(Field f) {
    RawExpr getter = CodecTraits.accessor(f.javaName());
    int num = f.number();
    WireScalar wire = wireScalar(f);
    if (wire == WireScalar.BYTES) {
      // One tagged field per element (not packed).
      return J.forEachVar("_x", "@E0", getter)
          .body(J.expr("size += @T1.lenDelimSize(@L0, _x.size())", num, TypeRefs.WIRE))
          .build();
    }
    if (wire == WireScalar.STRING) {
      // One tagged field per element (not packed).
      if (CodecTraits.isFormatField(f)) {
        // A format element sizes from its rendered wire string (UUID/ULID: a fixed constant).
        return J.forEachVar("_x", "@E0", getter)
            .body(
                J.expr(
                    "size += @T2.lenDelimSize(@L0, @E1)",
                    num,
                    FormatConversions.formatWireBytes(f, J.raw("_x")),
                    TypeRefs.WIRE))
            .build();
      }
      return J.forEachVar("_x", "@E0", getter)
          .body(J.expr("size += @T0.computeStringSize(@L1, _x)", TypeRefs.CODED_OUTPUT_STREAM, num))
          .build();
    }
    if (f.facts().unpacked()) {
      return J.forEachVar("_x", "@E0", getter)
          .body(
              J.expr("size += @T0.@N1(@L2, _x)", TypeRefs.CODED_OUTPUT_STREAM, sizeCall(wire), num))
          .build();
    }
    // Packed scalar: one length-delimited group — tag + varint(bodySize) + bodySize.
    // Fixed-size types: bodySize = count * fixedSize (no per-element iteration needed).
    // Varint types: bodySize = sum of per-element varint sizes.
    Integer fixedSize =
        switch (wire) {
          case FIXED32, FLOAT -> 4;
          case FIXED64, DOUBLE -> 8;
          case BOOL -> 1;
          default -> null;
        };
    if (fixedSize != null) {
      return J.ifThen("!@E0.isEmpty()", getter)
          .body(
              J.expr(
                  "size += @T0.computeTagSize(@L1) + @T0.computeInt32Size(1, @E2.size() * @L3) - 1"
                      + " + @E2.size() * @L3",
                  TypeRefs.CODED_OUTPUT_STREAM,
                  num,
                  getter,
                  fixedSize))
          .build();
    }
    // Varint types: iterate to sum per-element varint sizes.
    Element bodySizeExpr =
        switch (wire) {
          case INT32 ->
              J.expr("_bodySize += @T0.computeInt32Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM);
          case UINT32 ->
              J.expr("_bodySize += @T0.computeUInt32SizeNoTag(_x)", TypeRefs.CODED_OUTPUT_STREAM);
          case SINT_32 ->
              J.expr("_bodySize += @T0.computeSInt32Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM);
          case INT64 ->
              J.expr("_bodySize += @T0.computeInt64Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM);
          case UINT64 ->
              J.expr("_bodySize += @T0.computeUInt64SizeNoTag(_x)", TypeRefs.CODED_OUTPUT_STREAM);
          case SINT_64 ->
              J.expr("_bodySize += @T0.computeSInt64Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM);
          default -> throw new IllegalStateException("not a packed varint scalar: " + wire);
        };
    return J.ifThen("!@E0.isEmpty()", getter)
        .body(
            J.local(TypeRef.Primitive.INT, "_bodySize", "0"),
            J.forEachVar("_x", "@E0", getter).body(bodySizeExpr).build(),
            J.expr("size += @T1.lenDelimSize(@L0, _bodySize)", num, TypeRefs.WIRE))
        .build();
  }

  private static Case emitScalarDecodeCase(Field f) {
    int num = f.number();
    String local = CodecTraits.local(f.javaName());
    String pattern = String.valueOf(num);
    return switch (wireScalar(f)) {
      case STRING ->
          CodecTraits.isFormatField(f)
              ? J.caseArm(
                  pattern,
                  J.expr(
                      "@N0 = @E1",
                      local,
                      FormatConversions.formatParse(f, J.raw("in.readStringRequireUtf8()"))))
              : J.caseArm(pattern, J.expr("@N0 = in.readStringRequireUtf8()", local));
      case BYTES -> J.caseArm(pattern, J.expr("@N0 = @T1.read(in)", local, TypeRefs.BYTES));
      default -> J.caseArm(pattern, J.expr("@N0 = @E1", local, decodeCall(wireScalar(f))));
    };
  }

  private static Case emitRepeatedScalarDecodeCase(Field f) {
    int num = f.number();
    String local = CodecTraits.local(f.javaName());
    WireScalar wire = wireScalar(f);
    // Length-delimited scalars: each tag occurrence carries exactly one element.
    if (wire == WireScalar.STRING) {
      if (CodecTraits.isFormatField(f)) {
        return J.caseArm(
            String.valueOf(num),
            J.expr(
                "@N0.add(@E1)",
                local,
                FormatConversions.formatParse(f, J.raw("in.readStringRequireUtf8()"))));
      }
      return J.caseArm(String.valueOf(num), J.expr("@N0.add(in.readStringRequireUtf8())", local));
    }
    if (wire == WireScalar.BYTES) {
      return J.caseArm(String.valueOf(num), J.expr("@N0.add(@T1.read(in))", local, TypeRefs.BYTES));
    }
    return J.caseArm(
        String.valueOf(num), packedOrSingle(J.expr("@N0.add(@E1)", local, decodeCall(wire))));
  }

  /**
   * The local type a decoded field's accumulator starts from. For the scalar primitive types, the
   * type matches the record component type; for {@code Bytes}, the local is the {@code
   * bijnagte.recordbuf.runtime.Bytes} wrapper type.
   */
  private static TypeRef decodeLocalType(Field f) {
    return switch (wireScalar(f)) {
      case STRING -> TypeRef.STRING;
      case BYTES -> TypeRefs.BYTES;
      case INT32, UINT32, SINT_32, FIXED32 -> TypeRef.Primitive.INT;
      case INT64, UINT64, SINT_64, FIXED64 -> TypeRef.Primitive.LONG;
      case FLOAT -> TypeRef.Primitive.FLOAT;
      case DOUBLE -> TypeRef.Primitive.DOUBLE;
      case BOOL -> TypeRef.Primitive.BOOLEAN;
    };
  }

  /**
   * The wire scalar a proto scalar field is framed with. A {@code uint64} field is framed as {@code
   * INT64}: the varint is the same, and it keeps the generated text unchanged.
   */
  static WireScalar wireScalar(Field f) {
    WireScalar wire = scalarShape(f).proto().wire();
    return wire == WireScalar.UINT64 ? WireScalar.INT64 : wire;
  }

  /** The {@code CodedOutputStream.*} write primitive for a wire scalar. */
  static String encodeCall(WireScalar wire) {
    return switch (wire) {
      case INT32 -> "writeInt32";
      case UINT32 -> "writeUInt32";
      case SINT_32 -> "writeSInt32";
      case FIXED32 -> "writeFixed32";
      case INT64, UINT64 -> "writeInt64";
      case SINT_64 -> "writeSInt64";
      case FIXED64 -> "writeFixed64";
      case FLOAT -> "writeFloat";
      case DOUBLE -> "writeDouble";
      case BOOL -> "writeBool";
      case STRING -> "writeString";
      case BYTES -> "writeByteArray";
    };
  }

  /** The {@code CodedOutputStream.computeXxxSize} static method name for a wire scalar. */
  static String sizeCall(WireScalar wire) {
    return switch (wire) {
      case INT32 -> "computeInt32Size";
      case UINT32 -> "computeUInt32Size";
      case SINT_32 -> "computeSInt32Size";
      case FIXED32 -> "computeFixed32Size";
      case INT64, UINT64 -> "computeInt64Size";
      case SINT_64 -> "computeSInt64Size";
      case FIXED64 -> "computeFixed64Size";
      case FLOAT -> "computeFloatSize";
      case DOUBLE -> "computeDoubleSize";
      case BOOL -> "computeBoolSize";
      case STRING -> "computeStringSize";
      case BYTES -> "computeBytesSize";
    };
  }

  /** The {@code in.read*()} read call for a wire scalar, without the receiver prefix. */
  static RawExpr decodeCall(WireScalar wire) {
    return switch (wire) {
      case INT32, UINT32 -> read("readInt32");
      case SINT_32 -> read("readSInt32");
      case FIXED32 -> read("readFixed32");
      case INT64, UINT64 -> read("readInt64");
      case SINT_64 -> read("readSInt64");
      case FIXED64 -> read("readFixed64");
      case FLOAT -> read("readFloat");
      case DOUBLE -> read("readDouble");
      case BOOL -> read("readBool");
      case STRING -> read("readStringRequireUtf8");
      case BYTES -> J.raw("in.readBytes().toByteArray()");
    };
  }

  private static RawExpr read(String method) {
    return J.raw("in.@N0()", method);
  }

  /** The no-tag write primitive for a packed scalar's element. */
  private static String packedNoTag(WireScalar wire) {
    return switch (wire) {
      case INT32 -> "writeInt32NoTag";
      case UINT32 -> "writeUInt32NoTag";
      case SINT_32 -> "writeSInt32NoTag";
      case FIXED32 -> "writeFixed32NoTag";
      case INT64 -> "writeInt64NoTag";
      case UINT64 -> "writeUInt64NoTag";
      case SINT_64 -> "writeSInt64NoTag";
      case FIXED64 -> "writeFixed64NoTag";
      case FLOAT -> "writeFloatNoTag";
      case DOUBLE -> "writeDoubleNoTag";
      case BOOL -> "writeBoolNoTag";
      default -> throw new IllegalStateException(wire + " is not a packed numeric type");
    };
  }

  /**
   * Size computation for a packed scalar body, as statements that declare {@code int bodySize}:
   * fixed-size types use count * N, varint types sum per-element sizes.
   */
  private static List<Element> packedBodySizeExpr(WireScalar wire, RawExpr getter) {
    return switch (wire) {
      case FIXED32, FLOAT ->
          List.of(J.local(TypeRef.Primitive.INT, "bodySize", "@E0.size() * @L1", getter, 4));
      case FIXED64, DOUBLE ->
          List.of(J.local(TypeRef.Primitive.INT, "bodySize", "@E0.size() * @L1", getter, 8));
      case BOOL -> List.of(J.local(TypeRef.Primitive.INT, "bodySize", "@E0.size()", getter));
      case INT32 ->
          summedBodySize(
              getter, J.raw("@T0.computeInt32Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM));
      case UINT32 ->
          summedBodySize(
              getter, J.raw("@T0.computeUInt32SizeNoTag(_x)", TypeRefs.CODED_OUTPUT_STREAM));
      case SINT_32 ->
          summedBodySize(
              getter, J.raw("@T0.computeSInt32Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM));
      case INT64 ->
          summedBodySize(
              getter, J.raw("@T0.computeInt64Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM));
      case UINT64 ->
          summedBodySize(
              getter, J.raw("@T0.computeUInt64SizeNoTag(_x)", TypeRefs.CODED_OUTPUT_STREAM));
      case SINT_64 ->
          summedBodySize(
              getter,
              J.raw(
                  "@T0.computeUInt64SizeNoTag((_x << 1) ^ (_x >> 63))",
                  TypeRefs.CODED_OUTPUT_STREAM));
      default -> throw new IllegalStateException(wire + " is not a packed numeric type");
    };
  }

  /** {@code int bodySize = 0;} then a loop adding {@code perElement}, which reads the element. */
  static List<Element> summedBodySize(RawExpr getter, RawExpr perElement) {
    return List.of(
        J.local(TypeRef.Primitive.INT, "bodySize", "0"),
        J.forEachVar("_x", "@E0", getter).body(J.expr("bodySize += @E0", perElement)).build());
  }

  /**
   * The "field is not at its default" guard. Floating-point compares raw bits, as protobuf-java
   * does, so negative zero is written (IEEE {@code !=} treats {@code -0.0} as equal to {@code
   * 0.0}).
   */
  private static If.Builder nonDefault(Field f, RawExpr getter) {
    return switch (wireScalar(f)) {
      case DOUBLE -> J.ifThen("Double.doubleToRawLongBits(@E0) != 0L", getter);
      case FLOAT -> J.ifThen("Float.floatToRawIntBits(@E0) != 0", getter);
      default -> J.ifThen("@E0 != @T1.@N2()", getter, TypeRefs.CODEC_DEFAULTS, defaultMethod(f));
    };
  }

  /** The {@code CodecDefaults.*()} method name for a wire scalar's default. */
  private static String defaultMethod(Field f) {
    return switch (wireScalar(f)) {
      case INT32, UINT32, SINT_32, FIXED32 -> "int32";
      case INT64, UINT64, SINT_64, FIXED64 -> "int64";
      case FLOAT -> "float_";
      case DOUBLE -> "double_";
      case BOOL -> "bool";
      case STRING -> "string";
      case BYTES -> "bytes";
    };
  }

  /**
   * A repeated numeric field's decode arm body: a packed group (wire type 2, read element by
   * element up to its limit) or one tagged element, whichever the writer chose. {@code add} appends
   * one element read from {@code in}.
   */
  static Element packedOrSingle(Element add) {
    return J.ifThen("@T0.tagWireType(tag) == 2", TypeRefs.WIRE)
        .body(
            J.local(TypeRef.Primitive.INT, "_lim", "in.pushLimit(in.readRawVarint32())"),
            J.whileLoop("in.getBytesUntilLimit() > 0").body(add).build(),
            J.expr("in.popLimit(_lim)"))
        .else_(add)
        .build();
  }
}
