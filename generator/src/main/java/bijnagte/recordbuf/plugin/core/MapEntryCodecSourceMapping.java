package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Constructor;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.LocalVar;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.codegen.source.While;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WireScalar;

/**
 * Maps a map field's entry to the nested {@code <Entry>Codec} class of its entry record. The entry
 * has exactly two fields: {@code key} (field 1, a scalar) and {@code value} (field 2: a scalar, a
 * message or an enum). A well-known-type value is unsupported.
 */
final class MapEntryCodecSourceMapping {

  private MapEntryCodecSourceMapping() {}

  /**
   * Emit a 2-field entry codec for a map entry record. The entry has exactly two fields: {@code
   * key} (field 1, a scalar) and {@code value} (field 2). The value is a scalar, a message
   * (length-delimited, through its record's codec) or an enum (a varint through {@code forNumber}).
   * A missing key or value decodes to the type's default: the scalar default, a default message
   * (the codec's decode of no bytes), or the enum's zero constant.
   *
   * @param entryRef the entry record's fully-typed name (e.g. {@code Sample.DataEntry})
   * @param f the map field
   * @return the nested {@code <Entry>Codec} class
   */
  static ClassSpec emitEntryCodec(TypeRef.Named entryRef, Field f) {
    FieldShape.Map map = mapShape(f);
    // The key's wire scalar, from its proto type.
    WireScalar keyWire = map.key().proto().wire();
    TypeRef valueType = f.mapValueType();
    String codecName = entryRef.shortName() + "Codec";

    // key: field 1 — always field 1 in a map entry; written unconditionally.
    // A bytes-valued key unwraps to the raw array (Bytes.toByteArray()); every other writes
    // through.
    Object keyArg =
        keyWire == WireScalar.BYTES
            ? "v.key().toByteArray()"
            : map.key().formatJavaType() != null
                ? FormatConversions.formatWrite(map.key().formatJavaType(), "v.key()")
                : "v.key()";

    return ClassSpec.named(entryRef.sub(codecName))
        .javadoc(
            GeneratedDocs.type(
                null, "Auto-generated codec for the " + entryRef.shortName() + " map entry."))
        .public_()
        .static_()
        .final_()
        .constructor(Constructor.builder().private_().build())
        .method(
            Method.named("encode")
                .public_()
                .static_()
                .returnType(TypeRef.BYTES)
                .param(entryRef, "v")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(
                    Element.expr("int size = getSerializedSize(v)"),
                    Element.expr("byte[] buf = new byte[size]"),
                    Element.expr("var out = @0.newInstance(buf)", TypeRefs.CODED_OUTPUT_STREAM),
                    Element.expr("writeBody(out, v)"),
                    Element.ret("buf"))
                .build())
        .method(
            Method.named("encodeTo")
                .public_()
                .static_()
                .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
                .param(TypeRef.Primitive.INT, "fieldNum")
                .param(entryRef, "v")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(
                    Element.expr("int size = getSerializedSize(v)"),
                    Element.expr("out.writeTag(fieldNum, 2)"),
                    Element.expr("out.writeUInt32NoTag(size)"),
                    Element.expr("writeBody(out, v)"))
                .build())
        .method(
            Method.named("writeBody")
                .private_()
                .static_()
                .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
                .param(entryRef, "v")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(
                    Element.expr("out.@0(1, @1)", CodecSourceMapping.encodeCall(keyWire), keyArg),
                    entryValueEncode(f, map))
                .build())
        .method(
            Method.named("getSerializedSize")
                .public_()
                .static_()
                .returnType(TypeRef.Primitive.INT)
                .param(entryRef, "v")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(mapEntrySizeBody(f, map, keyWire, keyArg))
                .build())
        // A map entry is not a nesting level (protobuf-java counts only the value message), so its
        // decode is the plain body, not a DecodeScope delegate.
        .method(
            Method.named("decode")
                .public_()
                .static_()
                .returnType(entryRef)
                .param(TypeRef.BYTES, "inBytes")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(
                    Element.expr("var dec = @0.start(inBytes)", TypeRefs.DECODER),
                    Element.expr("var in = dec.in()"),
                    Element.expr("var unknown = @0.builder()", TypeRefs.UNKNOWN_FIELDS),
                    emitFieldLocalInit("key", keyWire, TypeRefs.CODEC_DEFAULTS),
                    entryValueLocalInit(map, valueType),
                    While.condition("true")
                        .body(
                            LocalVar.builder(TypeRef.Primitive.INT, "tag")
                                .assigned("@0.readTag(in)", TypeRefs.WIRE),
                            If.condition("tag == 0").body(Element.of("break;")).build(),
                            Switch.on("@0.tagFieldNumber(tag)", TypeRefs.WIRE)
                                .caseArms(
                                    emitFieldDecodeCase(1, "key", keyWire),
                                    entryValueDecodeCase(f, map, valueType))
                                .defaultBody(Element.expr("unknown.add(in, tag)"))
                                .build(),
                            Element.of(""))
                        .build(),
                    entryResult(f, map, entryRef))
                .build())
        .build();
  }

  private static FieldShape.Map mapShape(Field f) {
    if (f.shape() instanceof FieldShape.Map map) {
      return map;
    }
    throw new IllegalStateException("field " + f.name() + " is not a map: " + f.shape());
  }

  /** Direct size computation for a map entry: key at field 1, value at field 2. */
  private static Element mapEntrySizeBody(
      Field f, FieldShape.Map map, WireScalar keyWire, Object keyArg) {
    RawExpr keySize =
        keyWire == WireScalar.BYTES
            ? RawExpr.of("@0.computeByteArraySize(1, @1)", TypeRefs.CODED_OUTPUT_STREAM, keyArg)
            : RawExpr.of(
                "@0.@1(1, @2)",
                TypeRefs.CODED_OUTPUT_STREAM,
                CodecSourceMapping.sizeCall(keyWire),
                keyArg);
    return switch (map.value()) {
      case FieldShape.Message _ ->
          Element.ret(
              "@0 + @1.computeTagSize(2) + @1.computeInt32Size(1,"
                  + " @2.getSerializedSize(v.value())) - 1 + @2.getSerializedSize(v.value())",
              keySize,
              TypeRefs.CODED_OUTPUT_STREAM,
              entryValueCodec(f));
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ ->
          Element.ret(
              "@0 + @1.computeInt32Size(2, v.value().getNumber())",
              keySize,
              TypeRefs.CODED_OUTPUT_STREAM);
      case FieldShape.Scalar value -> {
        WireScalar valueWire = value.proto().wire();
        RawExpr valueSize =
            valueWire == WireScalar.BYTES
                ? RawExpr.of(
                    "@0.computeByteArraySize(2, v.value().toByteArray())",
                    TypeRefs.CODED_OUTPUT_STREAM)
                : RawExpr.of(
                    "@0.@1(2, @2)",
                    TypeRefs.CODED_OUTPUT_STREAM,
                    CodecSourceMapping.sizeCall(valueWire),
                    value.formatJavaType() != null
                        ? FormatConversions.formatWrite(value.formatJavaType(), "v.value()")
                        : "v.value()");
        yield Element.ret("@0 + @1", keySize, valueSize);
      }
    };
  }

  /** The entry encoder's write of the value (field 2), which is written unconditionally. */
  private static Element entryValueEncode(Field f, FieldShape.Map map) {
    return switch (map.value()) {
      case FieldShape.Message _ ->
          Element.expr("@0.encodeTo(out, 2, v.value())", entryValueCodec(f));
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ -> Element.expr("out.writeEnum(2, v.value().getNumber())");
      case FieldShape.Scalar value -> {
        WireScalar wire = value.proto().wire();
        // A bytes value unwraps to the raw array, as a bytes key does.
        Object arg =
            wire == WireScalar.BYTES
                ? "v.value().toByteArray()"
                : value.formatJavaType() != null
                    ? FormatConversions.formatWrite(value.formatJavaType(), "v.value()")
                    : "v.value()";
        yield Element.expr("out.@0(2, @1)", CodecSourceMapping.encodeCall(wire), arg);
      }
    };
  }

  /** The entry decoder's local for the value, holding the type's default until field 2 is read. */
  private static Element entryValueLocalInit(FieldShape.Map map, TypeRef valueType) {
    return switch (map.value()) {
      // A missing message value is defaulted when the entry is built, so no default message is
      // decoded for an entry that carries one.
      case FieldShape.Message _ -> Element.expr("@0 value = null", valueType);
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ -> Element.expr("@0 value = @0.forNumber(0)", valueType);
      case FieldShape.Scalar value ->
          emitFieldLocalInit("value", value.proto().wire(), TypeRefs.CODEC_DEFAULTS);
    };
  }

  /** The entry decoder's switch arm for the value (field 2). */
  private static Case entryValueDecodeCase(Field f, FieldShape.Map map, TypeRef valueType) {
    return switch (map.value()) {
      case FieldShape.Message _ ->
          Case.of("2", Element.expr("value = @0.decode(in.readByteArray())", entryValueCodec(f)));
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ ->
          Case.of("2", Element.expr("value = @0.forNumber(in.readEnum())", valueType));
      case FieldShape.Scalar value -> emitFieldDecodeCase(2, "value", value.proto().wire());
    };
  }

  /**
   * The entry decoder's return: a message value that was never read becomes the default message.
   */
  private static Element entryResult(Field f, FieldShape.Map map, TypeRef.Named entryRef) {
    String keyJavaType = map.key().formatJavaType();
    Object key = keyJavaType != null ? FormatConversions.formatParse(keyJavaType, "key") : "key";
    return switch (map.value()) {
      case FieldShape.Message _ ->
          Element.ret(
              "new @0(@2, value != null ? value : @1.decode(new byte[0]))",
              entryRef.shortName(),
              entryValueCodec(f),
              key);
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ -> Element.ret("new @0(@1, @2)", entryRef.shortName(), key, "value");
      // A format-typed side decodes as its plain wire string (the locals hold the string default
      // when the field is absent) and parses here, so an unparseable value fails the decode and two
      // keys that parse alike collapse in the caller's map, the later winning.
      case FieldShape.Scalar value ->
          Element.ret(
              "new @0(@1, @2)",
              entryRef.shortName(),
              key,
              value.formatJavaType() != null
                  ? FormatConversions.formatParse(value.formatJavaType(), "value")
                  : "value");
    };
  }

  /** The {@code <Value>Codec} nested inside a message value's record. */
  private static TypeRef entryValueCodec(Field f) {
    TypeRef.Named value = (TypeRef.Named) f.mapValueType();
    return value.sub(value.shortName() + "Codec");
  }

  /** A well-known-type value has no record of its own to carry a codec: it is unsupported. */
  private static UnsupportedOperationException unsupportedWktValue(FieldShape.Wkt wkt) {
    return new UnsupportedOperationException(
        "map value of well-known type " + wkt.wkt().fqn() + " is not supported");
  }

  /** Emit a decode local-initializer line for a map entry's scalar field. */
  private static Element emitFieldLocalInit(String name, WireScalar ws, TypeRef cd) {
    if (ws == WireScalar.STRING) {
      return Element.expr("String @0 = \"\"", name);
    } else if (ws == WireScalar.BYTES) {
      return Element.expr("@0 @1 = @2.bytes()", TypeRefs.BYTES, name, cd);
    } else {
      return Element.expr("@0 @1 = @2.@3()", localTypeForWire(ws), name, cd, defaultForWire(ws));
    }
  }

  /** Emit a decode case line for a map entry's scalar field. */
  private static Case emitFieldDecodeCase(int fieldNum, String name, WireScalar ws) {
    return Case.of(
        String.valueOf(fieldNum),
        switch (ws) {
          case STRING -> Element.expr("@0 = in.readStringRequireUtf8()", name);
          case BYTES ->
              Element.expr("@0 = @1.of(in.readBytes().toByteArray())", name, TypeRefs.BYTES);
          default -> Element.expr("@0 = @1", name, CodecSourceMapping.decodeCall(ws));
        });
  }

  /** The Java local type for a decoded map entry scalar. */
  private static String localTypeForWire(WireScalar ws) {
    return switch (ws) {
      case INT32, UINT32, SINT_32, FIXED32 -> "int";
      case INT64, UINT64, SINT_64, FIXED64 -> "long";
      case FLOAT -> "float";
      case DOUBLE -> "double";
      case BOOL -> "boolean";
      default -> "String";
    };
  }

  /** The {@code CodecDefaults.<type>()} method name for a wire scalar. */
  private static String defaultForWire(WireScalar ws) {
    return switch (ws) {
      case INT32, UINT32, SINT_32, FIXED32 -> "int32";
      case INT64, UINT64, SINT_64, FIXED64 -> "int64";
      case FLOAT -> "float_";
      case DOUBLE -> "double_";
      case BOOL -> "bool";
      default -> "int32";
    };
  }
}
