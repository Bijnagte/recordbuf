package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WireScalar;
import java.util.ArrayList;
import java.util.List;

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
    RawExpr keyArg =
        keyWire == WireScalar.BYTES
            ? J.raw("v.key().toByteArray()")
            : map.key().formatJavaType() != null
                ? FormatConversions.formatWrite(map.key().formatJavaType(), J.raw("v.key()"))
                : J.raw("v.key()");

    // A message value is sized through the size cache, so those entries take the cached forms.
    List<Method> encoding =
        map.value() instanceof FieldShape.Message
            ? messageValueEncoding(entryRef, f, map, keyWire, keyArg)
            : plainEncoding(entryRef, f, map, keyWire, keyArg);

    List<Element> body =
        new ArrayList<>(
            List.of(
                J.var("unknown", "@T0.builder()", TypeRefs.UNKNOWN_FIELDS),
                emitFieldLocalInit("key", keyWire, TypeRefs.CODEC_DEFAULTS),
                entryValueLocalInit(map, valueType),
                J.whileLoop("true")
                    .body(
                        J.local(TypeRef.Primitive.INT, "tag", "@T0.readTag(in)", TypeRefs.WIRE),
                        J.ifThen("tag == 0").body(J.breakLoop()).build(),
                        J.switchOn("@T0.tagFieldNumber(tag)", TypeRefs.WIRE)
                            .caseArms(
                                wireGuarded(
                                    ScalarCodec.wireType(keyWire),
                                    emitFieldDecodeCase(1, "key", keyWire)),
                                wireGuarded(
                                    valueWireType(map), entryValueDecodeCase(f, map, valueType)))
                            .defaultBody(J.expr("unknown.add(in, tag)"))
                            .build(),
                        J.blank())
                    .build()));
    if (map.value() instanceof FieldShape.Message) {
      body.add(3, invalidLocalInit());
    }
    body.addAll(keyedEntryResult(f, map, entryRef));

    return J.classType(entryRef.sub(codecName))
        .javadoc(
            GeneratedDocs.generated(
                "Auto-generated codec for the @S0 map entry.", entryRef.shortName()))
        .public_()
        .static_()
        .final_()
        .constructor(J.constructor().private_().build())
        .method(encoding.toArray(new Method[0]))
        // A map entry is not a nesting level (protobuf-java counts only the value message), so it
        // is read as a plain delimited region.
        .method(
            J.method("decode")
                .public_()
                .static_()
                .returns(entryRef)
                .param(TypeRef.BYTES, "inBytes")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(J.ret("decodeBody(@T0.newInstance(inBytes))", TypeRefs.CODED_INPUT_STREAM))
                .build())
        .method(
            J.method("decodeFrom")
                .public_()
                .static_()
                .returns(entryRef)
                .param(TypeRefs.CODED_INPUT_STREAM, "in")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(
                    J.ret(
                        "@T0.delimited(in, @T1::decodeBody)",
                        TypeRefs.DECODE_SCOPE,
                        entryRef.sub(codecName)))
                .build())
        .method(
            J.method("decodeBody")
                .private_()
                .static_()
                .returns(entryRef)
                .param(TypeRefs.CODED_INPUT_STREAM, "in")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(body)
                .build())
        .build();
  }

  /** The encode methods of an entry whose value needs no size cache. */
  private static List<Method> plainEncoding(
      TypeRef.Named entryRef, Field f, FieldShape.Map map, WireScalar keyWire, RawExpr keyArg) {
    return List.of(
        J.method("encode")
            .public_()
            .static_()
            .returns(TypeRef.BYTES)
            .param(entryRef, "v")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                J.local(TypeRef.Primitive.INT, "size", "getSerializedSize(v)"),
                J.local(TypeRef.BYTES, "buf", "new byte[size]"),
                J.var("out", "@T0.newInstance(buf)", TypeRefs.CODED_OUTPUT_STREAM),
                J.expr("writeBody(out, v)"),
                J.ret("buf"))
            .build(),
        J.method("encodeTo")
            .public_()
            .static_()
            .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
            .param(TypeRef.Primitive.INT, "fieldNum")
            .param(entryRef, "v")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                J.local(TypeRef.Primitive.INT, "size", "getSerializedSize(v)"),
                J.expr("out.writeTag(fieldNum, 2)"),
                J.expr("out.writeUInt32NoTag(size)"),
                J.expr("writeBody(out, v)"))
            .build(),
        J.method("writeBody")
            .private_()
            .static_()
            .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
            .param(entryRef, "v")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                J.expr("out.@N0(1, @E1)", ScalarCodec.encodeCall(keyWire), keyArg),
                entryValueEncode(f, map))
            .build(),
        J.method("getSerializedSize")
            .public_()
            .static_()
            .returns(TypeRef.Primitive.INT)
            .param(entryRef, "v")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(mapEntrySizeBody(f, map, keyWire, keyArg))
            .build());
  }

  /** The encode methods of a message-valued entry: the same shape as a message codec's. */
  private static List<Method> messageValueEncoding(
      TypeRef.Named entryRef, Field f, FieldShape.Map map, WireScalar keyWire, RawExpr keyArg) {
    return List.of(
        J.method("encode")
            .public_()
            .static_()
            .returns(TypeRef.BYTES)
            .param(entryRef, "v")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                J.var("sizes", "new @T0()", TypeRefs.SIZE_CACHE),
                J.local(TypeRef.Primitive.INT, "size", "bodySize(v, sizes)"),
                J.local(TypeRef.BYTES, "buf", "new byte[size]"),
                J.var("out", "@T0.newInstance(buf)", TypeRefs.CODED_OUTPUT_STREAM),
                J.expr("writeBody(out, v, sizes)"),
                J.ret("buf"))
            .build(),
        J.method("encodeTo")
            .public_()
            .static_()
            .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
            .param(TypeRef.Primitive.INT, "fieldNum")
            .param(entryRef, "v")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                J.var("sizes", "new @T0()", TypeRefs.SIZE_CACHE),
                J.expr("nestedSize(v, sizes)"),
                J.expr("writeNested(out, fieldNum, v, sizes)"))
            .build(),
        CodecSourceMapping.nestedSize(entryRef),
        CodecSourceMapping.writeNested(entryRef),
        J.method("writeBody")
            .private_()
            .static_()
            .param(TypeRefs.CODED_OUTPUT_STREAM, "out")
            .param(entryRef, "v")
            .param(TypeRefs.SIZE_CACHE, "sizes")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(
                J.expr("out.@N0(1, @E1)", ScalarCodec.encodeCall(keyWire), keyArg),
                entryValueEncode(f, map))
            .build(),
        CodecSourceMapping.getSerializedSize(entryRef),
        J.method("bodySize")
            .private_()
            .static_()
            .returns(TypeRef.Primitive.INT)
            .param(entryRef, "v")
            .param(TypeRefs.SIZE_CACHE, "sizes")
            .thrown(TypeRef.IO_EXCEPTION)
            .body(mapEntrySizeBody(f, map, keyWire, keyArg))
            .build());
  }

  private static FieldShape.Map mapShape(Field f) {
    if (f.shape() instanceof FieldShape.Map map) {
      return map;
    }
    throw new IllegalStateException("field " + f.name() + " is not a map: " + f.shape());
  }

  /** Direct size computation for a map entry: key at field 1, value at field 2. */
  private static Element mapEntrySizeBody(
      Field f, FieldShape.Map map, WireScalar keyWire, RawExpr keyArg) {
    RawExpr keySize =
        keyWire == WireScalar.BYTES
            ? J.raw("@T0.computeByteArraySize(1, @E1)", TypeRefs.CODED_OUTPUT_STREAM, keyArg)
            : J.raw(
                "@T0.@N1(1, @E2)",
                TypeRefs.CODED_OUTPUT_STREAM,
                ScalarCodec.sizeCall(keyWire),
                keyArg);
    return switch (map.value()) {
      // The value is sized once: sizing walks its subtree, so a second call would double the work
      // at
      // every level of maps nested in messages.
      case FieldShape.Message _ ->
          J.ret(
              "@E0 + @T1.lenDelimSize(2, @T2.nestedSize(v.value(), sizes))",
              keySize,
              TypeRefs.WIRE,
              entryValueCodec(f));
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ ->
          J.ret(
              "@E0 + @T1.computeInt32Size(2, v.value().getNumber())",
              keySize,
              TypeRefs.CODED_OUTPUT_STREAM);
      case FieldShape.Scalar value -> {
        WireScalar valueWire = value.proto().wire();
        RawExpr valueSize =
            valueWire == WireScalar.BYTES
                ? J.raw(
                    "@T0.computeByteArraySize(2, v.value().toByteArray())",
                    TypeRefs.CODED_OUTPUT_STREAM)
                : J.raw(
                    "@T0.@N1(2, @E2)",
                    TypeRefs.CODED_OUTPUT_STREAM,
                    ScalarCodec.sizeCall(valueWire),
                    value.formatJavaType() != null
                        ? FormatConversions.formatWrite(value.formatJavaType(), J.raw("v.value()"))
                        : J.raw("v.value()"));
        yield J.ret("@E0 + @E1", keySize, valueSize);
      }
    };
  }

  /** The entry encoder's write of the value (field 2), which is written unconditionally. */
  private static Element entryValueEncode(Field f, FieldShape.Map map) {
    return switch (map.value()) {
      case FieldShape.Message _ ->
          J.expr("@T0.writeNested(out, 2, v.value(), sizes)", entryValueCodec(f));
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ -> J.expr("out.writeEnum(2, v.value().getNumber())");
      case FieldShape.Scalar value -> {
        WireScalar wire = value.proto().wire();
        // A bytes value unwraps to the raw array, as a bytes key does.
        RawExpr arg =
            wire == WireScalar.BYTES
                ? J.raw("v.value().toByteArray()")
                : value.formatJavaType() != null
                    ? FormatConversions.formatWrite(value.formatJavaType(), J.raw("v.value()"))
                    : J.raw("v.value()");
        yield J.expr("out.@N0(2, @E1)", ScalarCodec.encodeCall(wire), arg);
      }
    };
  }

  /** The entry decoder's local for the value, holding the type's default until field 2 is read. */
  private static Element entryValueLocalInit(FieldShape.Map map, TypeRef valueType) {
    return switch (map.value()) {
      // A missing message value is defaulted when the entry is built, so no default message is
      // decoded for an entry that carries one.
      case FieldShape.Message _ -> J.local(valueType, "value", "null");
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ -> J.local(valueType, "value", "@T0.forNumber(0)", valueType);
      case FieldShape.Scalar value ->
          emitFieldLocalInit("value", value.proto().wire(), TypeRefs.CODEC_DEFAULTS);
    };
  }

  private static int valueWireType(FieldShape.Map map) {
    return switch (map.value()) {
      case FieldShape.Message _ -> 2;
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ -> 0;
      case FieldShape.Scalar value -> ScalarCodec.wireType(value.proto().wire());
    };
  }

  /** The arm behind a wire-type check, as {@link CodecSourceMapping} guards a message's fields. */
  private static Case wireGuarded(int wireType, Case c) {
    return J.caseArm(
        c.patterns(),
        J.ifThen("@T0.tagWireType(tag) != @L1", TypeRefs.WIRE, wireType)
            .body(J.expr("unknown.add(in, tag)"))
            .else_(c.body())
            .build());
  }

  /** The entry decoder's switch arm for the value (field 2). */
  private static Case entryValueDecodeCase(Field f, FieldShape.Map map, TypeRef valueType) {
    return switch (map.value()) {
      // Held until the whole entry is read: the key that names the violation may follow the value.
      case FieldShape.Message _ ->
          J.caseArm(
              "2",
              J.tryCatch(
                  List.of(
                      J.expr("value = @T0.decodeNested(in)", entryValueCodec(f)),
                      J.expr("invalid = null")),
                  TypeRefs.RECORD_VIOLATION_EXCEPTION,
                  "violation$",
                  List.of(J.expr("invalid = violation$"))));
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ ->
          J.caseArm("2", J.expr("value = @T0.forNumber(in.readEnum())", valueType));
      case FieldShape.Scalar value -> emitFieldDecodeCase(2, "value", value.proto().wire());
    };
  }

  /** The local holding a message value's violations until the entry is built. */
  private static Element invalidLocalInit() {
    return J.local(TypeRefs.RECORD_VIOLATION_EXCEPTION, "invalid", "null")
        .annotation(Annotation.NULLABLE);
  }

  /**
   * {@link #entryResult}, reporting the violations of a value that can fail (a message, or a
   * format-typed scalar) under the entry's key. The key is parsed first, outside the catch: a key
   * that does not parse is a violation of the map property itself.
   */
  private static List<Element> keyedEntryResult(
      Field f, FieldShape.Map map, TypeRef.Named entryRef) {
    String keyJavaType = map.key().formatJavaType();
    RawExpr key =
        keyJavaType != null
            ? FormatConversions.formatParse(keyJavaType, J.raw("key"))
            : J.raw("key");
    boolean message = map.value() instanceof FieldShape.Message;
    if (!message
        && !(map.value() instanceof FieldShape.Scalar value && value.formatJavaType() != null)) {
      return List.of(entryResult(f, map, entryRef, key));
    }
    List<Element> out = new ArrayList<>();
    if (keyJavaType != null) {
      out.add(J.var("parsedKey", "@E0", key));
      key = J.raw("parsedKey");
    }
    List<Element> body = new ArrayList<>();
    if (message) {
      body.add(J.ifThen("invalid != null").body(J.throwing("invalid")).build());
    }
    body.add(entryResult(f, map, entryRef, key));
    out.add(
        J.tryCatch(
            body,
            TypeRefs.RECORD_VIOLATION_EXCEPTION,
            "violation$",
            List.of(
                J.throwing(
                    "@T0.entryViolation(@T1.class, @E2, violation$)",
                    TypeRefs.VIOLATION_COLLECTOR,
                    entryRef,
                    key))));
    return out;
  }

  /**
   * The entry decoder's return: a message value that was never read becomes the default message.
   */
  private static Element entryResult(
      Field f, FieldShape.Map map, TypeRef.Named entryRef, RawExpr key) {
    return switch (map.value()) {
      case FieldShape.Message _ ->
          J.ret(
              "new @N0(@E2, value != null ? value : @T1.decode(new byte[0]))",
              entryRef.shortName(),
              entryValueCodec(f),
              key);
      case FieldShape.Wkt wkt -> throw unsupportedWktValue(wkt);
      case FieldShape.Enum _ -> J.ret("new @N0(@E1, value)", entryRef.shortName(), key);
      // A format-typed side decodes as its plain wire string (the locals hold the string default
      // when the field is absent) and parses here, so an unparseable value fails the decode and two
      // keys that parse alike collapse in the caller's map, the later winning.
      case FieldShape.Scalar value ->
          J.ret(
              "new @N0(@E1, @E2)",
              entryRef.shortName(),
              key,
              value.formatJavaType() != null
                  ? FormatConversions.formatParse(value.formatJavaType(), J.raw("value"))
                  : J.raw("value"));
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
    return switch (ws) {
      case STRING -> J.local(TypeRef.STRING, name, "@S0", "");
      case BYTES -> J.local(TypeRefs.BYTES, name, "@T0.bytes()", cd);
      default -> J.local(localTypeForWire(ws), name, "@T0.@N1()", cd, defaultForWire(ws));
    };
  }

  /** Emit a decode case line for a map entry's scalar field. */
  private static Case emitFieldDecodeCase(int fieldNum, String name, WireScalar ws) {
    return J.caseArm(
        String.valueOf(fieldNum),
        switch (ws) {
          case STRING -> J.expr("@N0 = in.readStringRequireUtf8()", name);
          case BYTES -> J.expr("@N0 = @T1.read(in)", name, TypeRefs.BYTES);
          default -> J.expr("@N0 = @E1", name, ScalarCodec.decodeCall(ws));
        });
  }

  /** The Java local type for a decoded map entry scalar. */
  private static TypeRef localTypeForWire(WireScalar ws) {
    return switch (ws) {
      case INT32, UINT32, SINT_32, FIXED32 -> TypeRef.Primitive.INT;
      case INT64, UINT64, SINT_64, FIXED64 -> TypeRef.Primitive.LONG;
      case FLOAT -> TypeRef.Primitive.FLOAT;
      case DOUBLE -> TypeRef.Primitive.DOUBLE;
      case BOOL -> TypeRef.Primitive.BOOLEAN;
      default -> TypeRef.STRING;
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
