package bijnagte.recordbuf.codegen.source;

import java.util.List;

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
  public static Annotation of(TypeRef type, Arg... args) {
    return new Annotation(type, args == null ? List.of() : List.of(args));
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

  /**
   * {@code @SuppressWarnings(names...)}. Each name is a {@link Arg} with a blank positional name
   * and the list of strings as its values (rendered as a {@code {"a", "b"}} array literal).
   */
  public static Annotation suppressWarnings(String... names) {
    if (names.length == 0) {
      return new Annotation(TypeRef.of("java.lang.SuppressWarnings"), List.of());
    }
    return new Annotation(TypeRef.of("java.lang.SuppressWarnings"), List.of(Arg.of(null, names)));
  }

  /** {@code @SuppressWarnings("all")}. */
  public static final Annotation SUPPRESS_ALL =
      new Annotation(TypeRef.of("java.lang.SuppressWarnings"), List.of(Arg.of(null, "all")));
}
