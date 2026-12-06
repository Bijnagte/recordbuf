package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.Set;

/**
 * A Java string literal: renders {@code value} in double quotes with backslashes, quotes and line
 * breaks escaped. In a template, prefer an {@code @S} slot; use this node where a {@link
 * Formattable} is needed, such as an initializer or a {@link CommaList} element.
 *
 * <pre>{@code
 * J.field(TypeRef.STRING, "SERVICE_NAME").initializer(J.stringLiteral("pkg.Greeter")).build();
 * }</pre>
 *
 * @param value the unescaped text
 */
public record StringLiteral(String value) implements Formattable {

  /** The quoted, escaped literal. */
  @Override
  public String render(ResolutionContext ctx) {
    return '"' + escape(value) + '"';
  }

  /** A string literal references no types. */
  @Override
  public Set<TypeRef> referencedTypes() {
    return Set.of();
  }

  /** Escapes {@code text} for the inside of a Java string literal. */
  public static String escape(String text) {
    StringBuilder out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      switch (ch) {
        case '\\' -> out.append("\\\\");
        case '"' -> out.append("\\\"");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> out.append(ch);
      }
    }
    return out.toString();
  }
}
