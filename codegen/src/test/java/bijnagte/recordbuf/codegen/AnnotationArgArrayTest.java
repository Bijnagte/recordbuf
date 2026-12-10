package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertThrows;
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
 * Pins the {@link ArgValue.Array} value on the {@link SourceRenderer}: an array renders braced
 * whatever its length (so {@code {}} when empty), the types its elements name are imported, and an
 * array is never an element of another array.
 */
class AnnotationArgArrayTest {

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
    return J.annotation(TypeRef.of("x.Tagged"), args);
  }

  @Test
  void arrayOfTwoStringsRendersBraced() {
    String out = render(on(J.arg("names", J.arrayValue(J.str("a"), J.str("b")))));

    assertTrue(out.contains("@Tagged(names={\"a\", \"b\"})"), out);
  }

  @Test
  void emptyNamedArrayRendersEmptyBraces() {
    String out = render(on(J.arg("names", J.arrayValue())));

    assertTrue(out.contains("@Tagged(names={})"), out);
  }

  @Test
  void emptyPositionalArrayRendersEmptyBraces() {
    String out = render(on(J.arg(null, J.arrayValue())));

    assertTrue(out.contains("@Tagged({})"), out);
  }

  @Test
  void oneValueArrayKeepsItsBraces() {
    String out = render(on(J.arg("names", J.arrayValue(J.str("a")))));

    assertTrue(out.contains("@Tagged(names={\"a\"})"), out);
  }

  @Test
  void arrayHoldingAnArrayIsRejected() {
    ArgValue.Array inner = J.arrayValue(J.str("a"));

    assertThrows(IllegalArgumentException.class, () -> J.arrayValue(inner));
  }

  @Test
  void arrayBesideOtherValuesOfOneArgumentIsRejected() {
    // Several values of one argument already render as an array initializer.
    ArgValue.Array inner = J.arrayValue(J.str("a"));

    assertThrows(IllegalArgumentException.class, () -> J.arg("names", J.str("b"), inner));
  }

  @Test
  void enumConstantAndClassLiteralInsideAnArrayAreImported() {
    String out =
        render(
            on(
                J.arg(
                    "kinds",
                    J.arrayValue(
                        J.constRef(TypeRef.of("y.Shape"), "STRING"),
                        J.classLit(TypeRef.of("z.Money"))))));

    assertTrue(out.contains("import y.Shape;"), out);
    assertTrue(out.contains("import z.Money;"), out);
    assertTrue(out.contains("@Tagged(kinds={Shape.STRING, Money.class})"), out);
  }
}
