package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import bijnagte.recordbuf.codegen.SourceRenderer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A lambda expression, usable as an argument of a {@link RawExpr} or as an initializer. It has
 * either an expression body ({@code env -> read}) or a block body of {@link Element}s ({@code env
 * -> { T value = read; return value; }}); the renderer owns the braces and statement layout of the
 * block, as it does for every other element list.
 *
 * <p>Like {@link SwitchExpr}, a block lambda renders over several lines, so the result belongs
 * inside a source that a formatter lays out.
 *
 * @param params the parameter names; one renders bare ({@code x -> ...}), none or several in
 *     parentheses
 * @param expression the expression body, or {@code null} for a block lambda
 * @param body the block body, empty for an expression lambda
 */
public record Lambda(List<String> params, Formattable expression, List<Element> body)
    implements Formattable {

  /** Copies the lists and rejects a lambda with both an expression and a block body. */
  public Lambda {
    params = List.copyOf(params);
    body = body == null ? List.of() : List.copyOf(body);
    if (expression != null && !body.isEmpty()) {
      throw new IllegalArgumentException("a lambda has an expression body or a block body");
    }
  }

  /** A lambda with one parameter and an expression body. */
  public static Lambda expr(String param, Formattable expression) {
    return new Lambda(List.of(param), expression, List.of());
  }

  /** A lambda with the given parameters and an expression body. */
  public static Lambda expr(List<String> params, Formattable expression) {
    return new Lambda(params, expression, List.of());
  }

  /** A lambda with one parameter and a block body. */
  public static Lambda block(String param, Element... body) {
    return new Lambda(List.of(param), null, List.of(body));
  }

  /** A lambda with the given parameters and a block body. */
  public static Lambda block(List<String> params, List<Element> body) {
    return new Lambda(params, null, body);
  }

  @Override
  public Set<TypeRef> referencedTypes() {
    Set<TypeRef> refs = new LinkedHashSet<>();
    if (expression != null) {
      refs.addAll(expression.referencedTypes());
    }
    refs.addAll(SourceRenderer.referencedTypes(body));
    return refs;
  }

  @Override
  public String render(ResolutionContext ctx) {
    StringBuilder sb = new StringBuilder();
    if (params.size() == 1) {
      sb.append(params.get(0));
    } else {
      sb.append('(').append(String.join(", ", params)).append(')');
    }
    sb.append(" -> ");
    if (expression != null) {
      return sb.append(expression.render(ctx)).toString();
    }
    return sb.append("{\n").append(SourceRenderer.renderBlock(body, ctx)).append('}').toString();
  }
}
