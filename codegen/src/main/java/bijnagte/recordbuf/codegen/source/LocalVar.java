package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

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
public record LocalVar(
    List<Annotation> annotations, @Nullable TypeRef type, String name, @Nullable Formattable init)
    implements Element {

  /** Takes an immutable copy of the annotations. */
  public LocalVar {
    annotations = List.copyOf(annotations);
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
}
