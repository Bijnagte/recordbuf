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
import org.jspecify.annotations.Nullable;

/**
 * Well-known type (WKT) codec and local-initializer helper.
 *
 * <p>Each WKT field type has a {@code WellKnownType} that supplies the Java type name, the {@code
 * bijnagte.recordbuf.runtime.wkt.Wkt} static methods to call, and (optionally) a zero-default
 * expression.
 */
final class WktSourceMapping {

  private WktSourceMapping() {}

  static @Nullable WellKnownType resolve(Field f) {
    return f.shape() instanceof FieldShape.Wkt wkt ? wkt.wkt() : null;
  }

  static boolean isWkt(Field f) {
    return resolve(f) != null;
  }

  // Local default initializer, e.g. "Instant at = Instant.EPOCH;",
  // "List<Instant> whens = new ArrayList<>();" or "Integer i32 = null;".

  static Element localInitElement(Field f, WellKnownType entry) {
    if (entry.nodeType() != null) return dynamicLocalInit(f, entry);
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
    if (entry.nodeType() != null) return dynamicEncode(f, entry, out, v);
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
    if (entry.nodeType() != null) return dynamicDecodeCase(f, entry, in);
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
                  "@0.writeByteArray(@1, @2.encode(\"" + f.typeUrl() + "\", e))",
                  out,
                  num,
                  TypeRefs.DYNAMIC_WKT))
          .build();
    }
    return If.condition("@0 != null", g)
        .body(
            Element.expr(
                "@0.writeByteArray(@1, @2.encode(\"" + f.typeUrl() + "\", @3))",
                out,
                num,
                TypeRefs.DYNAMIC_WKT,
                g))
        .build();
  }

  static Case dynamicDecodeCase(Field f, WellKnownType entry, String in) {
    // decodeValue() returns the node cast to the component's concrete type where it is narrower
    // than JsonNode (Struct -> ObjectNode, ListValue -> ArrayNode).
    RawExpr decoded = decodeValue(f, entry, in + ".readByteArray()");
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
  static RawExpr encodeValue(Field f, WellKnownType entry, String value) {
    if (entry.nodeType() != null) {
      return RawExpr.of("@0.encode(\"" + f.typeUrl() + "\", @1)", TypeRefs.DYNAMIC_WKT, value);
    }
    if (entry.hasZeroDefault()) {
      return RawExpr.of("@0.@1(@2)", TypeRefs.WKT, entry.encodeMethod(), value);
    }
    return RawExpr.of("@0.wrap(@0.Wrap.@1, @2)", TypeRefs.WKT, wrapKind(entry), value);
  }

  /** Size expression for a WKT value (returns {@code int} directly, no allocation). */
  static RawExpr sizeValue(Field f, WellKnownType entry, String value) {
    if (entry.nodeType() != null) {
      // Dynamic WKT: no size method yet; fall back to encode().length.
      return RawExpr.of(
          "@0.encode(\"" + f.typeUrl() + "\", @1).length", TypeRefs.DYNAMIC_WKT, value);
    }
    if (entry.hasZeroDefault()) {
      return RawExpr.of("@0.@1(@2)", TypeRefs.WKT, entry.sizeMethod(), value);
    }
    return RawExpr.of("@0.wrapSize(@0.Wrap.@1, @2)", TypeRefs.WKT, wrapKind(entry), value);
  }

  /**
   * One WKT value decoded from its wire bytes, as an expression (the inverse of {@link
   * #encodeValue}), cast to the member's Java type where the runtime returns a wider one.
   *
   * @param bytes the rendered wire-bytes expression
   */
  static RawExpr decodeValue(Field f, WellKnownType entry, String bytes) {
    TypeRef nodeType = entry.nodeType();
    if (nodeType != null) {
      return nodeType.equals(TypeRefs.JSON_NODE)
          ? RawExpr.of("@0.decode(\"" + f.typeUrl() + "\", @1)", TypeRefs.DYNAMIC_WKT, bytes)
          : RawExpr.of(
              "(@2) @0.decode(\"" + f.typeUrl() + "\", @1)", TypeRefs.DYNAMIC_WKT, bytes, nodeType);
    }
    if (entry.hasZeroDefault()) {
      return RawExpr.of("@0.@1(@2)", TypeRefs.WKT, entry.parseMethod(), bytes);
    }
    return RawExpr.of(
        "(@0) @1.parse(@1.Wrap.@2, @3)", requireType(entry), TypeRefs.WKT, wrapKind(entry), bytes);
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
