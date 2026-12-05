package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.ArrayList;
import java.util.List;

/**
 * An {@code if (condition) { body }} statement with zero or more {@code else if} clauses ({@link
 * ElseIf}) and an optional terminal {@code else}. Every branch is always braced; an empty else
 * branch renders no {@code else} clause. The condition's types join the file's import resolution
 * when the condition is resolved against the {@link ResolutionContext}.
 *
 * <pre>{@code
 * J.ifThen("@N0 == null", "value")
 *     .body(J.ret())
 *     .elseIf(J.raw("@N0.isEmpty()", "value"), J.breakLoop())
 *     .else_(J.expr("@N0.clear()", "value"))
 *     .build();
 * }</pre>
 */
public record If(RawExpr condition, List<Element> body, List<ElseIf> elseIf, List<Element> elseBody)
    implements Element {

  public If {
    body = body == null ? List.of() : List.copyOf(body);
    elseIf = elseIf == null ? List.of() : List.copyOf(elseIf);
    elseBody = elseBody == null ? List.of() : List.copyOf(elseBody);
  }

  /** Entry point: seed a builder with a static guard expression. */
  public static Builder condition(String condition) {
    return new Builder(RawExpr.of(condition));
  }

  /** Entry point: seed a builder with a {@code @N}-templated guard expression. */
  public static Builder condition(String template, Object... args) {
    return new Builder(RawExpr.of(template, args));
  }

  /**
   * An accumulating, ergonomic {@link If} builder; the guard expression is supplied at
   * construction.
   */
  public static final class Builder {
    private final RawExpr condition;
    private List<Element> body = List.of();
    private final List<ElseIf> elseIf = new ArrayList<>();
    private List<Element> elseBody = new ArrayList<>();

    public Builder(RawExpr condition) {
      this.condition = condition;
    }

    /** Append one or more then-body elements; calls accumulate. */
    public Builder body(Element... s) {
      List<Element> next = new ArrayList<>(this.body);
      for (Element st : s) {
        next.add(st);
      }
      this.body = next;
      return this;
    }

    /** Append an existing sequence of then-body elements; calls accumulate. */
    public Builder body(List<Element> s) {
      List<Element> next = new ArrayList<>(this.body);
      if (s != null) {
        next.addAll(s);
      }
      this.body = next;
      return this;
    }

    /**
     * Primary {@code else-if} API: add a clause with a {@link RawExpr} guard and one or more body
     * elements. Use this for both static guards ({@code RawExpr.of("c")}) and {@code @N}-templated
     * guards ({@code RawExpr.of(template, args)}).
     *
     * @param guard the {@link RawExpr} guard expression
     * @param s the branch elements
     * @return the same builder
     */
    public Builder elseIf(RawExpr guard, Element... s) {
      this.elseIf.add(new ElseIf(guard, s == null ? List.of() : List.of(s)));
      return this;
    }

    /**
     * Convenience overload for a static (non-templated) guard.
     *
     * @param c the guard expression (no positional args)
     * @param s the branch elements
     * @return the same builder
     */
    public Builder elseIf(String c, Element... s) {
      return elseIf(RawExpr.of(c), s);
    }

    /**
     * Convenience overload for a static guard with an existing {@code List} of branch elements.
     *
     * @param c the guard expression (no positional args)
     * @param s the branch elements (or {@code null} for an empty clause)
     * @return the same builder
     */
    public Builder elseIf(String c, List<Element> s) {
      this.elseIf.add(new ElseIf(RawExpr.of(c), s == null ? List.of() : s));
      return this;
    }

    /** Append one or more terminal-else elements; calls accumulate. */
    public Builder else_(Element... s) {
      List<Element> next = new ArrayList<>(this.elseBody);
      for (Element st : s) {
        next.add(st);
      }
      this.elseBody = next;
      return this;
    }

    /** Append an existing sequence of terminal-else elements; calls accumulate. */
    public Builder else_(List<Element> s) {
      List<Element> next = new ArrayList<>(this.elseBody);
      if (s != null) {
        next.addAll(s);
      }
      this.elseBody = next;
      return this;
    }

    /** Construct the {@link If}. */
    public If build() {
      return new If(condition, body, elseIf, elseBody);
    }
  }
}
