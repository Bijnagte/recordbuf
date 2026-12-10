package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A type the file declares hides every other type with its simple name inside the file, and a
 * single-type import of a {@code java.lang} simple name hides that {@code java.lang} type. The
 * {@link TypeCollector} therefore writes such an out-of-file type fully qualified and does not
 * import it, while the file's own types keep their short form.
 */
class DeclaredTypeShadowingTest {

  private static final String PKG = "p";
  private static final TypeRef.Named PET = TypeRef.named(PKG, "Pet");

  /**
   * {@code p.Pet} with nested {@code Tag}, {@code Kind}, {@code Builder} and {@code Inner.Shape}; a
   * component of its own nested type {@code Tag} carries {@code annotation}.
   */
  private static String renderPet(Annotation annotation) {
    TypeRef.Named inner = PET.sub("Inner");
    RecordSpec pet =
        J.record(PET)
            .public_()
            .component(J.component(PET.sub("Tag"), "tag").annotation(annotation).build())
            .component(J.component(TypeRef.STRING, "name").build())
            .nested(
                J.record(PET.sub("Tag")).public_().build(),
                J.interfaceType(PET.sub("Kind")).public_().build(),
                J.classType(PET.sub("Builder")).public_().static_().build(),
                J.record(inner).public_().nested(J.enumType(inner.sub("Shape")).build()).build())
            .build();
    return flat(SourceRenderer.render(J.javaFile(PKG, pet, Set.of())));
  }

  /** {@code source} with each whitespace run as one space. */
  private static String flat(String source) {
    return source.replaceAll("\\s+", " ");
  }

  @Test
  void annotationNamedLikeANestedRecordIsFullyQualifiedAndTheNestedTypeStaysShort() {
    String out = renderPet(J.annotation(TypeRef.of("com.example.Tag")));

    assertTrue(out.contains("@com.example.Tag Tag tag"), out);
    assertFalse(out.contains("import com.example.Tag;"), out);
  }

  @Test
  void classLiteralNamedLikeANestedInterfaceIsFullyQualified() {
    String out =
        renderPet(
            J.annotation(
                TypeRef.of("com.example.Using"),
                J.arg(null, J.classLit(TypeRef.of("com.example.Kind")))));

    assertTrue(out.contains("@Using(com.example.Kind.class)"), out);
    assertTrue(out.contains("import com.example.Using;"), out);
    assertFalse(out.contains("import com.example.Kind;"), out);
  }

  @Test
  void enumNamedLikeAnEnumNestedTwoLevelsDownIsFullyQualified() {
    TypeRef shape = TypeRef.of("com.fasterxml.jackson.annotation.JsonFormat$Shape");
    String out =
        renderPet(
            J.annotation(
                TypeRef.of("com.example.Format"), J.arg("shape", J.constRef(shape, "STRING"))));

    assertTrue(out.contains("@Format(shape=JsonFormat.Shape.STRING)"), out);

    TypeRef importedShape = TypeRef.of("com.example.Shape");
    String hidden =
        renderPet(
            J.annotation(
                TypeRef.of("com.example.Format"),
                J.arg("shape", J.constRef(importedShape, "STRING"))));

    assertTrue(hidden.contains("@Format(shape=com.example.Shape.STRING)"), hidden);
    assertFalse(hidden.contains("import com.example.Shape;"), hidden);
  }

  @Test
  void typeNamedBuilderIsFullyQualified() {
    String out = renderPet(J.annotation(TypeRef.of("com.example.Builder")));

    assertTrue(out.contains("@com.example.Builder Tag tag"), out);
    assertFalse(out.contains("import com.example.Builder;"), out);
  }

  @Test
  void typeNamedLikeTheTopLevelTypeIsFullyQualified() {
    String out = renderPet(J.annotation(TypeRef.of("com.example.Pet")));

    assertTrue(out.contains("@com.example.Pet Tag tag"), out);
    assertFalse(out.contains("import com.example.Pet;"), out);
  }

  @Test
  void inPackageTypeNamedLikeANestedTypeIsFullyQualified() {
    String out = renderPet(J.annotation(TypeRef.named(PKG, "Kind")));

    assertTrue(out.contains("@p.Kind Tag tag"), out);
  }

  @Test
  void typeNamedLikeANestedTypeIsFullyQualifiedInAnExpression() {
    RecordSpec pet =
        J.record(PET)
            .public_()
            .method(
                J.method("make")
                    .public_()
                    .returns(TypeRef.OBJECT)
                    .body(J.ret("new @T0()", TypeRef.of("com.example.Tag")))
                    .build())
            .nested(J.record(PET.sub("Tag")).public_().build())
            .build();
    String out = flat(SourceRenderer.render(J.javaFile(PKG, pet, Set.of())));

    assertTrue(out.contains("return new com.example.Tag();"), out);
    assertFalse(out.contains("import com.example.Tag;"), out);
  }

  @Test
  void javaLangTypeHiddenByANestedTypeIsFullyQualified() {
    RecordSpec pet =
        J.record(PET)
            .public_()
            .component(J.component(TypeRef.STRING, "name").build())
            .nested(J.record(PET.sub("String")).public_().build())
            .build();
    String out = flat(SourceRenderer.render(J.javaFile(PKG, pet, Set.of())));

    assertTrue(out.contains("record Pet( java.lang.String name )"), out);
  }

  @Test
  void annotationNamedLikeAJavaLangTypeIsFullyQualified() {
    String out = renderPet(J.annotation(TypeRef.of("com.example.Override")));

    assertTrue(out.contains("@com.example.Override Tag tag"), out);
    assertFalse(out.contains("import com.example.Override;"), out);
  }

  @Test
  void classLiteralNamedLikeAJavaLangTypeIsFullyQualifiedAndStringStaysShort() {
    String out =
        renderPet(
            J.annotation(
                TypeRef.of("com.example.Using"),
                J.arg(null, J.classLit(TypeRef.of("com.example.String")))));

    assertTrue(out.contains("@Using(com.example.String.class)"), out);
    assertTrue(out.contains("Tag tag, String name"), out);
    assertFalse(out.contains("import com.example.String;"), out);
  }
}
