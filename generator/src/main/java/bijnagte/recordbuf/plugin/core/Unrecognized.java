package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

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
    Set<String> taken = memberNames(m);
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
    Set<String> taken = memberNames(m);
    Method.Builder method =
        J.method("collectUnrecognized")
            .annotation(Annotation.OVERRIDE)
            .public_()
            .param(TypeRefs.UNRECOGNIZED_ENUMS_COLLECTOR, "found");
    for (Field f : m.fields()) {
      if (f.shape() instanceof FieldShape.Enum || isEnumMap(f)) {
        method.body(report(f, taken));
      } else if (f.shape() instanceof FieldShape.Message) {
        method.body(
            J.expr(
                f.isRepeated() ? "found.messages(@S0, @N1)" : "found.message(@S0, @N1)",
                f.javaName(),
                f.javaName()));
      } else if (f.shape() instanceof FieldShape.Map map
          && map.value() instanceof FieldShape.Message) {
        method.body(J.expr("found.messageValues(@S0, @N1)", f.javaName(), f.javaName()));
      }
    }
    for (Oneof o : m.oneofs()) {
      for (Field f : o.members()) {
        if (f.shape() instanceof FieldShape.Enum) {
          method.body(report(f, taken));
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

  private static Element report(Field f, Set<String> taken) {
    if (isEnumMap(f)) {
      return J.expr(
          "found.entries(@S0, @T1.class, @N2())", f.javaName(), f.mapValueType(), name(f, taken));
    }
    return J.expr(
        f.isRepeated()
            ? "found.numbers(@S0, @T1.class, @N2())"
            : "found.number(@S0, @T1.class, @N2())",
        f.javaName(),
        f.isRepeated() ? f.elementType() : f.type(),
        name(f, taken));
  }

  /** The names of the record's components and accessors. */
  private static Set<String> memberNames(Message m) {
    Set<String> names = new HashSet<>();
    for (Field f : m.fields()) {
      names.add(f.javaName());
      FlattenedView view = f.flattened();
      if (view != null) {
        names.addAll(memberNames(view.view()));
      }
    }
    for (Oneof o : m.oneofs()) {
      names.add(o.componentName());
      o.members().forEach(member -> names.add(member.javaName()));
    }
    return names;
  }

  private static String name(Field f, Set<String> taken) {
    String name = JavaNames.component(f.name()) + SUFFIX;
    return taken.contains(name) ? name + "_" : name;
  }

  private static Method accessor(Field f, String name) {
    Method.Builder method = J.method(name).public_();
    if (isEnumMap(f)) {
      return method
          .javadoc(
              J.doc(
                  "The numbers of @N0 that @N1 has no constant for, by key. The map"
                      + " has the default for these keys.",
                  f.javaName(),
                  shortName(f.mapValueType())))
          .returns(TypeRefs.MAP.withGenerics(f.mapKeyType(), TypeRef.INTEGER))
          .body(
              J.ret(
                  "@T0.entries(unknownFields, @L1, @E2)",
                  TypeRefs.UNRECOGNIZED_ENUMS,
                  f.number(),
                  mapKey(f)))
          .build();
    }
    if (f.isRepeated()) {
      return method
          .javadoc(
              J.doc(
                  "The numbers of @N0 that @N1 has no constant for. The list leaves" + " them out.",
                  f.javaName(),
                  shortName(f.elementType())))
          .returns(TypeRefs.LIST.withGenerics(TypeRef.INTEGER))
          .body(J.ret("@T0.numbers(unknownFields, @L1)", TypeRefs.UNRECOGNIZED_ENUMS, f.number()))
          .build();
    }
    return method
        .javadoc(
            J.doc(
                "The number of @N0 when @N1 has no constant for it, else null.",
                f.javaName(),
                shortName(f.type())))
        .annotation(Annotation.NULLABLE)
        .returns(TypeRef.INTEGER)
        .body(J.ret("@T0.number(unknownFields, @L1)", TypeRefs.UNRECOGNIZED_ENUMS, f.number()))
        .build();
  }

  private static String shortName(TypeRef type) {
    return type instanceof TypeRef.Named named ? named.shortName() : type.toString();
  }
}
