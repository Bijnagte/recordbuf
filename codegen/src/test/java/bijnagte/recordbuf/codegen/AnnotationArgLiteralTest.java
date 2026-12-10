package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Arg;
import bijnagte.recordbuf.codegen.source.ArgValue;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the {@link ArgValue.Lit} verbatim literal and the {@link ArgValue.Str} escaping on the
 * {@link SourceRenderer}: a literal renders as given (unquoted), a string literal escapes
 * backslashes, quotes and line breaks, and several values of one argument render as an array
 * initializer.
 */
class AnnotationArgLiteralTest {

  private static final String PKG = "bijnagte.recordbuf.fixture";

  private static String render(Annotation annotation) {
    RecordSpec rec =
        J.record(TypeRef.named("", "Doc"))
            .public_()
            .component(J.component(TypeRef.STRING, "a").annotation(annotation).build())
            .build();
    return SourceRenderer.render(J.javaFile(PKG, rec, Set.of()));
  }

  private static Annotation on(Arg... args) {
    return J.annotation(TypeRef.of("x.Bounded"), args);
  }

  @Test
  void literalRendersUnquotedUnderItsName() {
    String out = render(on(J.arg("min", J.lit("1")), J.arg("max", J.lit("32"))));

    assertTrue(out.contains("min=1"), out);
    assertTrue(out.contains("max=32"), out);
  }

  @Test
  void positionalLongLiteralKeepsItsSuffix() {
    String out = render(on(J.arg(null, J.lit("10000000000L"))));

    assertTrue(out.contains("@Bounded(10000000000L)"), out);
  }

  @Test
  void severalLiteralsRenderAsAnArrayInitializer() {
    String out = render(on(J.arg("values", J.lit("1"), J.lit("2"))));

    assertTrue(out.contains("values={1, 2}"), out);
  }

  @Test
  void stringLiteralEscapesBackslashQuoteAndLineBreak() {
    String out = render(on(J.arg("regexp", "^\\d+\"x\"\n$")));

    assertTrue(out.contains("regexp=\"^\\\\d+\\\"x\\\"\\n$\""), out);
  }

  @Test
  void valueArgumentAloneRendersPositionally() {
    String out = render(on(J.arg("value", J.lit("3"))));

    assertTrue(out.contains("@Bounded(3)"), out);
  }

  @Test
  void valueArgumentBesideAnotherRendersByName() {
    String out = render(on(J.arg("value", J.lit("3")), J.arg("max", J.lit("32"))));

    assertTrue(out.contains("@Bounded(value=3, max=32)"), out);
  }

  @Test
  void stringLiteralEscapesControlCharactersWithoutUnicodeEscapes() {
    String out = render(on(J.arg("text", "a\tb\0c\007d")));

    assertTrue(out.contains("text=\"a\\tb\\000c\\007d\""), out);
    assertFalse(out.contains("\\u"), out);
  }

  @Test
  void backslashFollowedByUIsNotAUnicodeEscape() {
    String out = render(on(J.arg("text", "\\u0041")));

    assertTrue(out.contains("text=\"\\\\u0041\""), out);
  }
}
