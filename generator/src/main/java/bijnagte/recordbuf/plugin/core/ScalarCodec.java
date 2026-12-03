package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.For;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.LocalVar;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.codegen.source.While;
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
      return Element.expr("@0 @1 = null", localType, f.javaName());
    }
    return Element.expr(
        "@0 @1 = @2.@3()",
        decodeLocalType(f),
        f.javaName(),
        TypeRefs.CODEC_DEFAULTS,
        defaultMethod(f));
  }

  @Override
  public Case decodeCase(Field f) {
    return f.isRepeated() ? emitRepeatedScalarDecodeCase(f) : emitScalarDecodeCase(f);
  }

  @Override
  public int wireType(Field f) {
    return switch (wireScalar(f)) {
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
  public Element writeValue(Field f, String value) {
    WireScalar wire = wireScalar(f);
    if (CodecTraits.isFormatField(f)) {
      // A format member writes the registry-formatted string: the wire stays STRING.
      return Element.expr(
          "out.@0(@1, @2)", encodeCall(wire), f.number(), FormatConversions.formatWrite(f, value));
    }
    return Element.expr(
        "out.@0(@1, @2" + (wire == WireScalar.BYTES ? ".toByteArray()" : "") + ")",
        encodeCall(wire),
        f.number(),
        value);
  }

  @Override
  public Element sizeValue(Field f, String value) {
    WireScalar wire = wireScalar(f);
    if (wire == WireScalar.BYTES) {
      return Element.expr(
          "size += @0.computeTagSize(@1) + @0.computeInt32Size(1, @2.size()) - 1 + @2.size()",
          TypeRefs.CODED_OUTPUT_STREAM,
          f.number(),
          value);
    }
    if (CodecTraits.isFormatField(f)) {
      return Element.expr(
          "size += Wire.lenDelimSize(@0, @1)",
          f.number(),
          FormatConversions.formatWireBytes(f, value));
    }
    return Element.expr(
        "size += @0.@1(@2, @3)", TypeRefs.CODED_OUTPUT_STREAM, sizeCall(wire), f.number(), value);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<Object, Element> assign) {
    Object decoded =
        switch (wireScalar(f)) {
          case STRING ->
              CodecTraits.isFormatField(f)
                  ? FormatConversions.formatParse(f, RawExpr.of("in.readStringRequireUtf8()"))
                  : "in.readStringRequireUtf8()";
          case BYTES -> RawExpr.of("@0.of(in.readBytes().toByteArray())", TypeRefs.BYTES);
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
    return Case.of(String.valueOf(f.number()), assign.apply(decoded));
  }

  private static FieldShape.Scalar scalarShape(Field f) {
    if (f.shape() instanceof FieldShape.Scalar scalar) {
      return scalar;
    }
    throw new UnsupportedOperationException("not a scalar field: " + f.name());
  }

  private static Element emitScalarEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    int num = f.number();
    WireScalar wire = wireScalar(f);
    String call = encodeCall(wire);
    if (f.isNullable()) {
      // Optional scalar or string: @Nullable wrapper, skipped when null.
      return If.condition("@0 != null", getter)
          .body(
              Element.expr(
                  "out.@0(@1, @2)",
                  call,
                  num,
                  CodecTraits.isFormatField(f) ? FormatConversions.formatWrite(f, getter) : getter))
          .build();
    }
    Element encoded =
        switch (wire) {
          case STRING ->
              If.condition("!@0.isEmpty()", getter)
                  .body(Element.expr("out.@0(@1, @2)", call, num, getter))
                  .build();
          case BYTES ->
              If.condition("!@0.isEmpty()", getter)
                  .body(Element.expr("out.@0(@1, @2.toByteArray())", call, num, getter))
                  .build();
          default ->
              nonDefault(f, getter).body(Element.expr("out.@0(@1, @2)", call, num, getter)).build();
        };
    return encoded;
  }

  private static Element emitRepeatedScalarEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    int num = f.number();
    WireScalar wire = wireScalar(f);
    // Length-delimited scalars are never packed: one tagged field per element, the empty string /
    // bytes included (unlike a singular field, a repeated element has no default to elide).
    if (wire == WireScalar.STRING || wire == WireScalar.BYTES) {
      if (CodecTraits.isFormatField(f)) {
        // A format element encodes through its rendered wire string (the registry formats it).
        return For.enhanced("var _x", getter)
            .body(
                Element.expr(
                    "out.@0(@1, @2)",
                    encodeCall(wire),
                    num,
                    FormatConversions.formatWrite(f, "_x")))
            .build();
      }
      String element = wire == WireScalar.BYTES ? "_x.toByteArray()" : "_x";
      return For.enhanced("var _x", getter)
          .body(Element.expr("out.@0(@1, @2)", encodeCall(wire), num, element))
          .build();
    }
    if (f.unpacked()) {
      return For.enhanced("var _x", getter)
          .body(Element.expr("out.@0(@1, _x)", encodeCall(wire), num))
          .build();
    }
    // Packed scalar: emit one length-delimited group when the list is non-empty.
    List<Element> body = new ArrayList<>(packedBodySizeExpr(wire, getter));
    body.add(Element.expr("byte[] bodyBuf = new byte[bodySize]"));
    body.add(Element.expr("var _o = @0.newInstance(bodyBuf)", TypeRefs.CODED_OUTPUT_STREAM));
    body.add(
        For.enhanced("var _x", getter).body(Element.expr("_o.@0(_x)", packedNoTag(wire))).build());
    body.add(Element.expr("out.writeByteArray(@0, bodyBuf)", num));
    return If.condition("!@0.isEmpty()", getter).body(body.toArray(new Element[0])).build();
  }

  private static Element sizeScalarEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    int num = f.number();
    WireScalar wire = wireScalar(f);
    String call = sizeCall(wire);
    if (f.isNullable()) {
      if (CodecTraits.isFormatField(f)) {
        return If.condition("@0 != null", getter)
            .body(
                Element.expr(
                    "size += Wire.lenDelimSize(@0, @1)",
                    num,
                    FormatConversions.formatWireBytes(f, getter)))
            .build();
      }
      return If.condition("@0 != null", getter)
          .body(
              Element.expr(
                  "size += @0.@1(@2, @3)", TypeRefs.CODED_OUTPUT_STREAM, call, num, getter))
          .build();
    }
    return switch (wire) {
      case STRING ->
          If.condition("!@0.isEmpty()", getter)
              .body(
                  Element.expr(
                      "size += @0.@1(@2, @3)", TypeRefs.CODED_OUTPUT_STREAM, call, num, getter))
              .build();
      case BYTES ->
          If.condition("!@0.isEmpty()", getter)
              .body(Element.expr("size += Wire.lenDelimSize(@0, @1.size())", num, getter))
              .build();
      default ->
          nonDefault(f, getter)
              .body(
                  Element.expr(
                      "size += @0.@1(@2, @3)", TypeRefs.CODED_OUTPUT_STREAM, call, num, getter))
              .build();
    };
  }

  private static Element sizeRepeatedScalarEncode(Field f) {
    String getter = "v." + f.javaName() + "()";
    int num = f.number();
    WireScalar wire = wireScalar(f);
    if (wire == WireScalar.BYTES) {
      // One tagged field per element (not packed).
      return For.enhanced("var _x", getter)
          .body(Element.expr("size += Wire.lenDelimSize(@0, _x.size())", num))
          .build();
    }
    if (wire == WireScalar.STRING) {
      // One tagged field per element (not packed).
      if (CodecTraits.isFormatField(f)) {
        // A format element sizes from its rendered wire string (UUID/ULID: a fixed constant).
        return For.enhanced("var _x", getter)
            .body(
                Element.expr(
                    "size += Wire.lenDelimSize(@0, @1)",
                    num,
                    FormatConversions.formatWireBytes(f, "_x")))
            .build();
      }
      return For.enhanced("var _x", getter)
          .body(
              Element.expr(
                  "size += @0.computeStringSize(@1, _x)", TypeRefs.CODED_OUTPUT_STREAM, num))
          .build();
    }
    if (f.unpacked()) {
      return For.enhanced("var _x", getter)
          .body(
              Element.expr(
                  "size += @0.@1(@2, _x)", TypeRefs.CODED_OUTPUT_STREAM, sizeCall(wire), num))
          .build();
    }
    // Packed scalar: one length-delimited group — tag + varint(bodySize) + bodySize.
    // Fixed-size types: bodySize = count * fixedSize (no per-element iteration needed).
    // Varint types: bodySize = sum of per-element varint sizes.
    String fixedSize =
        switch (wire) {
          case FIXED32, FLOAT -> "4";
          case FIXED64, DOUBLE -> "8";
          case BOOL -> "1";
          default -> null;
        };
    if (fixedSize != null) {
      return If.condition("!@0.isEmpty()", getter)
          .body(
              Element.expr(
                  "size += @0.computeTagSize(@1) + @0.computeInt32Size(1, @2.size() * @3) - 1"
                      + " + @2.size() * @3",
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
              Element.expr(
                  "_bodySize += @0.computeInt32Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM);
          case UINT32 ->
              Element.expr(
                  "_bodySize += @0.computeUInt32SizeNoTag(_x)", TypeRefs.CODED_OUTPUT_STREAM);
          case SINT_32 ->
              Element.expr(
                  "_bodySize += @0.computeSInt32Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM);
          case INT64 ->
              Element.expr(
                  "_bodySize += @0.computeInt64Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM);
          case UINT64 ->
              Element.expr(
                  "_bodySize += @0.computeUInt64SizeNoTag(_x)", TypeRefs.CODED_OUTPUT_STREAM);
          case SINT_64 ->
              Element.expr(
                  "_bodySize += @0.computeSInt64Size(1, _x) - 1", TypeRefs.CODED_OUTPUT_STREAM);
          default -> throw new IllegalStateException("not a packed varint scalar: " + wire);
        };
    return If.condition("!@0.isEmpty()", getter)
        .body(
            Element.expr("int _bodySize = 0"),
            For.enhanced("var _x", getter).body(bodySizeExpr).build(),
            Element.expr("size += Wire.lenDelimSize(@0, _bodySize)", num))
        .build();
  }

  private static Case emitScalarDecodeCase(Field f) {
    int num = f.number();
    String local = f.javaName();
    String pattern = String.valueOf(num);
    return switch (wireScalar(f)) {
      case STRING ->
          CodecTraits.isFormatField(f)
              ? Case.of(
                  pattern,
                  Element.expr(
                      "@0 = @1",
                      local,
                      FormatConversions.formatParse(f, RawExpr.of("in.readStringRequireUtf8()"))))
              : Case.of(pattern, Element.expr("@0 = in.readStringRequireUtf8()", local));
      case BYTES ->
          Case.of(
              pattern,
              Element.expr("@0 = @1.of(in.readBytes().toByteArray())", local, TypeRefs.BYTES));
      default -> Case.of(pattern, Element.expr("@0 = @1", local, decodeCall(wireScalar(f))));
    };
  }

  private static Case emitRepeatedScalarDecodeCase(Field f) {
    int num = f.number();
    String local = f.javaName();
    WireScalar wire = wireScalar(f);
    // Length-delimited scalars: each tag occurrence carries exactly one element.
    if (wire == WireScalar.STRING) {
      if (CodecTraits.isFormatField(f)) {
        return Case.of(
            String.valueOf(num),
            Element.expr(
                "@0.add(@1)",
                local,
                FormatConversions.formatParse(f, RawExpr.of("in.readStringRequireUtf8()"))));
      }
      return Case.of(
          String.valueOf(num), Element.expr("@0.add(in.readStringRequireUtf8())", local));
    }
    if (wire == WireScalar.BYTES) {
      return Case.of(
          String.valueOf(num),
          Element.expr("@0.add(@1.of(in.readBytes().toByteArray()))", local, TypeRefs.BYTES));
    }
    return Case.of(
        String.valueOf(num), packedOrSingle(Element.expr("@0.add(@1)", local, decodeCall(wire))));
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
  static String decodeCall(WireScalar wire) {
    return switch (wire) {
      case INT32, UINT32 -> "in.readInt32()";
      case SINT_32 -> "in.readSInt32()";
      case FIXED32 -> "in.readFixed32()";
      case INT64, UINT64 -> "in.readInt64()";
      case SINT_64 -> "in.readSInt64()";
      case FIXED64 -> "in.readFixed64()";
      case FLOAT -> "in.readFloat()";
      case DOUBLE -> "in.readDouble()";
      case BOOL -> "in.readBool()";
      case STRING -> "in.readStringRequireUtf8()";
      case BYTES -> "in.readBytes().toByteArray()";
    };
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
  private static List<Element> packedBodySizeExpr(WireScalar wire, String getter) {
    return switch (wire) {
      case FIXED32, FLOAT -> List.of(Element.expr("int bodySize = @0.size() * 4", getter));
      case FIXED64, DOUBLE -> List.of(Element.expr("int bodySize = @0.size() * 8", getter));
      case BOOL -> List.of(Element.expr("int bodySize = @0.size()", getter));
      case INT32 -> summedBodySize(getter, "@0.computeInt32Size(1, _x) - 1");
      case UINT32 -> summedBodySize(getter, "@0.computeUInt32SizeNoTag(_x)");
      case SINT_32 -> summedBodySize(getter, "@0.computeSInt32Size(1, _x) - 1");
      case INT64 -> summedBodySize(getter, "@0.computeInt64Size(1, _x) - 1");
      case UINT64 -> summedBodySize(getter, "@0.computeUInt64SizeNoTag(_x)");
      case SINT_64 -> summedBodySize(getter, "@0.computeUInt64SizeNoTag((_x << 1) ^ (_x >> 63))");
      default -> throw new IllegalStateException(wire + " is not a packed numeric type");
    };
  }

  /** {@code int bodySize = 0;} then a loop adding {@code perElement} (using {@code @0} = CIS). */
  static List<Element> summedBodySize(String getter, String perElement) {
    return List.of(
        Element.expr("int bodySize = 0"),
        For.enhanced("var _x", getter)
            .body(
                Element.expr(
                    "bodySize += @0", RawExpr.of(perElement, TypeRefs.CODED_OUTPUT_STREAM)))
            .build());
  }

  /**
   * The "field is not at its default" guard. Floating-point compares raw bits, as protobuf-java
   * does, so negative zero is written (IEEE {@code !=} treats {@code -0.0} as equal to {@code
   * 0.0}).
   */
  private static If.Builder nonDefault(Field f, String getter) {
    return switch (wireScalar(f)) {
      case DOUBLE -> If.condition("Double.doubleToRawLongBits(@0) != 0L", getter);
      case FLOAT -> If.condition("Float.floatToRawIntBits(@0) != 0", getter);
      default -> If.condition("@0 != @1.@2()", getter, TypeRefs.CODEC_DEFAULTS, defaultMethod(f));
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
    return If.condition("@0.tagWireType(tag) == 2", TypeRefs.WIRE)
        .body(
            LocalVar.builder(TypeRef.Primitive.INT, "_lim")
                .assigned("in.pushLimit(in.readRawVarint32())"),
            While.condition("in.getBytesUntilLimit() > 0").body(add).build(),
            Element.expr("in.popLimit(_lim)"))
        .else_(add)
        .build();
  }
}
