package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldFacts;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import com.google.protobuf.ByteString;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import org.jspecify.annotations.Nullable;

/**
 * The default a schema declares for a field ({@code [default = 3]}). It does not replace the null
 * of a field that is not set; an accessor offers it, and the JSON metadata has it.
 */
public final class DeclaredDefaults {

  private static final String SUFFIX = "OrDefault";

  private DeclaredDefaults() {}

  /**
   * The accessor of one default.
   *
   * @param field the field that declares it, which can be one of a flattened view
   * @param value what the accessor returns
   */
  private record Accessor(Field field, String name, RawExpr value) {}

  /**
   * One accessor per field and oneof member that declares a default and can be unset, those of
   * flattened views included.
   */
  static List<Method> accessors(Message m, TypeRef.Named recordRef) {
    return describe(m, recordRef).stream()
        .map(a -> {
          Method.Builder accessor =
              J.method(a.name())
                  .public_()
                  .javadoc(
                      J.doc(
                          "The value of @N0, or the default the schema declares for it when it"
                              + " is not set.",
                          a.field().javaName()))
                  .returns(unboxed(a.field()))
                  .body(J.ret("@E0", a.value()));
          if (a.field().deprecated()) {
            accessor.annotation(Annotation.DEPRECATED);
          }
          return accessor.build();
        })
        .toList();
  }

  private static List<Accessor> describe(Message m, TypeRef.Named recordRef) {
    Set<String> taken = DerivedNames.members(m);
    List<Accessor> out = new ArrayList<>();
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      RawExpr component = SealedSourceMapping.read(m, f.javaName());
      if (flattened != null) {
        for (Accessor a : describe(flattened.view(), flattened.view().type())) {
          RawExpr value = J.raw("@E0.@N1()", component, a.name());
          out.add(
              new Accessor(
                  a.field(),
                  DerivedNames.of(a.field(), SUFFIX, taken),
                  flattened.required()
                      ? value
                      : J.raw("@E0 != null ? @E1 : @E2", component, value, literal(a.field()))));
        }
      } else if (f.facts().declaredDefault() != null
          && RecordSourceMapping.isNullableComponent(f)) {
        out.add(
            new Accessor(
                f,
                DerivedNames.of(f, SUFFIX, taken),
                J.raw("@E0 != null ? @E0 : @E1", component, literal(f))));
      }
    }
    for (Oneof o : m.oneofs()) {
      for (Field f : o.members()) {
        if (f.facts().declaredDefault() != null) {
          RawExpr value =
              J.raw(
                  o.isIdentity(f)
                      ? "@E0 instanceof @T1 m$ ? m$ : @E2"
                      : "@E0 instanceof @T1 m$ ? m$.value() : @E2",
                  SealedSourceMapping.read(m, o.componentName()),
                  JacksonLeafSurface.caseRef(recordRef, o, f),
                  literal(f));
          out.add(new Accessor(f, DerivedNames.of(f, SUFFIX, taken), value));
        }
      }
    }
    return out;
  }

  /** The type of a value that is there. */
  private static TypeRef unboxed(Field f) {
    return switch (f.facts().declaredDefault()) {
      case Integer _ -> TypeRef.Primitive.INT;
      case Long _ -> TypeRef.Primitive.LONG;
      case Float _ -> TypeRef.Primitive.FLOAT;
      case Double _ -> TypeRef.Primitive.DOUBLE;
      case Boolean _ -> TypeRef.Primitive.BOOLEAN;
      case null, default -> f.type();
    };
  }

  /** The declared default as a Java expression of the field's type. */
  private static RawExpr literal(Field f) {
    return switch (Objects.requireNonNull(f.facts().declaredDefault())) {
      case Integer v -> J.raw("@L0", v);
      case Boolean v -> J.raw("@L0", v);
      case Long v -> J.raw(v + "L");
      case Float v when v.isNaN() -> J.raw("Float.NaN");
      case Float v when v.isInfinite() ->
          J.raw(v > 0 ? "Float.POSITIVE_INFINITY" : "Float.NEGATIVE_INFINITY");
      case Float v -> J.raw(v + "f");
      case Double v when v.isNaN() -> J.raw("Double.NaN");
      case Double v when v.isInfinite() ->
          J.raw(v > 0 ? "Double.POSITIVE_INFINITY" : "Double.NEGATIVE_INFINITY");
      case Double v -> J.raw(v.toString());
      case String v when CodecTraits.isFormatField(f) ->
          FormatConversions.formatParse(f, J.raw("@S0", v));
      case String v -> J.raw("@S0", v);
      case ByteString v -> J.raw("@T0.ofValues(" + elements(v) + ")", TypeRefs.BYTES);
      case FieldFacts.EnumConstant v -> J.raw("@T0.forNumber(@L1)", f.type(), v.number());
      default -> throw new IllegalStateException("not a default value: " + f.name());
    };
  }

  private static String elements(ByteString bytes) {
    StringJoiner elements = new StringJoiner(", ");
    for (byte b : bytes) {
      elements.add(String.valueOf(b));
    }
    return elements.toString();
  }

  /**
   * The declared default as the JSON of the field has it: a {@code Number}, a {@code Boolean}, or
   * the text of a string. Null when the field declares none.
   */
  public static @Nullable Object json(Field f) {
    return switch (f.facts().declaredDefault()) {
      case ByteString v -> Base64.getEncoder().encodeToString(v.toByteArray());
      case FieldFacts.EnumConstant v -> v.name();
      // Jackson writes these as text, because JSON has no number for them.
      case Float v when v.isNaN() || v.isInfinite() -> v.toString();
      case Double v when v.isNaN() || v.isInfinite() -> v.toString();
      case null -> null;
      case Object v -> v;
    };
  }
}
