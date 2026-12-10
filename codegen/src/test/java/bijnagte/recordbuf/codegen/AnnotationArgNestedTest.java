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
 * Pins the {@link ArgValue.Nested} value on the {@link SourceRenderer}: a nested annotation renders
 * like a top-level one, and its type and the types of its arguments are imported through the file's
 * {@link TypeCollector}, or written fully qualified on a short-name collision.
 */
class AnnotationArgNestedTest {

  private static final String PKG = "bijnagte.recordbuf.fixture";

  private static String render(Annotation annotation) {
    RecordSpec rec =
        J.record(TypeRef.named("", "Doc"))
            .public_()
            .component(J.component(TypeRef.STRING, "a").annotation(annotation).build())
            .build();
    return SourceRenderer.render(J.javaFile(PKG, rec, Set.of()));
  }

  private static Annotation key(TypeRef outer, TypeRef inner) {
    return J.annotation(
        outer, J.arg("fields", J.annotationValue(J.annotation(inner, J.arg(null, "id")))));
  }

  @Test
  void nestedAnnotationRendersUnderItsNameAndImportsBothTypes() {
    String out = render(key(TypeRef.of("x.Key"), TypeRef.of("y.FieldSet")));

    assertTrue(out.contains("import x.Key;"), out);
    assertTrue(out.contains("import y.FieldSet;"), out);
    assertTrue(out.contains("@Key(fields=@FieldSet(\"id\"))"), out);
  }

  @Test
  void nestedAnnotationArgumentTypesAreImported() {
    Annotation inner =
        J.annotation(TypeRef.of("y.Using"), J.arg(null, J.classLit(TypeRef.of("z.Money"))));
    String out = render(J.annotation(TypeRef.of("x.Outer"), J.arg(null, J.annotationValue(inner))));

    assertTrue(out.contains("import z.Money;"), out);
    assertTrue(out.contains("@Outer(@Using(Money.class))"), out);
  }

  @Test
  void nestedAnnotationsInsideAnArrayRenderBraced() {
    Annotation a = J.annotation(TypeRef.of("y.Tag"), J.arg(null, "a"));
    Annotation b = J.annotation(TypeRef.of("y.Tag"));
    String out =
        render(
            J.annotation(
                TypeRef.of("x.Tags"),
                J.arg(null, J.arrayValue(J.annotationValue(a), J.annotationValue(b)))));

    assertTrue(out.contains("@Tags({@Tag(\"a\"), @Tag})"), out);
  }

  @Test
  void collidedNestedTypeIsWrittenFullyQualifiedAtBothSites() {
    String out = render(key(TypeRef.of("x.Label"), TypeRef.of("y.Label")));

    assertTrue(out.contains("@x.Label(fields=@y.Label(\"id\"))"), out);
    assertFalse(out.contains("import x.Label;"), out);
    assertFalse(out.contains("import y.Label;"), out);
  }
}
