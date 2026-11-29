package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Arg;
import bijnagte.recordbuf.codegen.source.ArgValue;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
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
        RecordSpec.named("Doc")
            .public_()
            .component(Component.type(TypeRef.STRING, "a").annotation(annotation).build())
            .build();
    return SourceRenderer.render(new JavaFile(PKG, Javadoc.empty(), rec, new TypeCollector(PKG)));
  }

  private static Annotation on(Arg... args) {
    return Annotation.of(TypeRef.of("x.Bounded"), args);
  }

  @Test
  void literalRendersUnquotedUnderItsName() {
    String out = render(on(Arg.of("min", ArgValue.lit("1")), Arg.of("max", ArgValue.lit("32"))));

    assertTrue(out.contains("min=1"), out);
    assertTrue(out.contains("max=32"), out);
  }

  @Test
  void positionalLongLiteralKeepsItsSuffix() {
    String out = render(on(Arg.of(null, ArgValue.lit("10000000000L"))));

    assertTrue(out.contains("@Bounded(10000000000L)"), out);
  }

  @Test
  void severalLiteralsRenderAsAnArrayInitializer() {
    String out = render(on(Arg.of("values", ArgValue.lit("1"), ArgValue.lit("2"))));

    assertTrue(out.contains("values={1, 2}"), out);
  }

  @Test
  void stringLiteralEscapesBackslashQuoteAndLineBreak() {
    String out = render(on(Arg.of("regexp", "^\\d+\"x\"\n$")));

    assertTrue(out.contains("regexp=\"^\\\\d+\\\"x\\\"\\n$\""), out);
  }
}
