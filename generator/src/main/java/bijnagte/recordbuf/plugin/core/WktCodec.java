package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.For;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.LocalVar;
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
      return LocalVar.builder(f.type(), f.javaName()).assigned(RawExpr.of("null"));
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
  public Element writeValue(Field f, String value) {
    WellKnownType entry = wkt(f);
    if (entry.nodeType() != null) {
      return Element.expr("out.writeByteArray(@0, @1)", f.number(), valueBytes(entry, value));
    }
    String writeMethod = entry.writeMethod();
    if (writeMethod != null) {
      return Element.expr("@0.@1(out, @2, @3)", TypeRefs.WKT, writeMethod, f.number(), value);
    }
    return Element.expr(
        "@0.writeWrap(out, @1, @0.Wrap.@2, @3)", TypeRefs.WKT, f.number(), wrapKind(entry), value);
  }

  /** Its size is tag + length + the encoded bytes of the same expression the write arm uses. */
  @Override
  public Element sizeValue(Field f, String value) {
    return Element.expr("size += Wire.lenDelimSize(@0, @1)", f.number(), valueSize(wkt(f), value));
  }

  @Override
  public Case decodeValueCase(Field f, RawExpr held, Function<Object, Element> assign) {
    return Case.of(
        String.valueOf(f.number()), assign.apply(valueDecoded(wkt(f), "in.readByteArray()")));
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
      return LocalVar.builder(namedList, name)
          .assigned(RawExpr.of("new @0<>()", TypeRefs.ARRAY_LIST));
    }
    if (entry.hasZeroDefault()) {
      return LocalVar.builder(type, name)
          .assigned(RawExpr.of(Objects.requireNonNull(entry.zeroDefault())));
    }
    // Wrapper WKT (nullable)
    return LocalVar.builder(type, name).assigned(RawExpr.of("null"));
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
    String g = v + "." + f.javaName() + "()";
    String wm = entry.writeMethod();

    if (f.label() == FieldLabel.REPEATED) {
      if (entry.hasZeroDefault()) {
        // for (var e : v.field()) Wkt.writeXxx(out, n, e); a default element is still written
        return For.enhanced("var e", g)
            .body(Element.expr("@2.@3(@0, @1, e)", out, num, wktRef, wm))
            .build();
      } else {
        // for (var e : v.field()) Wkt.writeWrap(out, n, Wkt.Wrap.KIND, e);
        return For.enhanced("var e", g)
            .body(
                Element.expr(
                    "@2.writeWrap(@0, @1, @2.Wrap.@3, e)", out, num, wktRef, wrapKind(entry)))
            .build();
      }
    } else if (entry.hasZeroDefault()) {
      String def = Objects.requireNonNull(entry.zeroDefault());
      // if (v.field() != null && !def.equals(v.field())) Wkt.writeXxx(out, n, v.field());
      return If.condition("@0 != null && !@1.equals(@0)", g, def)
          .body(Element.expr("@2.@3(@0, @1, @4)", out, num, wktRef, wm, g))
          .build();
    } else {
      // if (v.field() != null) Wkt.writeWrap(out, n, Wkt.Wrap.KIND, v.field());
      return If.condition("@0 != null", g)
          .body(
              Element.expr(
                  "@2.writeWrap(@0, @1, @2.Wrap.@3, @4)", out, num, wktRef, wrapKind(entry), g))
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
    String read = in + ".readByteArray()";
    TypeRef wktRef = TypeRefs.WKT;

    Element assignment;
    if (f.label() == FieldLabel.REPEATED) {
      if (entry.hasZeroDefault()) {
        // field.add(Wkt.parseName(in.readByteArray()));
        assignment = Element.expr("@0.add(@1.@2(@3))", name, wktRef, entry.parseMethod(), read);
      } else {
        TypeRef castRef = requireType(entry);
        // field.add((Short) Wkt.parse(Wkt.Wrap.KIND, in.readByteArray()));
        assignment =
            Element.expr(
                "@0.add((@3) @1.parse(@1.Wrap.@4, @2))",
                name,
                wktRef,
                read,
                castRef,
                wrapKind(entry));
      }
    } else if (entry.hasZeroDefault()) {
      // field = Wkt.parseName(in.readByteArray());
      assignment = Element.expr("@0 = @1.@2(@3)", name, wktRef, entry.parseMethod(), read);
    } else {
      TypeRef castRef = requireType(entry);
      // field = (Short) Wkt.parse(Wkt.Wrap.KIND, in.readByteArray());
      assignment =
          Element.expr(
              "@0 = (@3) @1.parse(@1.Wrap.@4, @2)", name, wktRef, read, castRef, wrapKind(entry));
    }
    return Case.of(String.valueOf(num), assignment);
  }

  // --- dynamic WKT (Jackson node) arms ---
  // The component is the WKT's Jackson node type; the wire arm round-trips through the
  // :recordbuf-json DynamicWkt facade, which the generated codec references directly.

  static Element dynamicLocalInit(Field f, WellKnownType entry) {
    TypeRef type = Objects.requireNonNull(entry.nodeType(), "dynamic WKT has no node type");
    String name = f.javaName();
    if (f.label() == FieldLabel.REPEATED) {
      TypeRef namedList = TypeRefs.LIST.withGenerics(type);
      return LocalVar.builder(namedList, name)
          .assigned(RawExpr.of("new @0<>()", TypeRefs.ARRAY_LIST));
    }
    return LocalVar.builder(type, name).assigned(RawExpr.of("null"));
  }

  static Element dynamicEncode(Field f, WellKnownType entry, String out, String v) {
    int num = f.number();
    String g = v + "." + f.javaName() + "()";
    if (f.label() == FieldLabel.REPEATED) {
      return For.enhanced("var e", g)
          .body(
              Element.expr(
                  "@0.writeByteArray(@1, @2.encode(\"" + entry.fqn() + "\", e))",
                  out,
                  num,
                  TypeRefs.DYNAMIC_WKT))
          .build();
    }
    return If.condition("@0 != null", g)
        .body(
            Element.expr(
                "@0.writeByteArray(@1, @2.encode(\"" + entry.fqn() + "\", @3))",
                out,
                num,
                TypeRefs.DYNAMIC_WKT,
                g))
        .build();
  }

  static Case dynamicDecodeCase(Field f, WellKnownType entry, String in) {
    // valueDecoded() returns the node cast to the component's concrete type where it is narrower
    // than JsonNode (Struct -> ObjectNode, ListValue -> ArrayNode).
    RawExpr decoded = valueDecoded(entry, in + ".readByteArray()");
    Element assignment =
        f.label() == FieldLabel.REPEATED
            ? Element.expr("@0.add(@1)", f.javaName(), decoded)
            : Element.expr("@0 = @1", f.javaName(), decoded);
    return Case.of(String.valueOf(f.number()), assignment);
  }

  /**
   * The wire bytes of one WKT value, as an expression -- for a oneof member, which is written
   * whenever it is set (no default elision): {@code Wkt.timestamp(x)}, {@code Wkt.wrap(Wkt.Wrap.K,
   * x)}, or {@code DynamicWkt.encode("<fqn>", x)}.
   *
   * @param value the rendered value expression
   */
  private static RawExpr valueBytes(WellKnownType entry, String value) {
    if (entry.nodeType() != null) {
      return RawExpr.of("@0.encode(\"" + entry.fqn() + "\", @1)", TypeRefs.DYNAMIC_WKT, value);
    }
    if (entry.hasZeroDefault()) {
      return RawExpr.of("@0.@1(@2)", TypeRefs.WKT, entry.encodeMethod(), value);
    }
    return RawExpr.of("@0.wrap(@0.Wrap.@1, @2)", TypeRefs.WKT, wrapKind(entry), value);
  }

  /** Size expression for a WKT value (returns {@code int} directly, no allocation). */
  private static RawExpr valueSize(WellKnownType entry, String value) {
    if (entry.nodeType() != null) {
      // Dynamic WKT: no size method yet; fall back to encode().length.
      return RawExpr.of(
          "@0.encode(\"" + entry.fqn() + "\", @1).length", TypeRefs.DYNAMIC_WKT, value);
    }
    if (entry.hasZeroDefault()) {
      return RawExpr.of("@0.@1(@2)", TypeRefs.WKT, entry.sizeMethod(), value);
    }
    return RawExpr.of("@0.wrapSize(@0.Wrap.@1, @2)", TypeRefs.WKT, wrapKind(entry), value);
  }

  /**
   * One WKT value decoded from its wire bytes, as an expression (the inverse of {@link
   * #valueBytes}), cast to the member's Java type where the runtime returns a wider one.
   *
   * @param bytes the rendered wire-bytes expression
   */
  private static RawExpr valueDecoded(WellKnownType entry, String bytes) {
    TypeRef nodeType = entry.nodeType();
    if (nodeType != null) {
      return nodeType.equals(TypeRefs.JSON_NODE)
          ? RawExpr.of("@0.decode(\"" + entry.fqn() + "\", @1)", TypeRefs.DYNAMIC_WKT, bytes)
          : RawExpr.of(
              "(@2) @0.decode(\"" + entry.fqn() + "\", @1)", TypeRefs.DYNAMIC_WKT, bytes, nodeType);
    }
    if (entry.hasZeroDefault()) {
      return RawExpr.of("@0.@1(@2)", TypeRefs.WKT, entry.parseMethod(), bytes);
    }
    return RawExpr.of(
        "(@0) @1.parse(@1.Wrap.@2, @3)", requireType(entry), TypeRefs.WKT, wrapKind(entry), bytes);
  }

  /** Size computation for a WKT field: mirrors {@link #emitEncode}. */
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
                    "size += Wire.lenDelimSize(@0, @1.length)", num, valueBytes(entry, "e")))
            .build();
      }
      return If.condition("@0 != null", getter)
          .body(
              Element.expr(
                  "size += Wire.lenDelimSize(@0, @1.length)", num, valueBytes(entry, getter)))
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
      String kind = wrapKind(entry);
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
    String kind = wrapKind(entry);
    return If.condition("@0 != null", getter)
        .body(Element.expr(sizeExpr, TypeRefs.CODED_OUTPUT_STREAM, num, TypeRefs.WKT, kind, getter))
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
