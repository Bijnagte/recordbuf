package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.ArrayList;
import java.util.List;

/**
 * A {@code while (condition) { body }} loop. The body is always braced; an empty body renders
 * {@code while (c) {}}. The condition is resolved against the {@link ResolutionContext} at render
 * time and its types join the file's import resolution.
 *
 * <pre>{@code
 * J.whileLoop("!@N0.isAtEnd()", "in").body(J.expr("@N0.skip()", "in")).build();
 * }</pre>
 */
public record While(RawExpr condition, List<Element> body) implements Element {

  public While {
    body = body == null ? List.of() : List.copyOf(body);
  }

  /** Entry point: seed a builder with a static loop-condition expression. */
  public static Builder condition(String condition) {
    return new Builder(RawExpr.of(condition));
  }

  /** Entry point: seed a builder with a {@code @N}-templated loop-condition expression. */
  public static Builder condition(String template, Object... args) {
    return new Builder(RawExpr.of(template, args));
  }

  /**
   * An accumulating, ergonomic {@link While} builder; the loop condition is supplied at
   * construction.
   */
  public static final class Builder {
    private final RawExpr condition;
    private List<Element> body = List.of();

    public Builder(RawExpr condition) {
      this.condition = condition;
    }

    /** Append one or more body elements; calls accumulate. */
    public Builder body(Element... s) {
      List<Element> next = new ArrayList<>(this.body);
      for (Element st : s) {
        next.add(st);
      }
      this.body = next;
      return this;
    }

    /** Append an existing sequence of body elements; calls accumulate. */
    public Builder body(List<Element> s) {
      List<Element> next = new ArrayList<>(this.body);
      if (s != null) {
        next.addAll(s);
      }
      this.body = next;
      return this;
    }

    /** Construct the {@link While}. */
    public While build() {
      return new While(condition, body);
    }
  }
}
