package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.Locale;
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
   * U+007F) becomes a three-digit octal escape such as {@code \000}. Three digits always, because a
   * shorter octal escape followed by a digit reads as a different character.
   *
   * <p>A format character (Unicode category Cf, such as the bidirectional controls U+202A to U+202E
   * and U+2066 to U+2069 or the zero-width space) becomes a unicode escape (a backslash, {@code u}
   * and four hex digits), so it cannot reorder or hide the surrounding source in an editor. A
   * unicode escape is safe for these code points only: javac expands it before it lexes, and no
   * format character is a line terminator, a quote or a backslash, so the expanded character stays
   * inside the literal. A control character never gets one, since an expanded line break would end
   * the literal. The escape's backslash always follows an even run of backslashes, because every
   * backslash of the text is written doubled, so javac does read it as a unicode escape.
   */
  public static String escape(String text) {
    StringBuilder out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); ) {
      int codePoint = text.codePointAt(i);
      int end = i + Character.charCount(codePoint);
      if (Character.getType(codePoint) == Character.FORMAT) {
        for (int j = i; j < end; j++) {
          appendUnicodeEscape(text.charAt(j), out);
        }
      } else if (codePoint == '"') {
        out.append("\\\"");
      } else {
        for (int j = i; j < end; j++) {
          appendEscaped(text.charAt(j), out);
        }
      }
      i = end;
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

  /**
   * Appends {@code ch} with the escapes both literal kinds share; quotes are the caller's. A format
   * character in the basic plane becomes a unicode escape; {@link #escape(String)} explains why.
   */
  private static void appendEscaped(char ch, StringBuilder out) {
    if (Character.getType(ch) == Character.FORMAT) {
      appendUnicodeEscape(ch, out);
      return;
    }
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

  /** Appends {@code ch} as a unicode escape: a backslash, {@code u} and four hex digits. */
  private static void appendUnicodeEscape(char ch, StringBuilder out) {
    String hex = Integer.toHexString(ch).toUpperCase(Locale.ROOT);
    out.append("\\u").append("0".repeat(4 - hex.length())).append(hex);
  }
}
