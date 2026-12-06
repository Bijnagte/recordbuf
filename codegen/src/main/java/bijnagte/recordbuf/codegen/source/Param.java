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
  /** A parameter with no annotations. */
  static Param of(TypeRef type, String name) {
    return new Param(List.of(), type, name);
  }

  /** A parameter carrying the given annotations. */
  static Param of(TypeRef type, String name, Annotation... annotations) {
    return new Param(List.of(annotations), type, name);
  }
}
