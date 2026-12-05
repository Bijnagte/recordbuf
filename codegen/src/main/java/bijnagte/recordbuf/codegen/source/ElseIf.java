package bijnagte.recordbuf.codegen.source;

import java.util.List;

/**
 * An {@code else if (condition) { body }} clause of an {@link If}, built by {@code
 * If.Builder.elseIf}.
 *
 * <pre>{@code
 * J.ifThen("@N0 == 0", "n").body(J.ret()).elseIf(J.raw("@N0 < 0", "n"), J.breakLoop()).build();
 * }</pre>
 *
 * @param condition the clause's condition
 * @param body the clause's statements
 */
public record ElseIf(RawExpr condition, List<Element> body) {

  /** Copies the body. */
  public ElseIf {
    body = body == null ? List.of() : List.copyOf(body);
  }
}
