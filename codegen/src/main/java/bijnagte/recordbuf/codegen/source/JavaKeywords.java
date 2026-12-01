package bijnagte.recordbuf.codegen.source;

import java.util.Set;

/**
 * The words a Java identifier may not be: the reserved keywords (JLS 3.9), the literals {@code
 * true}, {@code false} and {@code null}, and {@code _}. A mapping that derives an identifier from a
 * schema name passes it through {@link #safe(String)} so the rendered source compiles.
 *
 * <p>Contextual keywords ({@code var}, {@code yield}, {@code record}, {@code sealed}, {@code
 * permits}, ...) are not reserved: they are legal method and variable names, so they pass through.
 */
public final class JavaKeywords {

  private static final Set<String> RESERVED =
      Set.of(
          "_",
          "abstract",
          "assert",
          "boolean",
          "break",
          "byte",
          "case",
          "catch",
          "char",
          "class",
          "const",
          "continue",
          "default",
          "do",
          "double",
          "else",
          "enum",
          "extends",
          "false",
          "final",
          "finally",
          "float",
          "for",
          "goto",
          "if",
          "implements",
          "import",
          "instanceof",
          "int",
          "interface",
          "long",
          "native",
          "new",
          "null",
          "package",
          "private",
          "protected",
          "public",
          "return",
          "short",
          "static",
          "strictfp",
          "super",
          "switch",
          "synchronized",
          "this",
          "throw",
          "throws",
          "transient",
          "true",
          "try",
          "void",
          "volatile",
          "while");

  private JavaKeywords() {}

  /**
   * Whether {@code word} is a reserved keyword, a literal or {@code _}.
   *
   * @param word the candidate identifier
   * @return {@code true} when it cannot be used as an identifier
   */
  public static boolean isReserved(String word) {
    return RESERVED.contains(word);
  }

  /**
   * {@code word} with a trailing underscore when it is reserved, otherwise {@code word} unchanged.
   *
   * @param word the candidate identifier
   * @return a usable identifier
   */
  public static String safe(String word) {
    return isReserved(word) ? word + "_" : word;
  }
}
