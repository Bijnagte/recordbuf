package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A comma-separated list of expressions, rendered element by element and joined with {@code ", "};
 * each element's types join the file's import resolution. Pass it as one {@code @E} argument for a
 * variable-length argument list. A {@link String} element renders verbatim; {@link J#commaList}
 * accepts only {@link Formattable} elements.
 *
 * <pre>{@code
 * J.raw("@T0.of(@E1)", listType, J.commaList(J.stringLiteral("a"), J.raw("@N0", "b")));
 * }</pre>
 *
 * @param elements the elements, in order
 */
public record CommaList(List<Object> elements) implements Formattable {

  /** Create a {@code CommaList} from varargs. */
  public static CommaList of(Object... elements) {
    return new CommaList(List.of(elements));
  }

  /** Create a {@code CommaList} from a list. */
  public static CommaList of(List<?> elements) {
    return new CommaList(List.copyOf(elements));
  }

  @Override
  public String render(ResolutionContext ctx) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < elements().size(); i++) {
      if (i > 0) {
        sb.append(", ");
      }
      sb.append(renderArg(elements().get(i), ctx));
    }
    return sb.toString();
  }

  @Override
  public Set<TypeRef> referencedTypes() {
    Set<TypeRef> refs = new LinkedHashSet<>();
    for (Object element : elements()) {
      if (element instanceof Formattable f) {
        refs.addAll(f.referencedTypes());
      }
    }
    return refs;
  }

  // Mirrors RawExpr#renderArg's positional dispatch: TypeRef / RawExpr / Formattable are resolved
  // against ctx; a bare String renders verbatim (no import needed).
  private static String renderArg(Object arg, ResolutionContext ctx) {
    if (arg instanceof TypeRef tr) {
      return tr.render(ctx);
    }
    if (arg instanceof RawExpr r) {
      return r.render(ctx);
    }
    if (arg instanceof Formattable f) {
      return f.render(ctx);
    }
    return String.valueOf(arg);
  }
}
