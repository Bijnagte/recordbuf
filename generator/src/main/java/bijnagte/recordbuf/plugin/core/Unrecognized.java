package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Generated code around the enum numbers a schema has no constant for: the accessors that report
 * them, and the arguments the runtime's {@code UnrecognizedEnums} takes for a map.
 */
final class Unrecognized {

  private static final String SUFFIX = "Unrecognized";

  private Unrecognized() {}

  /** Whether {@code f} is a map with enum values. */
  static boolean isEnumMap(Field f) {
    return f.shape() instanceof FieldShape.Map map && map.value() instanceof FieldShape.Enum;
  }

  /** The runtime's {@code MapKey} for the keys of a map field. */
  static RawExpr mapKey(Field f) {
    FieldShape.Map map = (FieldShape.Map) f.shape();
    RawExpr key = J.raw("@T0.@N1", TypeRefs.MAP_KEY, map.key().proto().name());
    String javaType = map.key().formatJavaType();
    return javaType == null
        ? key
        : J.raw(
            "@E0.as(k$ -> @E1, k$ -> @E2)",
            key,
            FormatConversions.formatParse(javaType, J.raw("k$")),
            FormatConversions.formatWrite(javaType, J.raw("k$")));
  }

  /** The value of a map key whose number has no constant. */
  static RawExpr absent(Field f) {
    return J.raw("@T0.forNumber(0)", f.mapValueType());
  }

  /** Puts a decoded entry of a map with a closed enum in the map. */
  static Element putClosed(Field f, String map) {
    return J.expr(
        "@T0.putClosed(@N1, unknown, @L2, @E3, _entry, @T4::forNumberOrNull, @E5)",
        TypeRefs.UNRECOGNIZED_ENUMS,
        map,
        f.number(),
        mapKey(f),
        f.mapValueType(),
        absent(f));
  }

  /** The entries of a map with enum values that are written from the map itself. */
  static RawExpr recognized(Field f, RawExpr record) {
    return J.raw(
        "@T0.recognized(@E1.@N2(), @E1.unknownFields(), @L3, @E4)",
        TypeRefs.UNRECOGNIZED_ENUMS,
        record,
        f.javaName(),
        f.number(),
        mapKey(f));
  }

  /** The compact constructor's statement that drops the numbers a map no longer has a place for. */
  static Element superseded(Field f) {
    return J.expr(
        "unknownFields = @T0.superseded(unknownFields, @L1, @E2, @N3, @E4)",
        TypeRefs.UNRECOGNIZED_ENUMS,
        f.number(),
        mapKey(f),
        f.javaName(),
        absent(f));
  }

  /** One accessor per enum field, oneof member and map with enum values. */
  static List<Method> accessors(Message m) {
    Set<String> taken = DerivedNames.members(m);
    List<Method> out = new ArrayList<>();
    Stream.concat(
            m.fields().stream(), m.oneofs().stream().map(Oneof::members).flatMap(List::stream))
        .filter(f -> f.shape() instanceof FieldShape.Enum || isEnumMap(f))
        .forEach(f -> out.add(accessor(f, name(f, taken))));
    return out;
  }

  /**
   * The record's {@code collectUnrecognized}: it reports each enum field through its accessor, and
   * hands each message field on, whose record reports its own.
   */
  static Method collect(Message m, TypeRef.Named recordRef) {
    Set<String> taken = DerivedNames.members(m);
    Method.Builder method =
        J.method("collectUnrecognized")
            .annotation(Annotation.OVERRIDE)
            .public_()
            .param(TypeRefs.UNRECOGNIZED_ENUMS_COLLECTOR, "found");
    for (Field f : m.fields()) {
      if (isEnumMap(f)) {
        method.body(
            J.expr("found.values(@S0, @N1(), @E2)", f.jsonName(), name(f, taken), mapKey(f)));
      } else if (f.shape() instanceof FieldShape.Enum) {
        method.body(
            f.facts().closedEnum() && !f.isRepeated()
                ? J.expr("found.value(@S0, @N1, @N2())", f.jsonName(), f.javaName(), name(f, taken))
                : J.expr(
                    f.isRepeated() ? "found.values(@S0, @N1())" : "found.value(@S0, @N1())",
                    f.jsonName(),
                    name(f, taken)));
      } else if (f.shape() instanceof FieldShape.Message) {
        String collect =
            f.flattened() != null
                ? "found.view(@S0, @N1)"
                : f.isRepeated() ? "found.messages(@S0, @N1)" : "found.message(@S0, @N1)";
        method.body(J.expr(collect, f.javaName(), f.javaName()));
      } else if (isMessageMap(f)) {
        method.body(J.expr("found.messageValues(@S0, @N1)", f.javaName(), f.javaName()));
      }
    }
    for (Oneof o : m.oneofs()) {
      for (Field f : o.members()) {
        if (f.shape() instanceof FieldShape.Enum) {
          method.body(
              f.facts().closedEnum()
                  ? J.expr(
                      "found.member(@S0, @S1, @N2, @N3())",
                      f.jsonName(),
                      o.jsonProperty(),
                      o.componentName(),
                      name(f, taken))
                  : J.expr(
                      "found.member(@S0, @S1, @N2())",
                      f.jsonName(),
                      o.jsonProperty(),
                      name(f, taken)));
        } else if (f.shape() instanceof FieldShape.Message) {
          method.body(
              J.ifThen(
                      "@N0 instanceof @T1 m$",
                      o.componentName(),
                      JacksonLeafSurface.caseRef(recordRef, o, f))
                  .body(
                      J.expr(
                          o.isIdentity(f)
                              ? "found.message(@S0, m$)"
                              : "found.message(@S0, m$.value())",
                          f.javaName()))
                  .build());
        }
      }
    }
    return method.build();
  }

  private static boolean isMessageMap(Field f) {
    return f.shape() instanceof FieldShape.Map map && map.value() instanceof FieldShape.Message;
  }

  /**
   * The record's {@code rewriteUnrecognized}: a copy with each field that an unrecognized value
   * concerns passed through the rewriter.
   */
  static Method rewrite(Message m, TypeRef.Named recordRef) {
    List<Element> changes = new ArrayList<>();
    RawExpr unknown = J.raw("rewriter.unknown(unknownFields)");
    boolean hasEnums = false;
    for (Field f : m.fields()) {
      RawExpr changed = rewritten(f);
      if (changed != null) {
        changes.add(J.expr("b$.@N0(@E1)", f.javaName(), changed));
      }
      if (f.shape() instanceof FieldShape.Enum || isEnumMap(f)) {
        unknown = unknownValue(unknown, f);
        hasEnums = true;
      }
    }
    for (Oneof o : m.oneofs()) {
      RawExpr changed = J.raw("@N0", o.componentName());
      boolean change = false;
      for (Field f : o.members()) {
        if (f.shape() instanceof FieldShape.Enum) {
          changed = J.raw("rewriter.optional(@S0, @E1)", f.jsonName(), changed);
          unknown = unknownValue(unknown, f);
          hasEnums = true;
          change = true;
        }
      }
      for (Field f : o.members()) {
        if (f.shape() instanceof FieldShape.Message) {
          TypeRef caseRef = JacksonLeafSurface.caseRef(recordRef, o, f);
          changed =
              o.isIdentity(f)
                  ? J.raw(
                      "@N0 instanceof @T1 m$ ? rewriter.message(m$) : @E2",
                      o.componentName(),
                      caseRef,
                      changed)
                  : J.raw(
                      "@N0 instanceof @T1 m$ ? new @T1(rewriter.message(m$.value())) : @E2",
                      o.componentName(),
                      caseRef,
                      changed);
          change = true;
        }
      }
      if (change) {
        changes.add(J.expr("b$.@N0(@E1)", o.componentName(), changed));
      }
    }
    Method.Builder method =
        J.method("rewriteUnrecognized")
            .annotation(Annotation.OVERRIDE)
            .public_()
            .returns(recordRef)
            .param(TypeRefs.UNRECOGNIZED_ENUMS_REWRITER, "rewriter");
    if (!hasEnums && changes.isEmpty()) {
      return method.body(J.ret("this")).build();
    }
    method.body(J.local(recordRef.sub("Builder"), "b$", "toBuilder()"));
    changes.forEach(method::body);
    if (hasEnums) {
      // Last: setting an enum field drops what was kept for it.
      method.body(J.expr("b$.unknownFields(@E0.build())", unknown));
    }
    return method.body(J.ret("b$.build()")).build();
  }

  /** The new value of a component, or null when no rewriter changes it. */
  private static @Nullable RawExpr rewritten(Field f) {
    String name = f.javaName();
    if (f.shape() instanceof FieldShape.Enum) {
      if (f.isRepeated()) {
        return J.raw("rewriter.known(@S0, @N1)", f.jsonName(), name);
      }
      return RecordSourceMapping.isNullableComponent(f)
          ? J.raw("rewriter.optional(@S0, @N1)", f.jsonName(), name)
          : null;
    }
    if (f.shape() instanceof FieldShape.Message) {
      if (f.isRepeated()) {
        return J.raw("rewriter.messages(@N0)", name);
      }
      boolean nullable = RecordSourceMapping.isNullableComponent(f);
      if (f.flattened() != null) {
        return J.raw(nullable ? "rewriter.optionalView(@N0)" : "rewriter.view(@N0)", name);
      }
      return J.raw(nullable ? "rewriter.optionalMessage(@N0)" : "rewriter.message(@N0)", name);
    }
    return isMessageMap(f) ? J.raw("rewriter.messageValues(@N0)", name) : null;
  }

  private static RawExpr unknownValue(RawExpr unknown, Field f) {
    return isEnumMap(f)
        ? J.raw(
            "@E0.map(@S1, @S2, @L3, @E4)",
            unknown,
            f.jsonName(),
            f.javaName(),
            f.number(),
            mapKey(f))
        : J.raw("@E0.field(@S1, @S2, @L3)", unknown, f.jsonName(), f.javaName(), f.number());
  }

  private static String name(Field f, Set<String> taken) {
    return DerivedNames.of(f, SUFFIX, taken);
  }

  private static Method accessor(Field f, String name) {
    Method.Builder method = J.method(name).public_();
    if (f.deprecated()) {
      method.annotation(Annotation.DEPRECATED);
    }
    if (isEnumMap(f)) {
      return method
          .javadoc(
              J.doc(
                  "The values of @N0 that @N1 has no constant for, by key. The map has the default"
                      + " for these keys.",
                  f.javaName(),
                  shortName(f.mapValueType())))
          .returns(TypeRefs.MAP.withGenerics(f.mapKeyType(), TypeRefs.UNRECOGNIZED_ENUM))
          .body(
              J.ret(
                  "@T0.values(unknownFields, @L1, @S2, @T3.class, @E4)",
                  TypeRefs.UNRECOGNIZED_ENUMS,
                  f.number(),
                  f.javaName(),
                  f.mapValueType(),
                  mapKey(f)))
          .build();
    }
    if (f.isRepeated()) {
      return method
          .javadoc(
              J.doc(
                  "The values of @N0 that @N1 has no constant for. The list leaves them out.",
                  f.javaName(),
                  shortName(f.elementType())))
          .returns(TypeRefs.LIST.withGenerics(TypeRefs.UNRECOGNIZED_ENUM))
          .body(
              J.ret(
                  "@T0.values(unknownFields, @L1, @S2, @T3.class)",
                  TypeRefs.UNRECOGNIZED_ENUMS,
                  f.number(),
                  f.javaName(),
                  f.elementType()))
          .build();
    }
    return method
        .javadoc(
            J.doc(
                "The value of @N0 when @N1 has no constant for it, else null.",
                f.javaName(),
                shortName(f.type())))
        .annotation(Annotation.NULLABLE)
        .returns(TypeRefs.UNRECOGNIZED_ENUM)
        .body(
            J.ret(
                "@T0.value(unknownFields, @L1, @S2, @T3.class)",
                TypeRefs.UNRECOGNIZED_ENUMS,
                f.number(),
                f.javaName(),
                f.type()))
        .build();
  }

  private static String shortName(TypeRef type) {
    return type instanceof TypeRef.Named named ? named.shortName() : type.toString();
  }
}
