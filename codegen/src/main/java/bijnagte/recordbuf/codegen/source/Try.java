package bijnagte.recordbuf.codegen.source;

import java.util.List;

/**
 * A {@code try { body } catch (CatchType name) { handler }} statement with one catch clause. The
 * catch type is imported through the file's type collector.
 *
 * <pre>{@code
 * J.tryCatch(List.of(J.expr("run()")), exceptionType, "e", List.of(J.throwing("@N0", "e")));
 * }</pre>
 *
 * @param body the guarded statements
 * @param catchType the caught exception type
 * @param name the exception variable's name
 * @param handler the catch clause's statements
 */
public record Try(List<Element> body, TypeRef catchType, String name, List<Element> handler)
    implements Element {

  /** Copies the statement lists. */
  public Try {
    body = body == null ? List.of() : List.copyOf(body);
    handler = handler == null ? List.of() : List.copyOf(handler);
  }

  /** A try statement catching {@code catchType} as {@code name}. */
  public static Try of(List<Element> body, TypeRef catchType, String name, List<Element> handler) {
    return new Try(body, catchType, name, handler);
  }
}
