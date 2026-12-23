package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import java.util.Objects;
import java.util.function.Function;

/**
 * The codec of a well-known-type field, singular or repeated: length-delimited, through the {@code
 * bijnagte.recordbuf.runtime.wkt.Wkt} bridge (or {@code DynamicWkt} for the dynamic family).
 *
 * <p>Each WKT has a {@code WellKnownType} that supplies the Java type name, the {@code Wkt} static
 * methods to call. A singular field is presence-tracked: null when absent, and written whenever
 * set, a zero value included. Decoding one cannot report a violation.
 */
final class WktCodec implements FieldCodec {

  static final WktCodec INSTANCE = new WktCodec();

  private WktCodec() {}

  @Override
  public Element writeSlot(Field f) {
    return emitEncode(f, wkt(f), "out", "v");
  }

  @Override
  public Element sizeSlot(Field f) {
    return sizeWktEncode(f, wkt(f));
  }

  @Override
  public Element decodeLocal(Field f) {
    if (CodecTraits.isRequired(f)) {
      // A not_null well-known type starts absent, so a missing value reaches the constructor.
      return J.local(f.type(), CodecTraits.local(f.javaName()), "null");
    }
    return localInitElement(f, wkt(f));
  }

  @Override
  public Case decodeCase(Field f) {
    return emitDecodeCase(f, wkt(f), f.facts().delimited() ? GroupCodec.SOURCE : "in");
  }

  @Override
  public int wireType(Field f) {
    return 2;
  }

  @Override
  public boolean catchesViolations(Field f) {
    return false;
  }

  /**
   * A well-known-type member's native value through the Wkt / DynamicWkt bridge, written whenever
   * set (a oneof member has presence: no default elision).
   */
  @Override
  public Element writeValue(Field f, RawExpr value) {
    return J.expr("@E0", nestedWrite(f, "out", value));
  }

  /** The call that writes {@code value} as a length-delimited field to the stream {@code out}. */
  static RawExpr nestedWrite(Field f, String out, RawExpr value) {
    WellKnownType entry = wkt(f);
    if (entry.nodeType() != null) {
      return J.raw(
          "@T0.writeNested(@N1, @L2, @S3, @E4, sizes)",
          TypeRefs.DYNAMIC_WKT,
          out,
          f.number(),
          entry.fqn(),
          value);
    }
    String writeMethod = entry.writeMethod();
    if (writeMethod != null) {
      return J.raw("@T0.@N1(@N2, @L3, @E4)", TypeRefs.WKT, writeMethod, out, f.number(), value);
    }
    return J.raw(
        "@T0.writeWrap(@N1, @L2, @T0.Wrap.@N3, @E4)",
        TypeRefs.WKT,
        out,
        f.number(),
        wrapKind(entry),
        value);
  }

  /** The size of {@code value} without a tag or length. */
  static RawExpr nestedSize(Field f, RawExpr value) {
    return valueSize(wkt(f), value);
  }

  /** Its size is tag + length + the encoded bytes of the same expression the write arm uses. */
  @Override
  public Element sizeValue(Field f, RawExpr value) {
    return J.expr(
        "size += @T2.lenDelimSize(@L0, @E1)", f.number(), valueSize(wkt(f), value), TypeRefs.WIRE);
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<RawExpr, Element> assign) {
    return J.caseArm(
        String.valueOf(f.number()),
        assign.apply(valueDecoded(wkt(f), J.raw("@E0.readByteArray()", GroupCodec.source(f)))));
  }

  private static WellKnownType wkt(Field f) {
    if (f.shape() instanceof FieldShape.Wkt wkt) {
      return wkt.wkt();
    }
    throw new UnsupportedOperationException("not a well-known-type field: " + f.name());
  }

  // Local default initializer, e.g. "Instant at = null;" or
  // "List<Instant> whens = new ArrayList<>();". A singular WKT field is a message field, so it
  // has presence: null until the field is read. A present field with no inner fields reads as the
  // type's zero value (Instant.EPOCH, ...), which the parse method returns for empty bytes.

  static Element localInitElement(Field f, WellKnownType entry) {
    if (entry.nodeType() != null) {
      return dynamicLocalInit(f, entry);
    }
    TypeRef type = requireType(entry);
    String name = CodecTraits.local(f.javaName());
    if (f.label() == FieldLabel.REPEATED) {
      TypeRef namedList = TypeRefs.LIST.withGenerics(requireType(entry));
      return J.local(namedList, name, "new @T0<>()", TypeRefs.ARRAY_LIST);
    }
    return J.local(type, name, "null");
  }

  // Encode arm. Structured WKT: "if (v.field() != null) Wkt.writeXxx(out, n, v.field());", so a
  // present zero value (Instant.EPOCH) is written, as protobuf-java writes it. Wrapper WKT: "if
  // (v.field() != null) Wkt.writeWrap(out, n, Wkt.Wrap.KIND, v.field());". Repeated: "for (var e :
  // Wkt.method(e));".

  static Element emitEncode(Field f, WellKnownType entry, String out, String v) {
    if (entry.nodeType() != null) {
      return dynamicEncode(f, entry, out, v);
    }
    TypeRef wktRef = TypeRefs.WKT;
    int num = f.number();
    RawExpr g = J.raw("@N0.@N1()", v, f.javaName());

    if (f.label() == FieldLabel.REPEATED) {
      if (entry.isStructured()) {
        // for (var e : v.field()) Wkt.writeXxx(out, n, e); a default element is still written
        return J.forEachVar("e", "@E0", g)
            .body(
                J.expr(
                    "@T2.@N3(@N0, @L1, e)",
                    out,
                    num,
                    wktRef,
                    Objects.requireNonNull(entry.writeMethod())))
            .build();
      } else {
        // for (var e : v.field()) Wkt.writeWrap(out, n, Wkt.Wrap.KIND, e);
        return J.forEachVar("e", "@E0", g)
            .body(
                J.expr(
                    "@T2.writeWrap(@N0, @L1, @T2.Wrap.@N3, e)", out, num, wktRef, wrapKind(entry)))
            .build();
      }
    } else if (entry.isStructured()) {
      // if (v.field() != null) Wkt.writeXxx(out, n, v.field());
      return J.ifThen("@E0 != null", g)
          .body(
              J.expr(
                  "@T2.@N3(@N0, @L1, @E4)",
                  out,
                  num,
                  wktRef,
                  Objects.requireNonNull(entry.writeMethod()),
                  g))
          .build();
    } else {
      // if (v.field() != null) Wkt.writeWrap(out, n, Wkt.Wrap.KIND, v.field());
      return J.ifThen("@E0 != null", g)
          .body(
              J.expr(
                  "@T2.writeWrap(@N0, @L1, @T2.Wrap.@N3, @E4)",
                  out,
                  num,
                  wktRef,
                  wrapKind(entry),
                  g))
          .build();
    }
  }

  // Decode case, e.g. "case N -> field = Wkt.parseName(in.readByteArray());" or
  // "case N -> field = (Short) Wkt.parse(Wkt.Wrap.KIND, in.readByteArray());".
  static Case emitDecodeCase(Field f, WellKnownType entry, String in) {
    if (entry.nodeType() != null) {
      return dynamicDecodeCase(f, entry, in);
    }
    int num = f.number();
    String name = CodecTraits.local(f.javaName());
    RawExpr read = J.raw("@N0.readByteArray()", in);
    TypeRef wktRef = TypeRefs.WKT;

    Element assignment;
    if (f.label() == FieldLabel.REPEATED) {
      if (entry.isStructured()) {
        // field.add(Wkt.parseName(in.readByteArray()));
        assignment =
            J.expr(
                "@N0.add(@T1.@N2(@E3))",
                name,
                wktRef,
                Objects.requireNonNull(entry.parseMethod()),
                read);
      } else {
        TypeRef castRef = requireType(entry);
        // field.add((Short) Wkt.parse(Wkt.Wrap.KIND, in.readByteArray()));
        assignment =
            J.expr(
                "@N0.add((@T3) @T1.parse(@T1.Wrap.@N4, @E2))",
                name,
                wktRef,
                read,
                castRef,
                wrapKind(entry));
      }
    } else if (entry.isStructured()) {
      // field = Wkt.parseName(in.readByteArray());
      assignment =
          J.expr(
              "@N0 = @T1.@N2(@E3)",
              name,
              wktRef,
              Objects.requireNonNull(entry.parseMethod()),
              read);
    } else {
      TypeRef castRef = requireType(entry);
      // field = (Short) Wkt.parse(Wkt.Wrap.KIND, in.readByteArray());
      assignment =
          J.expr(
              "@N0 = (@T3) @T1.parse(@T1.Wrap.@N4, @E2)",
              name,
              wktRef,
              read,
              castRef,
              wrapKind(entry));
    }
    return J.caseArm(String.valueOf(num), assignment);
  }

  // --- dynamic WKT (Jackson node) arms ---
  // The component is the WKT's Jackson node type; the wire arm round-trips through the
  // :recordbuf-json DynamicWkt facade, which the generated codec references directly.

  static Element dynamicLocalInit(Field f, WellKnownType entry) {
    TypeRef type = Objects.requireNonNull(entry.nodeType(), "dynamic WKT has no node type");
    String name = CodecTraits.local(f.javaName());
    if (f.label() == FieldLabel.REPEATED) {
      TypeRef namedList = TypeRefs.LIST.withGenerics(type);
      return J.local(namedList, name, "new @T0<>()", TypeRefs.ARRAY_LIST);
    }
    return J.local(type, name, "null");
  }

  static Element dynamicEncode(Field f, WellKnownType entry, String out, String v) {
    int num = f.number();
    RawExpr g = J.raw("@N0.@N1()", v, f.javaName());
    if (f.label() == FieldLabel.REPEATED) {
      return J.forEachVar("e", "@E0", g)
          .body(
              J.expr(
                  "@T2.writeNested(@N0, @L1, @S3, e, sizes)",
                  out,
                  num,
                  TypeRefs.DYNAMIC_WKT,
                  entry.fqn()))
          .build();
    }
    return J.ifThen("@E0 != null", g)
        .body(
            J.expr(
                "@T2.writeNested(@N0, @L1, @S3, @E4, sizes)",
                out,
                num,
                TypeRefs.DYNAMIC_WKT,
                entry.fqn(),
                g))
        .build();
  }

  static Case dynamicDecodeCase(Field f, WellKnownType entry, String in) {
    // valueDecoded() returns the node cast to the component's concrete type where it is narrower
    // than JsonNode (Struct -> ObjectNode, ListValue -> ArrayNode).
    RawExpr decoded = valueDecoded(entry, J.raw("@N0.readByteArray()", in));
    Element assignment =
        f.label() == FieldLabel.REPEATED
            ? J.expr("@N0.add(@E1)", CodecTraits.local(f.javaName()), decoded)
            : J.expr("@N0 = @E1", CodecTraits.local(f.javaName()), decoded);
    return J.caseArm(String.valueOf(f.number()), assignment);
  }

  /** Size expression for a WKT value (returns {@code int} directly, no allocation). */
  private static RawExpr valueSize(WellKnownType entry, RawExpr value) {
    if (entry.nodeType() != null) {
      return J.raw("@T0.nestedSize(@S1, @E2, sizes)", TypeRefs.DYNAMIC_WKT, entry.fqn(), value);
    }
    if (entry.isStructured()) {
      return J.raw("@T0.@N1(@E2)", TypeRefs.WKT, Objects.requireNonNull(entry.sizeMethod()), value);
    }
    return J.raw("@T0.wrapSize(@T0.Wrap.@N1, @E2)", TypeRefs.WKT, wrapKind(entry), value);
  }

  /**
   * One WKT value decoded from its wire bytes, as an expression (the inverse of what is written),
   * cast to the member's Java type where the runtime returns a wider one.
   *
   * @param bytes the wire-bytes expression
   */
  private static RawExpr valueDecoded(WellKnownType entry, RawExpr bytes) {
    TypeRef nodeType = entry.nodeType();
    if (nodeType != null) {
      return nodeType.equals(TypeRefs.JSON_NODE)
          ? J.raw("@T0.decode(@S1, @E2)", TypeRefs.DYNAMIC_WKT, entry.fqn(), bytes)
          : J.raw("(@T2) @T0.decode(@S1, @E3)", TypeRefs.DYNAMIC_WKT, entry.fqn(), nodeType, bytes);
    }
    if (entry.isStructured()) {
      return J.raw(
          "@T0.@N1(@E2)", TypeRefs.WKT, Objects.requireNonNull(entry.parseMethod()), bytes);
    }
    return J.raw(
        "(@T0) @T1.parse(@T1.Wrap.@N2, @E3)",
        requireType(entry),
        TypeRefs.WKT,
        wrapKind(entry),
        bytes);
  }

  /** Size computation for a WKT field: mirrors {@link #emitEncode}. */
  private static Element sizeWktEncode(Field f, WellKnownType entry) {
    int num = f.number();
    RawExpr getter = CodecTraits.accessor(f.javaName());
    if (entry.nodeType() != null) {
      // Sized from the node, recording the nested lengths the encode arm reads back.
      if (f.label() == FieldLabel.REPEATED) {
        return J.forEachVar("e", "@E0", getter)
            .body(
                J.expr(
                    "size += @T2.lenDelimSize(@L0, @E1)",
                    num,
                    valueSize(entry, J.raw("e")),
                    TypeRefs.WIRE))
            .build();
      }
      return J.ifThen("@E0 != null", getter)
          .body(
              J.expr(
                  "size += @T2.lenDelimSize(@L0, @E1)",
                  num,
                  valueSize(entry, getter),
                  TypeRefs.WIRE))
          .build();
    }
    String methodName = entry.sizeMethod();
    if (f.label() == FieldLabel.REPEATED) {
      if (entry.isStructured()) {
        return J.forEachVar("e", "@E0", getter)
            .body(
                J.expr(
                    "size += @T3.lenDelimSize(@L0, @T1.@N2(e))",
                    num,
                    TypeRefs.WKT,
                    Objects.requireNonNull(methodName),
                    TypeRefs.WIRE))
            .build();
      }
      String kind = wrapKind(entry);
      return J.forEachVar("e", "@E0", getter)
          .body(
              J.expr(
                  "size += @T3.lenDelimSize(@L0, @T1.wrapSize(@T1.Wrap.@N2, e))",
                  num,
                  TypeRefs.WKT,
                  kind,
                  TypeRefs.WIRE))
          .build();
    }
    if (entry.isStructured()) {
      return J.ifThen("@E0 != null", getter)
          .body(
              J.expr(
                  "size += @T4.lenDelimSize(@L0, @T1.@N2(@E3))",
                  num,
                  TypeRefs.WKT,
                  Objects.requireNonNull(methodName),
                  getter,
                  TypeRefs.WIRE))
          .build();
    }
    String kind = wrapKind(entry);
    return J.ifThen("@E0 != null", getter)
        .body(
            J.expr(
                "size += @T4.lenDelimSize(@L0, @T1.wrapSize(@T1.Wrap.@N2, @E3))",
                num,
                TypeRefs.WKT,
                kind,
                getter,
                TypeRefs.WIRE))
        .build();
  }

  private static TypeRef requireType(WellKnownType entry) {
    return Objects.requireNonNull(entry.javaType(), "WKT javaType must resolve");
  }

  /**
   * The {@code Wkt.Wrap} constant name of a wrapper or bytes wrapper: the name of its wire scalar.
   */
  static String wrapKind(WellKnownType entry) {
    return Objects.requireNonNull(entry.wire(), "wrapper WKT has no wire scalar").name();
  }
}
