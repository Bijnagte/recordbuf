package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the {@link TypeCollector} contract -- a port of the plugin's original import-behavior test
 * (our own MIT asset), the authoritative behavioral spec this clean-room implementation reproduces:
 * same-package types resolve to their short name with no import, cross-package types are imported
 * under their short form, a short-name collision falls back to a fully-qualified name at every
 * reference site, {@code java.lang.*} is never imported, and {@link
 * TypeCollector#finalizeResolution} switches {@link TypeCollector#use} to collision-aware names
 * while restoring un-collided references to their short form.
 *
 * <p>Every case is checked against {@link TypeCollector#importLines() --} the rendered surface --
 * not any internal accessor.
 */
class TypeCollectorTest {

  private static final String PKG = "bijnagte.recordbuf.fixture.iface";

  @Test
  void samePackageTypeIsShortWithoutImport() {
    TypeCollector ci = new TypeCollector(PKG);
    String resolved = ci.use(TypeRef.of("bijnagte.recordbuf.fixture.iface.Sub"));
    assertEquals("Sub", resolved);
    assertEquals(List.of(), ci.importLines());
  }

  @Test
  void crossPackageTypeBecomesShortAndImported() {
    TypeCollector ci = new TypeCollector(PKG);
    ci.use(TypeRef.of("com.example.other.Marker"));
    assertEquals("Marker", ci.use(TypeRef.of("com.example.other.Marker")));
    assertEquals(List.of("import com.example.other.Marker;"), ci.importLines());
  }

  @Test
  void javaLangTypesAreShortAndNeverImported() {
    TypeCollector ci = new TypeCollector(PKG);
    assertEquals("String", ci.use(TypeRef.of("java.lang.String")));
    assertEquals("Integer", ci.use(TypeRef.of("java.lang.Integer")));
    assertEquals(List.of(), ci.importLines());
  }

  @Test
  void typeNamedLikeAJavaLangTypeIsFqnAndNotImportedWhileJavaLangStaysShort() {
    TypeCollector ci = new TypeCollector(PKG);
    ci.use(TypeRef.of("com.example.String"));
    ci.use(TypeRef.of("java.lang.String"));
    ci.finalizeResolution();
    assertEquals("com.example.String", ci.use(TypeRef.of("com.example.String")));
    assertEquals("String", ci.use(TypeRef.of("java.lang.String")));
    assertEquals(
        "com.example.String", TypeRef.of("com.example.String").render(ci.resolutionContext()));
    assertEquals(List.of(), ci.importLines());
  }

  @Test
  void typeNamedLikeADeclaredTypeIsFqnAndNotImportedWhileTheDeclaredTypeStaysShort() {
    TypeRef.Named pet = TypeRef.named(PKG, "Pet");
    TypeCollector ci = new TypeCollector(PKG);
    ci.declare(pet);
    ci.declare(pet.sub("Tag"));
    ci.use(pet.sub("Tag"));
    ci.use(TypeRef.of("com.example.Tag"));
    ci.finalizeResolution();
    assertEquals("Tag", ci.use(pet.sub("Tag"), List.of("Pet")));
    assertEquals("com.example.Tag", ci.use(TypeRef.of("com.example.Tag"), List.of("Pet")));
    assertEquals(
        "com.example.Tag",
        TypeRef.of("com.example.Tag").render(ci.resolutionContext(List.of("Pet"))));
    assertEquals(List.of(), ci.importLines());
  }

  @Test
  void collisionFallsBackToFqnAndIsNotImported() {
    TypeCollector ci = new TypeCollector(PKG);
    ci.use(TypeRef.of("com.example.Marker"));
    ci.use(TypeRef.of("com.other.Marker"));
    ci.finalizeResolution();
    // Both distinct FQNs share the short name, so neither is imported; both are emitted FQN.
    assertEquals("com.example.Marker", ci.use(TypeRef.of("com.example.Marker")));
    assertEquals("com.other.Marker", ci.use(TypeRef.of("com.other.Marker")));
    assertEquals(List.of(), ci.importLines());
  }

  @Test
  void inPackageCollisionFqnsOutOfPackageOnly() {
    TypeCollector ci = new TypeCollector(PKG);
    // An in-package type and an out-of-package type share the short name "Sub": the in-package
    // type occupies the short name, so only the out-of-package type is emitted fully-qualified.
    ci.use(TypeRef.of(PKG + ".Sub"));
    ci.use(TypeRef.of("com.example.other.Sub"));
    ci.finalizeResolution();
    assertEquals("Sub", ci.use(TypeRef.of(PKG + ".Sub")));
    assertEquals("com.example.other.Sub", ci.use(TypeRef.of("com.example.other.Sub")));
    // No import for the in-package type; the out-of-package type is FQN'd, so neither is imported.
    assertEquals(List.of(), ci.importLines());
  }

  @Test
  void importLinesAreGroupedJavaFirstThenOther() {
    TypeCollector ci = new TypeCollector(PKG);
    ci.use(TypeRef.of("bijnagte.recordbuf.runtime.Encoder"));
    ci.use(TypeRef.of("bijnagte.recordbuf.runtime.CodecDefaults"));
    ci.use(TypeRef.of("org.jspecify.annotations.Nullable"));
    ci.use(TypeRef.of("java.util.List"));
    ci.finalizeResolution();
    List<String> lines = ci.importLines();

    // java.* (java.util.List) first, a blank separator, then the other packages alphabetical.
    assertEquals(
        List.of(
            "import java.util.List;",
            "",
            "import bijnagte.recordbuf.runtime.CodecDefaults;",
            "import bijnagte.recordbuf.runtime.Encoder;",
            "import org.jspecify.annotations.Nullable;"),
        lines);
  }

  @Test
  void finalizeResolutionRestoresUniqueShortNames() {
    TypeCollector ci = new TypeCollector(PKG);
    ci.use(TypeRef.of("com.example.a.Sub"));
    ci.use(TypeRef.of("com.example.b.Marker"));
    ci.finalizeResolution();
    assertEquals("Sub", ci.use(TypeRef.of("com.example.a.Sub")));
    assertEquals("Marker", ci.use(TypeRef.of("com.example.b.Marker")));
    assertTrue(ci.importLines().contains("import com.example.a.Sub;"));
    assertTrue(ci.importLines().contains("import com.example.b.Marker;"));
  }

  @Test
  void useIsIdempotentAfterFinalization() {
    TypeCollector ci = new TypeCollector(PKG);
    ci.use(TypeRef.of("com.example.Marker"));
    ci.use(TypeRef.of("com.example.Marker"));
    ci.finalizeResolution();
    assertEquals("Marker", ci.use(TypeRef.of("com.example.Marker")));
    assertEquals(List.of("import com.example.Marker;"), ci.importLines());
    assertFalse(ci.importLines().isEmpty());
  }

  @Test
  void genericSuffixIsPreservedForCrossPackageType() {
    TypeCollector ci = new TypeCollector(PKG);
    String resolved = ci.use(TypeRef.of("java.util.List<java.lang.Integer>"));
    // The base type java.util.List is imported; the generic arg is resolved through the
    // structured TypeRef path, so java.lang.Integer collapses to its short form Integer.
    assertEquals("List<Integer>", resolved);
    assertTrue(ci.importLines().contains("import java.util.List;"));
  }

  @Test
  void genericSuffixIsPreservedForInPackageType() {
    TypeCollector ci = new TypeCollector(PKG);
    String resolved = ci.use(TypeRef.of("bijnagte.recordbuf.fixture.iface.Sub<java.lang.String>"));
    // Sub is in the same package; the generic arg java.lang.String resolves to its
    // short form String via the structured TypeRef path.
    assertEquals("Sub<String>", resolved);
    assertTrue(ci.importLines().isEmpty());
  }

  @Test
  void nestedTypeRendersNestedShortAndImportsEnclosing() {
    TypeCollector ci = new TypeCollector(PKG);
    var nested = TypeRef.named("com.example.other", "Bar").sub("Marker");
    ci.use(nested);
    ci.finalizeResolution();
    // Un-collided: the nested reference renders as Bar.Marker and imports the enclosing type Bar.
    assertEquals("Bar.Marker", ci.use(nested));
    assertTrue(ci.importLines().contains("import com.example.other.Bar;"));
  }

  @Test
  void nestedCollisionFqnsOnOuterShort() {
    TypeCollector ci = new TypeCollector(PKG);
    var a = TypeRef.named("com.example.a", "Bar").sub("Marker");
    var b = TypeRef.named("com.example.b", "Bar").sub("Marker");
    ci.use(a);
    ci.use(b);
    ci.finalizeResolution();
    // Both share the outer short "Bar" -> collided -> emitted fully-qualified, no import.
    assertEquals("com.example.a.Bar.Marker", ci.use(a));
    assertEquals("com.example.b.Bar.Marker", ci.use(b));
    assertEquals(List.of(), ci.importLines());
  }

  private static final TypeRef.Named PET_KIND = TypeRef.named("com.example", "Pet").sub("Kind");

  @Test
  void preferredNestedTypeIsImportedItselfAndShortInsteadOfItsOuterType() {
    TypeCollector ci = new TypeCollector(PKG);
    ci.use(PET_KIND);
    ci.preferNestedImport(PET_KIND);
    ci.finalizeResolution();
    assertEquals("Kind", ci.use(PET_KIND));
    assertEquals("Kind", ci.use(PET_KIND, List.of("Holder")));
    // Pet is only referenced through Kind, which no longer needs it.
    assertEquals(List.of("import com.example.Pet.Kind;"), ci.importLines());
  }

  @Test
  void preferredNestedTypeKeepsItsOuterImportWhenTheOuterTypeIsAlsoUsed() {
    TypeRef.Named pet = TypeRef.named("com.example", "Pet");
    TypeRef.Named petTag = pet.sub("Tag");
    TypeCollector ci = new TypeCollector(PKG);
    ci.accumulate(Set.of(pet, petTag, PET_KIND));
    ci.preferNestedImport(PET_KIND);
    ci.finalizeResolution();
    assertEquals("Kind", ci.use(PET_KIND));
    assertEquals("Pet", ci.use(pet));
    assertEquals("Pet.Tag", ci.use(petTag));
    assertEquals(
        List.of("import com.example.Pet;", "import com.example.Pet.Kind;"), ci.importLines());
  }

  @Test
  void preferredNestedTypeKeepsItsOuterImportWhenAContextRendersItQualified() {
    Set<TypeRef> expressionRefs = Set.of(TypeRef.named("java.util", "List", PET_KIND));
    TypeCollector ci = new TypeCollector(PKG);
    ci.accumulate(expressionRefs);
    ci.markRenderedThroughContext(expressionRefs);
    ci.preferNestedImport(PET_KIND);
    ci.finalizeResolution();
    assertEquals("Kind", ci.use(PET_KIND));
    assertEquals("Pet.Kind", PET_KIND.render(ci.resolutionContext()));
    assertEquals(
        List.of(
            "import java.util.List;",
            "",
            "import com.example.Pet;",
            "import com.example.Pet.Kind;"),
        ci.importLines());
  }

  @Test
  void preferredNestedTypeOfTheOwnPackageIsImported() {
    TypeRef.Named kind = TypeRef.named(PKG, "Pet").sub("Kind");
    TypeCollector ci = new TypeCollector(PKG);
    ci.preferNestedImport(kind);
    ci.finalizeResolution();
    assertEquals("Kind", ci.use(kind));
    assertEquals(List.of("import " + PKG + ".Pet.Kind;"), ci.importLines());
  }

  @Test
  void preferredNestedTypeStaysQualifiedWhenAnotherReferencedTypeHasItsName() {
    TypeRef.Named otherKind = TypeRef.named("com.example.other", "Kind");
    TypeCollector ci = new TypeCollector(PKG);
    ci.accumulate(Set.of(otherKind, PET_KIND));
    ci.preferNestedImport(PET_KIND);
    ci.finalizeResolution();
    assertEquals("Pet.Kind", ci.use(PET_KIND));
    assertEquals("Kind", ci.use(otherKind));
    assertEquals(
        List.of("import com.example.Pet;", "import com.example.other.Kind;"), ci.importLines());
  }

  @Test
  void preferredNestedTypeStaysQualifiedWhenAnInPackageTypeHasItsName() {
    TypeRef.Named localKind = TypeRef.named(PKG, "Kind");
    TypeCollector ci = new TypeCollector(PKG);
    ci.accumulate(Set.of(localKind, PET_KIND));
    ci.preferNestedImport(PET_KIND);
    ci.finalizeResolution();
    assertEquals("Pet.Kind", ci.use(PET_KIND));
    assertEquals("Kind", ci.use(localKind));
    assertEquals(List.of("import com.example.Pet;"), ci.importLines());
  }

  @Test
  void preferredNestedTypeStaysQualifiedWhenADeclaredTypeHasItsName() {
    TypeRef.Named holder = TypeRef.named(PKG, "Holder");
    TypeCollector ci = new TypeCollector(PKG);
    ci.declare(holder);
    ci.declare(holder.sub("Box").sub("Kind"));
    ci.preferNestedImport(PET_KIND);
    ci.finalizeResolution();
    assertEquals("Pet.Kind", ci.use(PET_KIND));
    assertEquals(List.of("import com.example.Pet;"), ci.importLines());
  }

  @Test
  void preferredNestedTypeStaysQualifiedWhenItsNameIsAJavaLangType() {
    TypeRef.Named petRecord = TypeRef.named("com.example", "Pet").sub("Record");
    TypeCollector ci = new TypeCollector(PKG);
    ci.preferNestedImport(petRecord);
    ci.finalizeResolution();
    assertEquals("Pet.Record", ci.use(petRecord));
    assertEquals(List.of("import com.example.Pet;"), ci.importLines());
  }

  @Test
  void preferredNestedTypesSharingANameFromDifferentOuterTypesBothStayQualified() {
    TypeRef.Named toyKind = TypeRef.named("com.example.toys", "Toy").sub("Kind");
    TypeCollector ci = new TypeCollector(PKG);
    ci.preferNestedImport(PET_KIND);
    ci.preferNestedImport(toyKind);
    ci.finalizeResolution();
    assertEquals("Pet.Kind", ci.use(PET_KIND));
    assertEquals("Toy.Kind", ci.use(toyKind));
    assertEquals(
        List.of("import com.example.Pet;", "import com.example.toys.Toy;"), ci.importLines());
  }

  @Test
  void preferredNestedTypeOfADeclaredOuterTypeIsLeftToItsScope() {
    TypeRef.Named pet = TypeRef.named(PKG, "Pet");
    TypeRef.Named kind = pet.sub("Kind");
    TypeCollector ci = new TypeCollector(PKG);
    ci.declare(pet);
    ci.preferNestedImport(kind);
    ci.finalizeResolution();
    assertEquals("Kind", ci.use(kind, List.of("Pet")));
    assertEquals(List.of(), ci.importLines());
  }
}
