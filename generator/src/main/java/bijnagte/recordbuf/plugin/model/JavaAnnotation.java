package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.JavaKeywords;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * One Java annotation a {@code .proto} adds to generated code through {@code
 * recordbuf.java_annotation}, {@code oneof_java_annotation}, {@code field_java_annotation} or
 * {@code carrier_java_annotation}. The option value is an annotation without the leading {@code @}:
 * a fully-qualified type name, optionally followed by an argument list.
 *
 * <p>The argument text is kept as written, split at the annotation types it names: a qualified
 * annotation type nested in the arguments (written with a leading {@code @}) outside a string or
 * character literal becomes a type placeholder, so the writer imports it. The loader checks the
 * value, so a writer receives only well-formed annotations.
 *
 * @param type the annotation type
 * @param argumentTemplate the text between the parentheses as a typed template ({@link
 *     bijnagte.recordbuf.codegen.source.RawExpr}): a literal at sign is written twice, and a nested
 *     annotation is a literal at sign followed by the type placeholder for its entry in {@link
 *     #argumentTypes}; empty when the annotation has no arguments
 * @param argumentTypes the nested annotation types of {@link #argumentTemplate}, in order of
 *     appearance
 */
public record JavaAnnotation(TypeRef type, String argumentTemplate, List<TypeRef> argumentTypes) {

  /** Takes an immutable copy of the argument types. */
  public JavaAnnotation {
    argumentTypes = List.copyOf(argumentTypes);
  }

  /** Whether the annotation is written with an argument list. */
  public boolean hasArguments() {
    return !argumentTemplate.isEmpty();
  }

  /**
   * Parses an option value.
   *
   * @param option the option's name, for the error message
   * @param element what the option is set on, such as {@code message "Pet"}, for the error message
   * @param value the option value
   * @return the annotation
   * @throws IllegalStateException naming the option, the element and the value when the value is
   *     not a qualified type name with an optional balanced argument list
   */
  static JavaAnnotation parse(String option, String element, String value) {
    try {
      return new Parser(value).parse();
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException(
          option
              + " on "
              + element
              + " has the invalid value \""
              + value
              + "\": "
              + e.getMessage()
              + "; write the annotation without the leading '@', as a fully-qualified type name"
              + " with an optional argument list");
    }
  }

  /** A single-use recursive reader over one option value. */
  private static final class Parser {
    private final String text;
    private int pos;

    Parser(String value) {
      this.text = value.strip();
    }

    JavaAnnotation parse() {
      if (text.isEmpty()) {
        throw new IllegalArgumentException("the value is empty");
      }
      if (text.charAt(0) == '@') {
        throw new IllegalArgumentException("the value starts with '@'");
      }
      rejectUnicodeEscapes();
      String name = readQualifiedName();
      if (name.indexOf('.') < 0) {
        throw new IllegalArgumentException("'" + name + "' is not a fully-qualified type name");
      }
      skipWhitespace();
      if (pos == text.length()) {
        return new JavaAnnotation(TypeRef.of(name), "", List.of());
      }
      if (text.charAt(pos) != '(') {
        throw new IllegalArgumentException(
            "expected '(' or the end after the type name at position " + pos);
      }
      Arguments arguments = readArguments();
      return new JavaAnnotation(TypeRef.of(name), arguments.template(), arguments.types());
    }

    /**
     * javac translates a unicode escape before it lexes, so one could write a closing parenthesis,
     * a semicolon, a comment opener or a quote that the checks below never see. A backslash starts
     * an escape when an even number of backslashes precede it and one or more {@code u} follow it
     * (JLS 3.3); none is allowed anywhere, string literals included.
     */
    private void rejectUnicodeEscapes() {
      int backslashRun = 0;
      for (int i = 0; i < text.length(); i++) {
        char c = text.charAt(i);
        if (c == 'u' && backslashRun % 2 == 1) {
          throw new IllegalArgumentException(
              "a unicode escape at position "
                  + (i - 1)
                  + ": unicode escapes are not supported in annotation values");
        }
        backslashRun = c == '\\' ? backslashRun + 1 : 0;
      }
    }

    /** A dotted chain of Java identifiers, none a reserved word. */
    private String readQualifiedName() {
      int start = pos;
      while (true) {
        int identifierStart = pos;
        if (pos >= text.length() || !Character.isJavaIdentifierStart(text.charAt(pos))) {
          throw new IllegalArgumentException("expected a type name at position " + pos);
        }
        pos++;
        while (pos < text.length() && Character.isJavaIdentifierPart(text.charAt(pos))) {
          pos++;
        }
        String segment = text.substring(identifierStart, pos);
        if (JavaKeywords.isReserved(segment)) {
          throw new IllegalArgumentException("'" + segment + "' is a reserved word");
        }
        if (pos + 1 < text.length()
            && text.charAt(pos) == '.'
            && Character.isJavaIdentifierStart(text.charAt(pos + 1))) {
          pos++;
        } else {
          return text.substring(start, pos);
        }
      }
    }

    private void skipWhitespace() {
      while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
        pos++;
      }
    }

    /**
     * Reads from the opening parenthesis to the one closing it, which must end the value. Brackets
     * must nest, string and character literals are copied whole, and no statement or comment syntax
     * is allowed outside them.
     */
    private Arguments readArguments() {
      Deque<Character> open = new ArrayDeque<>();
      StringBuilder template = new StringBuilder();
      List<TypeRef> types = new ArrayList<>();
      open.push(')');
      pos++; // the opening parenthesis
      while (pos < text.length()) {
        char c = text.charAt(pos);
        switch (c) {
          case '"', '\'' -> {
            if (c == '"' && text.startsWith("\"\"\"", pos)) {
              throw new IllegalArgumentException(
                  "text blocks are not supported in annotation values (one starts at position "
                      + pos
                      + ")");
            }
            copyLiteral(c, template);
          }
          case '\\' ->
              throw new IllegalArgumentException(
                  "a backslash outside a string or character literal at position " + pos);
          case '(' -> {
            open.push(')');
            template.append(c);
            pos++;
          }
          case '{' -> {
            open.push('}');
            template.append(c);
            pos++;
          }
          case ')', '}' -> {
            if (open.pop() != c) {
              throw new IllegalArgumentException("unbalanced '" + c + "' at position " + pos);
            }
            pos++;
            if (open.isEmpty()) {
              if (pos != text.length()) {
                throw new IllegalArgumentException(
                    "unexpected text after the closing parenthesis at position " + pos);
              }
              return new Arguments(template.toString().strip(), types);
            }
            template.append(c);
          }
          case '@' -> copyNestedAnnotation(template, types);
          case ';' -> throw new IllegalArgumentException("a ';' at position " + pos);
          case '/' -> {
            if (pos + 1 < text.length() && "/*".indexOf(text.charAt(pos + 1)) >= 0) {
              throw new IllegalArgumentException("a comment at position " + pos);
            }
            template.append(c);
            pos++;
          }
          default -> {
            template.append(c);
            pos++;
          }
        }
      }
      throw new IllegalArgumentException(
          "unbalanced parentheses: '" + open.peek() + "' is missing");
    }

    /** Copies a string or character literal, quotes included, escaping each {@code @}. */
    private void copyLiteral(char quote, StringBuilder template) {
      int start = pos;
      template.append(quote);
      pos++;
      while (pos < text.length()) {
        char c = text.charAt(pos);
        pos++;
        if (c == '@') {
          template.append("@@");
        } else {
          template.append(c);
        }
        if (c == '\\' && pos < text.length()) {
          template.append(text.charAt(pos) == '@' ? "@@" : String.valueOf(text.charAt(pos)));
          pos++;
        } else if (c == quote) {
          return;
        }
      }
      throw new IllegalArgumentException("unterminated literal at position " + start);
    }

    /**
     * Copies a nested annotation: a qualified name becomes a type placeholder so it is imported,
     * and an unqualified one stays as written.
     */
    private void copyNestedAnnotation(StringBuilder template, List<TypeRef> types) {
      pos++; // the '@'
      String name = readQualifiedName();
      if (name.indexOf('.') < 0) {
        template.append("@@").append(name);
        return;
      }
      template.append("@@@T").append(types.size());
      types.add(TypeRef.of(name));
    }

    private record Arguments(String template, List<TypeRef> types) {}
  }
}
