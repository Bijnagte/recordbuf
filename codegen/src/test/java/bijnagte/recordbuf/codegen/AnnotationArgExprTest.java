package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.ArgValue;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the {@link ArgValue.Expr} value on the {@link SourceRenderer}: an expression renders through
 * its own template, and the types it names are imported through the file's {@link TypeCollector}
 * like the annotation's own type, or written fully qualified on a short-name collision.
 */
class AnnotationArgExprTest {

  private static final String PKG = "bijnagte.recordbuf.fixture";

  private static String render(Annotation... annotations) {
    var comp = J.component(TypeRef.STRING, "a");
    for (Annotation a : annotations) {
      comp.annotation(a);
    }
    RecordSpec rec = J.record(TypeRef.named("", "Doc")).public_().component(comp.build()).build();
    return SourceRenderer.render(J.javaFile(PKG, rec, Set.of()));
  }

  private static Annotation key(TypeRef outer, TypeRef inner) {
    // @@ is a literal at sign, so "@@@T0" is an at sign followed by the type.
    return J.annotation(outer, J.arg("fields", J.exprValue(J.unchecked("@@@T0(\"id\")", inner))));
  }

  @Test
  void exprValueRendersItsTemplateAndImportsItsTypes() {
    String out = render(key(TypeRef.of("x.Key"), TypeRef.of("y.FieldSet")));

    assertTrue(out.contains("import x.Key;"), out);
    assertTrue(out.contains("import y.FieldSet;"), out);
    assertTrue(out.contains("@Key(fields=@FieldSet(\"id\"))"), out);
  }

  @Test
  void exprValueMixesWithOtherValuesOfTheArgument() {
    String out =
        render(
            J.annotation(
                TypeRef.of("x.Many"),
                J.arg(null, J.str("a"), J.exprValue(J.unchecked("@@@T0", TypeRef.of("y.B"))))));

    assertTrue(out.contains("@Many({\"a\", @B})"), out);
  }

  @Test
  void collidedNestedTypeIsWrittenFullyQualifiedAtBothSites() {
    String out = render(key(TypeRef.of("x.Label"), TypeRef.of("y.Label")));

    assertTrue(out.contains("@x.Label(fields=@y.Label(\"id\"))"), out);
    assertFalse(out.contains("import x.Label;"), out);
    assertFalse(out.contains("import y.Label;"), out);
  }
}
