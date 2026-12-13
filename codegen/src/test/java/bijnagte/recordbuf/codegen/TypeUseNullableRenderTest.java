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
 * JSpecify's {@code @Nullable} is a type-use annotation: on a qualified type javac accepts it only
 * on the simple name ({@code Outer.@Nullable Inner}). The renderer imports a nested type declared
 * {@code @Nullable} itself and writes {@code @Nullable Inner} when its simple name is free in the
 * file; otherwise it moves the annotation onto the simple name, on a record component, a field, a
 * parameter and a method's return type. An interface's abstract method renders without the
 * redundant {@code abstract}.
 */
class TypeUseNullableRenderTest {

  private static final String PKG = "p";
  private static final TypeRef.Named HOLDER = TypeRef.named(PKG, "Holder");
  private static final TypeRef.Named KIND = TypeRef.named(PKG, "Pet").sub("Kind");

  private static String render(RecordSpec record) {
    return SourceRenderer.render(J.javaFile(PKG, record, Set.of())).replaceAll("\\s+", " ");
  }

  @Test
  void nullableNestedTypeOfAnotherRecordIsImportedAndRenderedBySimpleName() {
    String out =
        render(
            J.record(HOLDER)
                .public_()
                .component(J.component(KIND, "kind").annotation(Annotation.NULLABLE).build())
                .method(
                    J.method("pick")
                        .public_()
                        .annotation(Annotation.NULLABLE)
                        .returns(KIND)
                        .param(J.param(KIND, "fallback", Annotation.NULLABLE))
                        .param(J.param(KIND, "other"))
                        .body(J.ret("fallback"))
                        .build())
                .nested(
                    J.classType(HOLDER.sub("Box"))
                        .static_()
                        .field(
                            J.field(KIND, "held")
                                .annotation(Annotation.NULLABLE)
                                .private_()
                                .build())
                        .build())
                .build());

    assertTrue(out.contains("import p.Pet.Kind;"), out);
    assertTrue(out.contains("record Holder( @Nullable Kind kind )"), out);
    assertTrue(
        out.contains("@Nullable public Kind pick(@Nullable Kind fallback, Kind other)"), out);
    assertTrue(out.contains("@Nullable private Kind held;"), out);
    assertFalse(out.contains(" Pet."), out);
  }

  @Test
  void nullableMovesOntoTheSimpleNameWhenAnotherReferencedTypeHasThatName() {
    TypeRef.Named otherKind = TypeRef.named("q", "Kind");
    String out =
        render(
            J.record(HOLDER)
                .component(J.component(KIND, "kind").annotation(Annotation.NULLABLE).build())
                .component(J.component(otherKind, "other").build())
                .build());

    assertTrue(out.contains("Pet.@Nullable Kind kind"), out);
    assertTrue(out.contains("Kind other"), out);
    assertTrue(out.contains("import q.Kind;"), out);
    assertFalse(out.contains("import p.Pet.Kind;"), out);
  }

  @Test
  void nullableMovesOntoTheSimpleNameWhenAnotherNestedTypeClaimsThatName() {
    TypeRef.Named toyKind = TypeRef.named("q", "Toy").sub("Kind");
    String out =
        render(
            J.record(HOLDER)
                .component(J.component(KIND, "kind").annotation(Annotation.NULLABLE).build())
                .component(J.component(toyKind, "toy").annotation(Annotation.NULLABLE).build())
                .build());

    assertTrue(out.contains("Pet.@Nullable Kind kind"), out);
    assertTrue(out.contains("Toy.@Nullable Kind toy"), out);
    assertTrue(out.contains("import q.Toy;"), out);
  }

  @Test
  void nullableMovesOntoTheSimpleNameWhenTheNameIsAJavaLangType() {
    TypeRef.Named petRecord = TypeRef.named(PKG, "Pet").sub("Record");
    String out =
        render(
            J.record(HOLDER)
                .component(J.component(petRecord, "record").annotation(Annotation.NULLABLE).build())
                .build());

    assertTrue(out.contains("Pet.@Nullable Record record"), out);
    assertFalse(out.contains("import p."), out);
  }

  @Test
  void nullableNestedTypeInsideItsOuterTypeNeedsNoImport() {
    TypeRef.Named pet = TypeRef.named(PKG, "Pet");
    String out =
        render(
            J.record(pet)
                .nested(J.interfaceType(KIND).public_().build())
                .nested(
                    J.classType(pet.sub("Box"))
                        .static_()
                        .field(
                            J.field(KIND, "held")
                                .annotation(Annotation.NULLABLE)
                                .private_()
                                .build())
                        .build())
                .build());

    assertTrue(out.contains("@Nullable private Kind held;"), out);
    assertFalse(out.contains("import p."), out);
  }

  @Test
  void nullableStaysBeforeASimpleOrGenericType() {
    TypeRef list = TypeRef.named("java.util", "List", KIND);
    String out =
        render(
            J.record(HOLDER)
                .component(
                    J.component(TypeRef.STRING, "name").annotation(Annotation.NULLABLE).build())
                .component(J.component(list, "kinds").annotation(Annotation.NULLABLE).build())
                .build());

    assertTrue(out.contains("@Nullable String name"), out);
    assertTrue(out.contains("@Nullable List<Pet.Kind> kinds"), out);
  }

  @Test
  void nullableMovesOntoTheSimpleNameOfAFullyQualifiedType() {
    // The record declares a Kind, so q.Kind is written fully qualified.
    TypeRef.Named otherKind = TypeRef.named("q", "Kind");
    String out =
        render(
            J.record(HOLDER)
                .component(J.component(otherKind, "kind").annotation(Annotation.NULLABLE).build())
                .nested(J.interfaceType(HOLDER.sub("Kind")).public_().build())
                .build());

    assertTrue(out.contains("q.@Nullable Kind kind"), out);
  }

  @Test
  void anInterfacesAbstractMethodRendersWithoutTheAbstractKeyword() {
    String out =
        render(
            J.record(HOLDER)
                .nested(
                    J.interfaceType(HOLDER.sub("Named"))
                        .public_()
                        .method(J.method("name").abstract_().returns(TypeRef.STRING).build())
                        .build())
                .build());

    assertTrue(out.contains("public interface Named { String name(); }"), out);
  }
}
