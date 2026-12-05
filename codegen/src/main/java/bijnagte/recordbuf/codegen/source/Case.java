package bijnagte.recordbuf.codegen.source;

import java.util.List;

/**
 * A {@code case p1, p2 -> body} arm of a {@link Switch}. The patterns are source text as written.
 * The body braces as {@link Switch} describes: empty renders {@code -> {}}, a single simple
 * statement renders unbraced, and anything else renders a braced block.
 *
 * <pre>{@code
 * J.caseArm("10", J.expr("@N0 = in.readInt32()", "id"));
 * }</pre>
 *
 * @param patterns the case labels
 * @param body the arm's statements
 */
public record Case(List<String> patterns, List<Element> body) {

  /** Copies the lists. */
  public Case {
    patterns = patterns == null ? List.of() : List.copyOf(patterns);
    body = body == null ? List.of() : List.copyOf(body);
  }

  /** Create a case arm with one pattern and one or more body elements. */
  public static Case of(String pattern, Element... body) {
    return new Case(List.of(pattern), body == null ? List.of() : List.of(body));
  }

  /** Create a case arm with several patterns and one or more body elements. */
  public static Case of(List<String> patterns, Element... body) {
    return new Case(
        patterns == null ? List.of() : patterns, body == null ? List.of() : List.of(body));
  }
}
