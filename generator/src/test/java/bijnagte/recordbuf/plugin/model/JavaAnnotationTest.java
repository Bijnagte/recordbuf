package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Parsing the value of a {@code *java_annotation} option: a qualified type name with an optional
 * argument list, whose nested annotation types are split out so the writer can import them.
 */
class JavaAnnotationTest {

  private static final String OPTION = "recordbuf.java_annotation";
  private static final String ELEMENT = "message \"Pet\"";

  private static JavaAnnotation parse(String value) {
    return JavaAnnotation.parse(OPTION, ELEMENT, value);
  }

  private static String errorOf(String value) {
    return String.valueOf(
        assertThrows(IllegalStateException.class, () -> parse(value)).getMessage());
  }

  @Test
  void qualifiedNameAloneIsAnAnnotationWithoutArguments() {
    JavaAnnotation a = parse("org.eclipse.microprofile.graphql.Ignore");

    assertEquals(TypeRef.of("org.eclipse.microprofile.graphql.Ignore"), a.type());
    assertFalse(a.hasArguments());
    assertEquals(List.of(), a.argumentTypes());
  }

  @Test
  void surroundingWhitespaceAndEmptyParenthesesAreIgnored() {
    assertFalse(parse("  a.b.C  ").hasArguments());
    assertFalse(parse("a.b.C()").hasArguments());
    assertFalse(parse("a.b.C ( )").hasArguments());
  }

  @Test
  void argumentTextIsKeptAsWritten() {
    JavaAnnotation a = parse("a.b.C(name = \"x\", count = 3, flags = {1, 2})");

    assertEquals("name = \"x\", count = 3, flags = {1, 2}", a.argumentTemplate());
    assertEquals(List.of(), a.argumentTypes());
  }

  @Test
  void nestedAnnotationTypeBecomesATypePlaceholder() {
    JavaAnnotation a =
        parse(
            "io.smallrye.graphql.api.federation.Key(fields = @io.smallrye.graphql.api.federation.FieldSet(\"id\"))");

    assertEquals("fields = @@@T0(\"id\")", a.argumentTemplate());
    assertEquals(
        List.of(TypeRef.of("io.smallrye.graphql.api.federation.FieldSet")), a.argumentTypes());
  }

  @Test
  void severalNestedAnnotationsKeepTheirOrder() {
    JavaAnnotation a = parse("a.b.C({@x.Y(1), @z.W(@x.Y(2))})");

    assertEquals("{@@@T0(1), @@@T1(@@@T2(2))}", a.argumentTemplate());
    assertEquals(
        List.of(TypeRef.of("x.Y"), TypeRef.of("z.W"), TypeRef.of("x.Y")), a.argumentTypes());
  }

  @Test
  void atSignInAStringOrCharacterLiteralIsLiteralText() {
    JavaAnnotation a = parse("a.b.C(\"me@example.com\", '@', \"quote \\\" @x.Y\")");

    assertEquals("\"me@@example.com\", '@@', \"quote \\\" @@x.Y\"", a.argumentTemplate());
    assertEquals(List.of(), a.argumentTypes());
  }

  @Test
  void parenthesesInsideALiteralDoNotCountAsBrackets() {
    JavaAnnotation a = parse("a.b.C(\")\", \"(\", '(', \"{\")");

    assertEquals("\")\", \"(\", '(', \"{\"", a.argumentTemplate());
  }

  @Test
  void unqualifiedNestedAnnotationStaysAsWritten() {
    JavaAnnotation a = parse("a.b.C(@Deprecated)");

    assertEquals("@@Deprecated", a.argumentTemplate());
    assertEquals(List.of(), a.argumentTypes());
  }

  @Test
  void nestedParenthesesAndBracesBalance() {
    JavaAnnotation a = parse("a.b.C(x = {(1)}, y = @d.E(z = {}))");

    assertEquals("x = {(1)}, y = @@@T0(z = {})", a.argumentTemplate());
  }

  @Test
  void invalidValuesFailNamingTheOptionTheElementAndTheValue() {
    for (String value :
        List.of(
            "",
            "   ",
            "@a.b.C",
            "C",
            "a.b.",
            "a..b.C",
            "a.b.C(",
            "a.b.C(x",
            "a.b.C)",
            "a.b.C(x))",
            "a.b.C(x) y",
            "a.b.C y",
            "a.b.C(x = {1)",
            "a.b.C(x = (1})",
            "a.b.C(\"open)",
            "a.b.C('x)",
            "a.b.C(x; y)",
            "a.b.C(x // y\n)",
            "a.b.C(x /* y */)",
            "a.b.C(@)",
            "a.b.C(@ x.Y)",
            "a.b.class",
            "1a.b.C")) {
      String message = errorOf(value);

      assertTrue(message.contains(OPTION), value + ": " + message);
      assertTrue(message.contains(ELEMENT), value + ": " + message);
      assertTrue(message.contains("\"" + value + "\""), value + ": " + message);
    }
  }

  @Test
  void errorGivesTheReason() {
    assertTrue(errorOf("C").contains("is not a fully-qualified type name"));
    assertTrue(errorOf("@a.b.C").contains("starts with '@'"));
    assertTrue(errorOf("a.b.C(x").contains("unbalanced parentheses"));
    assertTrue(errorOf("a.b.C(x))").contains("unexpected text after the closing parenthesis"));
    assertTrue(errorOf("a.b.C(\"x)").contains("unterminated literal"));
    assertTrue(errorOf("a.b.class").contains("reserved word"));
    assertTrue(errorOf("a.b.C(x = {1)").contains("unbalanced ')'"));
  }

  @Test
  void unicodeEscapesAreRejectedAnywhereInTheValue() {
    // javac translates unicode escapes before it lexes, so each of these would otherwise be a ')',
    // a ';',
    // a comment opener or a quote the checks never saw.
    for (String value :
        List.of(
            "a.b.C(x\\u0029; y(\"\")",
            "a.b.C(x \\u003b y)",
            "a.b.C(x \\u002f\\u002f y\n)",
            "a.b.C(x \\u002f\\u002a y)",
            "a.b.C(\"\\u0022 + y(\")",
            "a.b.C(\"x\\u0022)",
            "a.b.C('\\u0027')",
            "a.b.C(\"\\\\\\u0022\")",
            "a.b.C(\"\\uuuu0022\")",
            "a.b.C(x\\uu0029)")) {
      assertTrue(errorOf(value).contains("unicode escapes are not supported"), value);
    }
  }

  @Test
  void evenBackslashRunBeforeAUIsNotAUnicodeEscape() {
    JavaAnnotation a = parse("a.b.C(\"\\\\u0022\")");

    assertEquals("\"\\\\u0022\"", a.argumentTemplate());
  }

  @Test
  void backslashOutsideALiteralIsRejected() {
    assertTrue(errorOf("a.b.C(x\\n)").contains("backslash outside a string or character literal"));
    assertTrue(errorOf("a.b.C(\\)").contains("backslash outside a string or character literal"));
  }

  @Test
  void escapesInsideALiteralStayLiteral() {
    JavaAnnotation a = parse("a.b.C(\"a\\\"b\\\\\", '\\'', \"\\n\")");

    assertEquals("\"a\\\"b\\\\\", '\\'', \"\\n\"", a.argumentTemplate());
  }

  @Test
  void textBlocksAreRejected() {
    for (String value :
        List.of("a.b.C(\"\"\"\nx\"\"\")", "a.b.C(\"\"\"\n\"\"\", y = \"\"\"\n) + (\"\"\")")) {
      assertTrue(
          errorOf(value).contains("text blocks are not supported in annotation values"), value);
    }
  }

  @Test
  void adjacentEmptyAndNonEmptyStringsAreNotATextBlock() {
    JavaAnnotation a = parse("a.b.C(\"a\", \"\", \"\")");

    assertEquals("\"a\", \"\", \"\"", a.argumentTemplate());
  }
}
