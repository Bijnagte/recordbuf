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

  /**
   * Escapes {@code text} for the inside of a Java string literal: backslash, double quote, and the
   * named {@code \n}, {@code \r} and {@code \t}; every other control character (below U+0020, and
   * U+007F) becomes a three-digit octal escape such as {@code \000}. Never a unicode escape: javac
   * expands those before it lexes, so an escaped line break would end the literal. Three digits
   * always, because a shorter octal escape followed by a digit reads as a different character.
   */
  public static String escape(String text) {
    StringBuilder out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (ch == '"') {
        out.append("\\\"");
      } else {
        appendEscaped(ch, out);
      }
    }
    return out.toString();
  }

  /**
   * Escapes {@code ch} for the inside of a Java char literal, with the rules of {@link
   * #escape(String)} except that the single quote is escaped instead of the double quote.
   *
   * <pre>{@code "'" + StringLiteral.escapeChar('\'') + "'"}</pre>
   */
  public static String escapeChar(char ch) {
    if (ch == '\'') {
      return "\\'";
    }
    StringBuilder out = new StringBuilder(4);
    appendEscaped(ch, out);
    return out.toString();
  }

  /** Appends {@code ch} with the escapes both literal kinds share; quotes are the caller's. */
  private static void appendEscaped(char ch, StringBuilder out) {
    switch (ch) {
      case '\\' -> out.append("\\\\");
      case '\n' -> out.append("\\n");
      case '\r' -> out.append("\\r");
      case '\t' -> out.append("\\t");
      default -> {
        if (ch < 0x20 || ch == 0x7f) {
          out.append('\\')
              .append((char) ('0' + (ch >> 6)))
              .append((char) ('0' + ((ch >> 3) & 7)))
              .append((char) ('0' + (ch & 7)));
        } else {
          out.append(ch);
        }
      }
    }
  }
}
