package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.CommaList;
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
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Generated code around what a schema does not know: the accessors that report enum numbers and
 * oneof members, the walk over all unknowns, and the arguments the runtime takes for a map.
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
        TypeRefs.UNKNOWNS,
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
        TypeRefs.UNKNOWNS,
        record,
        f.javaName(),
        f.number(),
        mapKey(f));
  }

  /** The compact constructor's statement that drops the numbers a map no longer has a place for. */
  static Element superseded(Field f) {
    return J.expr(
        "unknownFields = @T0.superseded(unknownFields, @L1, @E2, @N3, @E4)",
        TypeRefs.UNKNOWNS,
        f.number(),
        mapKey(f),
        f.javaName(),
        absent(f));
  }

  /**
   * Whether {@code m} can hold the name of a oneof member from JSON: its own, or for a view that of
   * a composite, whose file may have Jackson on when the view's has not.
   */
  static boolean keepsMembers(Message m, boolean jackson) {
    return jackson || m.viewInterface() != null;
  }

  /**
   * One accessor per enum field, oneof member and map with enum values, and with {@code jackson}
   * one per oneof, whose discriminator in JSON can be unknown.
   */
  static List<Method> accessors(Message m, boolean jackson) {
    Set<String> taken = DerivedNames.members(m);
    List<Method> out = new ArrayList<>();
    Stream.concat(
            m.fields().stream(), m.oneofs().stream().map(Oneof::members).flatMap(List::stream))
        .filter(f -> f.shape() instanceof FieldShape.Enum || isEnumMap(f))
        .forEach(f -> out.add(accessor(m, f, name(f, taken))));
    if (keepsMembers(m, jackson)) {
      m.oneofs().forEach(o -> out.add(accessor(m, o, name(o, taken))));
    }
    return out;
  }

  /**
   * The record's {@code collectUnknowns}: it reports each enum field and oneof through its
   * accessor, hands each message field on, whose record reports its own, and then the carriers.
   */
  static Method collect(Message m, TypeRef.Named recordRef, boolean jackson) {
    Set<String> taken = DerivedNames.members(m);
    Method.Builder method =
        J.method("collectUnknowns")
            .annotation(Annotation.OVERRIDE)
            .public_()
            .param(TypeRefs.UNKNOWNS_COLLECTOR, "found");
    for (Field f : m.fields()) {
      if (isEnumMap(f)) {
        method.body(
            J.expr("found.values(@S0, @N1(), @E2)", f.jsonName(), name(f, taken), mapKey(f)));
      } else if (f.shape() instanceof FieldShape.Enum) {
        method.body(
            f.facts().closedEnum() && !f.isRepeated()
                ? J.expr(
                    "found.value(@S0, @E1, @N2())",
                    f.jsonName(),
                    SealedSourceMapping.read(m, f.javaName()),
                    name(f, taken))
                : J.expr(
                    f.isRepeated() ? "found.values(@S0, @N1())" : "found.value(@S0, @N1())",
                    f.jsonName(),
                    name(f, taken)));
      } else if (f.shape() instanceof FieldShape.Message) {
        String collect =
            f.flattened() != null
                ? "found.view(@S0, @E1)"
                : f.isRepeated() ? "found.messages(@S0, @E1)" : "found.message(@S0, @E1)";
        method.body(J.expr(collect, f.javaName(), SealedSourceMapping.read(m, f.javaName())));
      } else if (isMessageMap(f)) {
        method.body(
            J.expr(
                "found.messageValues(@S0, @E1)",
                f.javaName(),
                SealedSourceMapping.read(m, f.javaName())));
      }
    }
    for (Oneof o : m.oneofs()) {
      if (keepsMembers(m, jackson)) {
        method.body(J.expr("found.oneof(@S0, @N1())", o.jsonProperty(), name(o, taken)));
      }
      for (Field f : o.members()) {
        if (f.shape() instanceof FieldShape.Enum) {
          method.body(
              f.facts().closedEnum()
                  ? J.expr(
                      "found.member(@S0, @S1, @E2, @N3())",
                      f.jsonName(),
                      o.jsonProperty(),
                      SealedSourceMapping.read(m, o.componentName()),
                      name(f, taken))
                  : J.expr(
                      "found.member(@S0, @S1, @N2())",
                      f.jsonName(),
                      o.jsonProperty(),
                      name(f, taken)));
        } else if (f.shape() instanceof FieldShape.Message) {
          method.body(
              J.ifThen(
                      "@E0 instanceof @T1 m$",
                      SealedSourceMapping.read(m, o.componentName()),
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
    method.body(
        J.expr(
            "found.fields(@E0, @T1.of(@E2), @T1.of(@E3))",
            SealedSourceMapping.read(m, "unknownFields"),
            TypeRefs.LIST,
            numbers(m, f -> f.shape() instanceof FieldShape.Enum),
            numbers(m, Unrecognized::isEnumMap)));
    if (jackson) {
      method.body(J.expr("found.properties(@E0)", SealedSourceMapping.read(m, "jsonExtras")));
    }
    return method.build();
  }

  /** The numbers of the fields and oneof members that pass {@code test}. */
  private static CommaList numbers(Message m, Predicate<Field> test) {
    return J.commaList(
        Stream.concat(m.fields().stream(), m.oneofs().stream().flatMap(o -> o.members().stream()))
            .filter(test)
            .map(f -> J.raw("@L0", f.number()))
            .toList());
  }

  private static boolean isMessageMap(Field f) {
    return f.shape() instanceof FieldShape.Map map && map.value() instanceof FieldShape.Message;
  }

  /**
   * The record's {@code rewriteUnknowns}: a copy with each field that an unrecognized value
   * concerns passed through the rewriter.
   *
   * @param inline whether setting a oneof drops unknown properties, so that they are set after it
   */
  static Method rewrite(Message m, TypeRef.Named recordRef, boolean jackson, boolean inline) {
    List<Element> changes = new ArrayList<>();
    RawExpr unknown = J.raw("rewriter.unknown(@E0)", SealedSourceMapping.read(m, "unknownFields"));
    boolean hasValues = false;
    for (Field f : m.fields()) {
      RawExpr changed = rewritten(m, f);
      if (changed != null) {
        changes.add(J.expr("b$.@N0(@E1)", f.javaName(), changed));
      }
      if (f.shape() instanceof FieldShape.Enum || isEnumMap(f)) {
        unknown = unknownValue(unknown, f);
        hasValues = true;
      }
    }
    for (Oneof o : m.oneofs()) {
      RawExpr current = SealedSourceMapping.read(m, o.componentName());
      RawExpr changed = current;
      boolean change = false;
      for (Field f : o.members()) {
        if (f.shape() instanceof FieldShape.Enum) {
          changed = J.raw("rewriter.optional(@S0, @E1)", f.jsonName(), changed);
          unknown = unknownValue(unknown, f);
          hasValues = true;
          change = true;
        }
      }
      for (Field f : o.members()) {
        if (f.shape() instanceof FieldShape.Message) {
          TypeRef caseRef = JacksonLeafSurface.caseRef(recordRef, o, f);
          changed =
              o.isIdentity(f)
                  ? J.raw(
                      "@E0 instanceof @T1 m$ ? rewriter.message(m$) : @E2",
                      current,
                      caseRef,
                      changed)
                  : J.raw(
                      "@E0 instanceof @T1 m$ ? new @T1(rewriter.message(m$.value())) : @E2",
                      current,
                      caseRef,
                      changed);
          change = true;
        }
      }
      if (keepsMembers(m, jackson)) {
        unknown = J.raw("@E0.oneof(@S1, @S2)", unknown, o.jsonProperty(), o.componentName());
        hasValues = true;
      }
      if (change) {
        changes.add(J.expr("b$.@N0(@E1)", o.componentName(), changed));
      }
    }
    Method.Builder method =
        J.method("rewriteUnknowns")
            .annotation(Annotation.OVERRIDE)
            .public_()
            .returns(recordRef)
            .param(TypeRefs.UNKNOWNS_REWRITER, "rewriter");
    if (!hasValues && changes.isEmpty()) {
      return method.body(J.ret("this")).build();
    }
    TypeRef builder = recordRef.sub("Builder");
    method.body(
        m.sealed() == null
            ? J.local(builder, "b$", "toBuilder()")
            : J.local(builder, "b$", "new @T0(this)", builder));
    RawExpr extras = SealedSourceMapping.read(m, "jsonExtras");
    if (jackson && inline) {
      // First all the same: the rewriter takes the JSON of unknown members from them.
      method.body(J.local(TypeRefs.JSON_NODE_MAP, "x$", "rewriter.extras(@E0)", extras));
      changes.forEach(method::body);
      method.body(J.expr("b$.jsonExtras(x$)"));
    } else {
      if (jackson) {
        method.body(J.expr("b$.jsonExtras(rewriter.extras(@E0))", extras));
      }
      changes.forEach(method::body);
    }
    if (hasValues) {
      // Last: setting an enum field or a oneof drops what was kept for it.
      method.body(J.expr("b$.unknownFields(@E0.build())", unknown));
    }
    return method.body(J.ret("b$.build()")).build();
  }

  /** The new value of a component, or null when no rewriter changes it. */
  private static @Nullable RawExpr rewritten(Message m, Field f) {
    RawExpr name = SealedSourceMapping.read(m, f.javaName());
    if (f.shape() instanceof FieldShape.Enum) {
      if (f.isRepeated()) {
        return J.raw("rewriter.known(@S0, @E1)", f.jsonName(), name);
      }
      if (CodecTraits.isRequired(f)) {
        return J.raw("rewriter.required(@S0, @E1)", f.jsonName(), name);
      }
      return RecordSourceMapping.isNullableComponent(f)
          ? J.raw("rewriter.optional(@S0, @E1)", f.jsonName(), name)
          : null;
    }
    if (f.shape() instanceof FieldShape.Message) {
      if (f.isRepeated()) {
        return J.raw("rewriter.messages(@E0)", name);
      }
      boolean nullable = RecordSourceMapping.isNullableComponent(f);
      if (f.flattened() != null) {
        return J.raw(nullable ? "rewriter.optionalView(@E0)" : "rewriter.view(@E0)", name);
      }
      return J.raw(nullable ? "rewriter.optionalMessage(@E0)" : "rewriter.message(@E0)", name);
    }
    return isMessageMap(f) ? J.raw("rewriter.messageValues(@E0)", name) : null;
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

  private static String name(Oneof o, Set<String> taken) {
    return DerivedNames.of(o.name(), SUFFIX, taken);
  }

  private static Method accessor(Message m, Oneof o, String name) {
    return J.method(name)
        .public_()
        .javadoc(
            J.doc(
                "What the JSON named as the member of @N0 when the schema has no such member, else"
                    + " null.",
                o.componentName()))
        .annotation(Annotation.NULLABLE)
        .returns(TypeRefs.UNRECOGNIZED_MEMBER)
        .body(
            J.ret(
                "@T0.member(@E1, @S2, @T3.of(@E4))",
                TypeRefs.UNKNOWNS,
                SealedSourceMapping.read(m, "unknownFields"),
                o.componentName(),
                TypeRefs.LIST,
                J.commaList(o.members().stream().map(f -> J.stringLiteral(f.jsonName())).toList())))
        .build();
  }

  private static Method accessor(Message m, Field f, String name) {
    RawExpr unknown = SealedSourceMapping.read(m, "unknownFields");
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
                  "@T0.values(@E1, @L2, @S3, @T4.class, @E5)",
                  TypeRefs.UNKNOWNS,
                  unknown,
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
                  "@T0.values(@E1, @L2, @S3, @T4.class)",
                  TypeRefs.UNKNOWNS,
                  unknown,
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
                "@T0.value(@E1, @L2, @S3, @T4.class)",
                TypeRefs.UNKNOWNS,
                unknown,
                f.number(),
                f.javaName(),
                f.type()))
        .build();
  }

  private static String shortName(TypeRef type) {
    return type instanceof TypeRef.Named named ? named.shortName() : type.toString();
  }
}
