package bijnagte.recordbuf.codegen.source;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * An annotation: {@code @Type} or {@code @Type(args)}. The type is imported through the file's type
 * collector; the arguments are positional or named {@link Arg}s. The constants cover the common
 * markers.
 *
 * <pre>{@code
 * J.annotation(jsonSerializeType, J.arg("using", J.classLit(serializerType)));
 * }</pre>
 *
 * @param type the annotation type
 * @param args the arguments, in order
 */
public record Annotation(TypeRef type, List<Arg> args) {

  /** An annotation of {@code type} with the given arguments. */
  static Annotation of(TypeRef type, Arg... args) {
    return new Annotation(type, args == null ? List.of() : List.of(args));
  }

  /** {@code first} followed by {@code rest}, for {@link Type#annotated}. */
  static List<Annotation> prepend(Annotation first, List<Annotation> rest) {
    return Stream.concat(Stream.of(first), rest.stream()).toList();
  }

  /** {@code @Nullable} (JSpecify present, no args). */
  public static final Annotation NULLABLE =
      new Annotation(TypeRef.of("org.jspecify.annotations.Nullable"), List.of());

  /** {@code @Deprecated}. */
  public static final Annotation DEPRECATED =
      new Annotation(TypeRef.of("java.lang.Deprecated"), List.of());

  /** {@code @Override}. */
  public static final Annotation OVERRIDE =
      new Annotation(TypeRef.of("java.lang.Override"), List.of());

  /** {@code @SuppressWarnings("all")}. */
  public static final Annotation SUPPRESS_ALL =
      new Annotation(TypeRef.of("java.lang.SuppressWarnings"), List.of(Arg.of(null, "all")));

  /**
   * Renders {@code @Name(args)} on one line; GJF owns the final layout.
   *
   * @param types resolves a type reference to the name written at this site
   * @param expressions renders a sub-expression value at this site
   */
  public String render(Function<TypeRef, String> types, Function<Formattable, String> expressions) {
    StringBuilder out = new StringBuilder("@").append(types.apply(type));
    if (!args.isEmpty()) {
      out.append('(');
      for (int i = 0; i < args.size(); i++) {
        if (i > 0) {
          out.append(", ");
        }
        renderArg(args.get(i), args.size() == 1, types, expressions, out);
      }
      out.append(')');
    }
    return out.toString();
  }

  /**
   * One argument: the value(s), positionally (no {@code name =}) when the name is null/blank, or
   * "value" on the annotation's only argument ({@code @A("x", b = 1)} is not Java), else {@code
   * name = value}. A single value renders bare; several as a {@code {...}} array literal.
   */
  private static void renderArg(
      Arg arg,
      boolean onlyArg,
      Function<TypeRef, String> types,
      Function<Formattable, String> expressions,
      StringBuilder out) {
    String name = arg.name();
    boolean positional = name == null || name.isBlank() || (onlyArg && "value".equals(name));
    if (!positional && !arg.values().isEmpty()) {
      out.append(name).append('=');
    }
    if (arg.values().size() > 1) {
      renderArray(arg.values(), types, expressions, out);
    } else {
      arg.values().forEach(v -> renderValue(v, types, expressions, out));
    }
  }

  private static void renderArray(
      List<ArgValue> values,
      Function<TypeRef, String> types,
      Function<Formattable, String> expressions,
      StringBuilder out) {
    out.append('{');
    for (int i = 0; i < values.size(); i++) {
      if (i > 0) {
        out.append(", ");
      }
      renderValue(values.get(i), types, expressions, out);
    }
    out.append('}');
  }

  /**
   * One value. A {@link ArgValue.Str} renders quoted; a {@link ArgValue.Ref} as its resolved type
   * name plus the value's suffix (unquoted: a class literal is not a string literal); an {@link
   * ArgValue.Array} braced whatever its length; a {@link ArgValue.Nested} annotation like a
   * top-level one.
   */
  private static void renderValue(
      ArgValue value,
      Function<TypeRef, String> types,
      Function<Formattable, String> expressions,
      StringBuilder out) {
    switch (value) {
      case ArgValue.Str s -> out.append('"').append(StringLiteral.escape(s.text())).append('"');
      case ArgValue.Lit l -> out.append(l.text());
      case ArgValue.Ref r -> out.append(types.apply(r.ref())).append(r.suffix());
      case ArgValue.Expr e -> out.append(expressions.apply(e.expr()));
      case ArgValue.Array a -> renderArray(a.values(), types, expressions, out);
      case ArgValue.Nested n -> out.append(n.annotation().render(types, expressions));
    }
  }
}
