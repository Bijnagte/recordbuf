package bijnagte.recordbuf.codegen.source;

import java.util.List;

/**
 * A {@code try { body } catch (CatchType name) { handler }} statement with one catch clause. The
 * catch type is a {@link TypeRef}, so the collect phase imports it like any other referral site.
 */
public record Try(List<Element> body, TypeRef catchType, String name, List<Element> handler)
    implements Element {

  public Try {
    body = body == null ? List.of() : List.copyOf(body);
    handler = handler == null ? List.of() : List.copyOf(handler);
  }

  /** A try statement catching {@code catchType} as {@code name}. */
  public static Try of(List<Element> body, TypeRef catchType, String name, List<Element> handler) {
    return new Try(body, catchType, name, handler);
  }
}
