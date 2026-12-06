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
 * methods to call, and (optionally) a zero-default expression. Decoding one cannot report a
 * violation.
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
      return J.local(f.type(), f.javaName(), "null");
    }
    return localInitElement(f, wkt(f));
  }

  @Override
  public Case decodeCase(Field f) {
    return emitDecodeCase(f, wkt(f), "in");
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
    WellKnownType entry = wkt(f);
    if (entry.nodeType() != null) {
      return J.expr("out.writeByteArray(@L0, @E1)", f.number(), valueBytes(entry, value));
    }
    String writeMethod = entry.writeMethod();
    if (writeMethod != null) {
      return J.expr("@T0.@N1(out, @L2, @E3)", TypeRefs.WKT, writeMethod, f.number(), value);
    }
    return J.expr(
        "@T0.writeWrap(out, @L1, @T0.Wrap.@N2, @E3)",
        TypeRefs.WKT,
        f.number(),
        wrapKind(entry),
        value);
  }

  /** Its size is tag + length + the encoded bytes of the same expression the write arm uses. */
  @Override
  public Element sizeValue(Field f, RawExpr value) {
    return J.expr("size += Wire.lenDelimSize(@L0, @E1)", f.number(), valueSize(wkt(f), value));
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<RawExpr, Element> assign) {
    return J.caseArm(
        String.valueOf(f.number()),
        assign.apply(valueDecoded(wkt(f), J.raw("in.readByteArray()"))));
  }

  private static WellKnownType wkt(Field f) {
    if (f.shape() instanceof FieldShape.Wkt wkt) {
      return wkt.wkt();
    }
    throw new UnsupportedOperationException("not a well-known-type field: " + f.name());
  }

  // Local default initializer, e.g. "Instant at = Instant.EPOCH;",
  // "List<Instant> whens = new ArrayList<>();" or "Integer i32 = null;".

  static Element localInitElement(Field f, WellKnownType entry) {
    if (entry.nodeType() != null) {
      return dynamicLocalInit(f, entry);
    }
    TypeRef type = requireType(entry);
    String name = f.javaName();
    if (f.label() == FieldLabel.REPEATED) {
      TypeRef namedList = TypeRefs.LIST.withGenerics(requireType(entry));
      return J.local(namedList, name, "new @T0<>()", TypeRefs.ARRAY_LIST);
    }
    if (entry.hasZeroDefault()) {
      return J.local(type, name, "@E0", zeroDefault(entry));
    }
    // Wrapper WKT (nullable)
    return J.local(type, name, "null");
  }

  // Encode arm. Structured WKT: "if (!v.field().equals(ZERO)) out.writeByteArray(n,
  // Wkt.method(v.field()));". Wrapper WKT: "if (v.field() != null) out.writeByteArray(n,
  // Wkt.wrap(Wkt.Wrap.KIND, v.field()));". Repeated: "for (var e : v.field()) out.writeByteArray(n,
  // Wkt.method(e));".

  static Element emitEncode(Field f, WellKnownType entry, String out, String v) {
    if (entry.nodeType() != null) {
      return dynamicEncode(f, entry, out, v);
    }
    TypeRef wktRef = TypeRefs.WKT;
    int num = f.number();
    RawExpr g = J.raw("@N0.@N1()", v, f.javaName());

    if (f.label() == FieldLabel.REPEATED) {
      if (entry.hasZeroDefault()) {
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
    } else if (entry.hasZeroDefault()) {
      // if (v.field() != null && !def.equals(v.field())) Wkt.writeXxx(out, n, v.field());
      return J.ifThen("@E0 != null && !@E1.equals(@E0)", g, zeroDefault(entry))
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
    String name = f.javaName();
    RawExpr read = J.raw("@N0.readByteArray()", in);
    TypeRef wktRef = TypeRefs.WKT;

    Element assignment;
    if (f.label() == FieldLabel.REPEATED) {
      if (entry.hasZeroDefault()) {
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
    } else if (entry.hasZeroDefault()) {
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
    String name = f.javaName();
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
                  "@N0.writeByteArray(@L1, @T2.encode(@S3, e))",
                  out,
                  num,
                  TypeRefs.DYNAMIC_WKT,
                  entry.fqn()))
          .build();
    }
    return J.ifThen("@E0 != null", g)
        .body(
            J.expr(
                "@N0.writeByteArray(@L1, @T2.encode(@S3, @E4))",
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
            ? J.expr("@N0.add(@E1)", f.javaName(), decoded)
            : J.expr("@N0 = @E1", f.javaName(), decoded);
    return J.caseArm(String.valueOf(f.number()), assignment);
  }

  /**
   * The wire bytes of one WKT value, as an expression -- for a oneof member, which is written
   * whenever it is set (no default elision): {@code Wkt.timestamp(x)}, {@code Wkt.wrap(Wkt.Wrap.K,
   * x)}, or {@code DynamicWkt.encode("<fqn>", x)}.
   *
   * @param value the value expression
   */
  private static RawExpr valueBytes(WellKnownType entry, RawExpr value) {
    if (entry.nodeType() != null) {
      return J.raw("@T0.encode(@S1, @E2)", TypeRefs.DYNAMIC_WKT, entry.fqn(), value);
    }
    if (entry.hasZeroDefault()) {
      return J.raw(
          "@T0.@N1(@E2)", TypeRefs.WKT, Objects.requireNonNull(entry.encodeMethod()), value);
    }
    return J.raw("@T0.wrap(@T0.Wrap.@N1, @E2)", TypeRefs.WKT, wrapKind(entry), value);
  }

  /** Size expression for a WKT value (returns {@code int} directly, no allocation). */
  private static RawExpr valueSize(WellKnownType entry, RawExpr value) {
    if (entry.nodeType() != null) {
      // Dynamic WKT: no size method yet; fall back to encode().length.
      return J.raw("@T0.encode(@S1, @E2).length", TypeRefs.DYNAMIC_WKT, entry.fqn(), value);
    }
    if (entry.hasZeroDefault()) {
      return J.raw("@T0.@N1(@E2)", TypeRefs.WKT, Objects.requireNonNull(entry.sizeMethod()), value);
    }
    return J.raw("@T0.wrapSize(@T0.Wrap.@N1, @E2)", TypeRefs.WKT, wrapKind(entry), value);
  }

  /**
   * One WKT value decoded from its wire bytes, as an expression (the inverse of {@link
   * #valueBytes}), cast to the member's Java type where the runtime returns a wider one.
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
    if (entry.hasZeroDefault()) {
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
      // A dynamic WKT writes through DynamicWkt.encode("<fqn>", value) (the same expression the
      // encode arm uses), so its size is tag + length + those encoded bytes.
      if (f.label() == FieldLabel.REPEATED) {
        return J.forEachVar("e", "@E0", getter)
            .body(
                J.expr(
                    "size += Wire.lenDelimSize(@L0, @E1.length)",
                    num,
                    valueBytes(entry, J.raw("e"))))
            .build();
      }
      return J.ifThen("@E0 != null", getter)
          .body(
              J.expr("size += Wire.lenDelimSize(@L0, @E1.length)", num, valueBytes(entry, getter)))
          .build();
    }
    String methodName = entry.sizeMethod();
    if (f.label() == FieldLabel.REPEATED) {
      if (entry.hasZeroDefault()) {
        return J.forEachVar("e", "@E0", getter)
            .body(
                J.expr(
                    "size += Wire.lenDelimSize(@L0, @T1.@N2(e))",
                    num,
                    TypeRefs.WKT,
                    Objects.requireNonNull(methodName)))
            .build();
      }
      String kind = wrapKind(entry);
      return J.forEachVar("e", "@E0", getter)
          .body(
              J.expr(
                  "size += Wire.lenDelimSize(@L0, @T1.wrapSize(@T1.Wrap.@N2, e))",
                  num,
                  TypeRefs.WKT,
                  kind))
          .build();
    }
    if (entry.hasZeroDefault()) {
      return J.ifThen("@E0 != null && !@E0.equals(@E1)", getter, zeroDefault(entry))
          .body(
              J.expr(
                  "size += Wire.lenDelimSize(@L0, @T1.@N2(@E3))",
                  num,
                  TypeRefs.WKT,
                  Objects.requireNonNull(methodName),
                  getter))
          .build();
    }
    String kind = wrapKind(entry);
    return J.ifThen("@E0 != null", getter)
        .body(
            J.expr(
                "size += Wire.lenDelimSize(@L0, @T1.wrapSize(@T1.Wrap.@N2, @E3))",
                num,
                TypeRefs.WKT,
                kind,
                getter))
        .build();
  }

  /** The zero value of a structured WKT, such as {@code Instant.EPOCH} or {@code Duration.ZERO}. */
  private static RawExpr zeroDefault(WellKnownType entry) {
    return J.raw(Objects.requireNonNull(entry.zeroDefault()));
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
