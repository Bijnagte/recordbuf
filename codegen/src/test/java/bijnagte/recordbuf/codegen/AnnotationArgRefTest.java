package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.ArgValue;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.LocalVar;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the {@link ArgValue} rendering on the {@link SourceRenderer}: a string value renders quoted;
 * a type-reference value renders through the file's {@link TypeCollector} (imported as a short
 * name, or fully-qualified at every site on a short-name collision) plus the value's suffix -- the
 * mechanism the jackson custom (de)serializer pair rides on ({@code using =
 * JsonFieldMask.X.class}). Strings and refs may mix within one argument list.
 */
class AnnotationArgRefTest {

  private static final String PKG = "bijnagte.recordbuf.fixture";

  private static String render(RecordSpec rec) {
    JavaFile file = J.javaFile(PKG, rec, Set.of());
    return SourceRenderer.render(file);
  }

  private static Annotation jsonSerialize(String temporalFqn) {
    TypeRef t = TypeRef.of(temporalFqn);
    return new Annotation(
        TypeRef.of("tools.jackson.databind.annotation.JsonSerialize"),
        List.of(J.arg("using", J.classLit(t)), J.arg("contentUsing", J.classLit(t))));
  }

  @Test
  void refArgRendersImportedShortNameWithClassSuffix() {
    RecordSpec rec =
        J.record(TypeRef.named("", "Doc"))
            .public_()
            .component(
                J.component(TypeRef.of("java.time.Instant"), "ts")
                    .annotations(
                        List.of(
                            jsonSerialize("bijnagte.recordbuf.json.JsonFieldMask"),
                            Annotation.SUPPRESS_ALL))
                    .build())
            .build();

    String out = render(rec);
    assertTrue(
        out.contains("import bijnagte.recordbuf.json.JsonFieldMask;"),
        "the class-literal's type must be imported: " + out);
    assertTrue(out.contains("using=JsonFieldMask.class"), out);
    assertTrue(out.contains("contentUsing=JsonFieldMask.class"), out);
    // String-argument regression pin: still quoted, unaffected by the Ref form.
    assertTrue(out.contains("@SuppressWarnings(\"all\")"), out);
  }

  @Test
  void collidedShortNameRendersBothSitesFullyQualifiedAndImportsNeither() {
    RecordSpec rec =
        J.record(TypeRef.named("", "Doc"))
            .public_()
            .component(
                J.component(TypeRef.of("java.time.Instant"), "a")
                    .annotations(List.of(jsonSerialize("com.x.JsonFieldMask")))
                    .build())
            .component(
                J.component(TypeRef.of("java.time.Instant"), "b")
                    .annotations(List.of(jsonSerialize("com.y.JsonFieldMask")))
                    .build())
            .build();

    String out = render(rec);
    assertFalse(out.contains("import com.x.JsonFieldMask;"), out);
    assertFalse(out.contains("import com.y.JsonFieldMask;"), out);
    assertTrue(out.contains("using=com.x.JsonFieldMask.class"), out);
    assertTrue(out.contains("using=com.y.JsonFieldMask.class"), out);
  }

  @Test
  void stringArrayArgRendersQuotedAndBraced() {
    RecordSpec rec =
        J.record(TypeRef.named("", "Doc"))
            .public_()
            .annotations(List.of(J.suppressWarnings("all", "unused")))
            .build();
    String out = render(rec);
    assertTrue(out.contains("@SuppressWarnings({\"all\", \"unused\"})"), out);
  }

  @Test
  void localVariableAnnotationRendersItsArguments() {
    RecordSpec rec =
        J.record(TypeRef.named("", "Doc"))
            .public_()
            .method(
                J.method("m")
                    .body(
                        new LocalVar(
                            List.of(J.suppressWarnings("unchecked", "rawtypes")),
                            TypeRef.of("java.util.List"),
                            "xs",
                            J.raw("null")))
                    .build())
            .build();

    assertTrue(
        render(rec).contains("@SuppressWarnings({\"unchecked\", \"rawtypes\"}) List xs = null;"),
        render(rec));
  }

  @Test
  void binaryNameRefArgRendersNestedShortAndImportsOuter() {
    // The Class#getName() shape (as the JavaTimeTemporal arms use): the $-separated binary name
    // must
    // render as the nested source form, importing the outer class once.
    RecordSpec rec =
        J.record(TypeRef.named("", "Doc"))
            .public_()
            .component(
                J.component(TypeRef.of("java.time.Instant"), "ts")
                    .annotations(
                        List.of(
                            jsonSerialize(
                                "bijnagte.recordbuf.json.JavaTimeTemporal$InstantIsoSerializer"),
                            Annotation.SUPPRESS_ALL))
                    .build())
            .build();

    String out = render(rec);
    assertTrue(
        out.contains("import bijnagte.recordbuf.json.JavaTimeTemporal;"),
        "the nested type's outer class must be imported: " + out);
    assertTrue(
        out.contains("using=JavaTimeTemporal.InstantIsoSerializer.class"),
        "the use site must render the nested source form: " + out);
    assertTrue(out.contains("contentUsing=JavaTimeTemporal.InstantIsoSerializer.class"), out);
  }
}
