package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A comma-separated list of expressions, rendered element by element and joined with {@code ", "};
 * each element's types join the file's import resolution. Pass it as one {@code @E} argument for a
 * variable-length argument list. Each element is a {@link Formattable}; pass a name as a {@code
 * J.raw("@N0", name)} expression.
 *
 * <pre>{@code
 * J.raw("@T0.of(@E1)", listType, J.commaList(J.stringLiteral("a"), J.raw("@N0", "b")));
 * }</pre>
 *
 * @param elements the elements, in order
 */
public record CommaList(List<Formattable> elements) implements Formattable {

  /** Copies the elements. */
  public CommaList {
    elements = List.copyOf(elements);
  }

  @Override
  public String render(ResolutionContext ctx) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < elements.size(); i++) {
      if (i > 0) {
        sb.append(", ");
      }
      sb.append(elements.get(i).render(ctx));
    }
    return sb.toString();
  }

  @Override
  public Set<TypeRef> referencedTypes() {
    Set<TypeRef> refs = new LinkedHashSet<>();
    for (Formattable element : elements) {
      refs.addAll(element.referencedTypes());
    }
    return refs;
  }
}
