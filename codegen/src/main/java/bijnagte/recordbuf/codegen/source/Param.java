package bijnagte.recordbuf.codegen.source;

import java.util.List;

/**
 * A method or constructor parameter: {@code [annotations] Type name}. The type is imported through
 * the file's type collector.
 *
 * <pre>{@code
 * J.param(messageType, "value", Annotation.NULLABLE);
 * }</pre>
 *
 * @param annotations the annotations, rendered before the type
 * @param type the parameter type
 * @param name the parameter name
 */
public record Param(List<Annotation> annotations, TypeRef type, String name) {
  /** Treats a {@code null} annotation list as empty. */
  public Param {
    annotations = annotations == null ? List.of() : annotations;
  }

  /** A parameter with no annotations. */
  public static Param of(TypeRef type, String name) {
    return new Param(null, type, name);
  }

  /** A parameter carrying the given annotations. */
  public static Param of(TypeRef type, String name, Annotation... annotations) {
    return new Param(annotations == null ? null : List.of(annotations), type, name);
  }
}
