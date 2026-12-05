package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;

/**
 * A local variable declaration: {@code [annotations] Type name [= init];}. A {@code null} {@code
 * type} declares the local with {@code var}; the type, when present, is imported through the file's
 * type collector. A {@code null} {@code init} declares the local without assigning it. As the only
 * statement of a switch arm, a declaration renders in a braced block.
 *
 * <pre>{@code
 * J.local(TypeRef.Primitive.INT, "size", "@N0.size()", "values");
 * J.var("out", "@T0.newInstance(buf)", codedOutputStream);
 * J.local(collectorType, "violations", "null").annotation(Annotation.NULLABLE);
 * }</pre>
 *
 * @param annotations the annotations, rendered on the declaration's line
 * @param type the declared type, or {@code null} for {@code var}
 * @param name the local's name
 * @param init the initializer, or {@code null} for none
 */
public record LocalVar(List<Annotation> annotations, TypeRef type, String name, Formattable init)
    implements Element {

  /** Seed the annotation list when absent; other fields unchanged. */
  public LocalVar {
    annotations = annotations == null ? List.of() : List.copyOf(annotations);
  }

  /**
   * This declaration with one more annotation.
   *
   * @param annotation the annotation to append
   * @return a new declaration
   */
  public LocalVar annotation(Annotation annotation) {
    List<Annotation> next = new ArrayList<>(annotations);
    next.add(annotation);
    return new LocalVar(next, type, name, init);
  }

  /**
   * Start a {@link LocalVar} builder with the type and name set.
   *
   * @param type the resolved type reference
   * @param name the local variable name
   * @return a new builder
   */
  public static Builder builder(TypeRef type, String name) {
    return new Builder(type, name);
  }

  /**
   * An accumulating, ergonomic {@link LocalVar} builder.
   *
   * <p>Usage:
   *
   * <pre>{@code
   * // With initializer:
   * LocalVar.builder(TypeRef.of("java.util.HashMap"), "_m").assigned(
   *     "new @0<>()", TypeRef.of("java.util.HashMap"));
   *
   * // Without initializer:
   * LocalVar.builder(TypeRef.int_(), "count").unassigned();
   *
   * // With a @Nullable annotation:
   * LocalVar.builder(TypeRef.of("com.example.Foo"), "f")
   *     .annotation(Annotation.NULLABLE)
   *     .assigned("switch (s) { ... }");
   * }</pre>
   */
  public static final class Builder {
    private final TypeRef type;
    private final String name;
    private final List<Annotation> annotations = new ArrayList<>();

    /**
     * @param type the resolved type reference
     * @param name the local variable name
     */
    Builder(TypeRef type, String name) {
      this.type = type;
      this.name = name;
    }

    /** Append one annotation. */
    public Builder annotation(Annotation a) {
      this.annotations.add(a);
      return this;
    }

    /**
     * Build with no initializer — renders as {@code <type> <name>;} (an unassigned declaration).
     */
    public LocalVar unassigned() {
      return new LocalVar(annotations, type, name, null);
    }

    /**
     * Build with an {@code @N}-templated initializer expression (an assigned declaration).
     *
     * @param initTemplate the template string with {@code @N} positional placeholders
     * @param initArgs the positional args — each a {@link Formattable} or a bare {@link String}
     * @return a {@link LocalVar} with the initializer set
     * @throws IllegalArgumentException if the template contains out-of-bounds {@code @N}
     */
    public LocalVar assigned(String initTemplate, Object... initArgs) {
      return new LocalVar(annotations, type, name, RawExpr.of(initTemplate, initArgs));
    }

    /**
     * Build with a pre-built {@link Formattable} initializer (an assigned declaration). Use this
     * when the initializer is a composite node (e.g. a {@link SwitchExpr}) rather than a
     * {@code @N}-templated string.
     *
     * @param init the initializer expression
     * @return a {@link LocalVar} with the initializer set
     */
    public LocalVar assigned(Formattable init) {
      return new LocalVar(annotations, type, name, init);
    }
  }
}
