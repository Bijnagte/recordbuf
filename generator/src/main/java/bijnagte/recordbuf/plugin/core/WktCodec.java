package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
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
    return forEachValue(f, J.raw("v.@N0()", f.javaName()), value -> writeValue(f, value));
  }

  @Override
  public Element sizeSlot(Field f) {
    return forEachValue(f, CodecTraits.accessor(f.javaName()), value -> sizeValue(f, value));
  }

  @Override
  public Element decodeLocal(Field f) {
    if (CodecTraits.isRequired(f)) {
      // A not_null well-known type starts absent, so a missing value reaches the constructor.
      return J.local(f.type(), CodecTraits.local(f.javaName()), "null");
    }
    WellKnownType entry = wkt(f);
    TypeRef type = entry.nodeType() != null ? entry.nodeType() : requireType(entry);
    String name = CodecTraits.local(f.javaName());
    return f.isRepeated()
        ? J.local(TypeRefs.LIST.withGenerics(type), name, "new @T0<>()", TypeRefs.ARRAY_LIST)
        : J.local(type, name, "null");
  }

  @Override
  public Case decodeCase(Field f) {
    String name = CodecTraits.local(f.javaName());
    return decodeValueCase(
        f,
        // A later occurrence replaces the value, so what is held already does not matter.
        J.raw("null"),
        decoded -> J.expr(f.isRepeated() ? "@N0.add(@E1)" : "@N0 = @E1", name, decoded));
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

  /**
   * What the codec does with each value of {@code f}: every element of a repeated field, a default
   * one included, or the value of a singular field that is present.
   */
  private static Element forEachValue(Field f, RawExpr getter, Function<RawExpr, Element> body) {
    return f.isRepeated()
        ? J.forEachVar("e", "@E0", getter).body(body.apply(J.raw("e"))).build()
        : J.ifThen("@E0 != null", getter).body(body.apply(getter)).build();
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
