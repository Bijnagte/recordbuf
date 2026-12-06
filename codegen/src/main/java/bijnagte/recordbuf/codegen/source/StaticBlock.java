package bijnagte.recordbuf.codegen.source;

import java.util.List;

/**
 * A {@code static { ... }} initializer block in a class, record or enum body.
 *
 * <pre>{@code
 * J.staticBlock(J.expr("@N0.put(1, ONE)", "BY_NUMBER"));
 * }</pre>
 *
 * @param body the block's statements
 */
public record StaticBlock(List<Element> body) {

  /** Copies the body. */
  public StaticBlock {
    body = List.copyOf(body);
  }

  static StaticBlock of(Element... body) {
    return new StaticBlock(List.of(body));
  }
}
