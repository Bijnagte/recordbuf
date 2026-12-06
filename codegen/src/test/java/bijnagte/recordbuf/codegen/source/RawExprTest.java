package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.ResolutionContext;
import bijnagte.recordbuf.codegen.TypeCollector;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RawExprTest {

  private static ResolutionContext ctx(boolean collidedBuilder) {
    return new ResolutionContext(
        "bijnagte.recordbuf", collidedBuilder ? Set.of("Builder") : Set.of());
  }

  @Test
  void typed_withNoArgs_rendersTemplateVerbatim() {
    RawExpr r = RawExpr.typed("x + 42");
    assertEquals("x + 42", r.render(ctx(false)));
  }

  @Test
  void typeSlot_collidedTypeRef_rendersFqn() {
    RawExpr r = RawExpr.typed("new @T0<>()", TypeRef.of("com.foo.Builder"));
    assertEquals("new com.foo.Builder<>()", r.render(ctx(true)));
  }

  @Test
  void escapedAt_rendersLiteralAt() {
    RawExpr r = RawExpr.typed("price is @@", new Object[0]);
    assertEquals("price is @", r.render(ctx(false)));
  }

  @Test
  void twoTypeRefArgs_renderInOrder() {
    RawExpr r =
        RawExpr.typed(
            "@T0 = new @T1()", TypeRef.of("java.util.HashMap"), TypeRef.of("java.lang.Object"));
    // "java.lang.Object" resolves to "Object" (java.lang is skipped).
    assertEquals("HashMap = new Object()", r.render(ctx(false)));
  }

  @Test
  void nestedRawExpr_inArgs() {
    RawExpr inner = RawExpr.typed("@T0.foo()", TypeRef.of("java.util.List"));
    RawExpr outer = RawExpr.typed("wrap(@E0)", inner);
    assertEquals("wrap(List.foo())", outer.render(ctx(false)));
  }

  @Test
  void emptyTemplate_doesNotThrow() {
    RawExpr r = RawExpr.typed("");
    assertEquals("", r.render(ctx(false)));
  }

  @Test
  void collect_registersTypeRefs() {
    TypeCollector ci = new TypeCollector("com.example");
    RawExpr r = RawExpr.typed("new @T0<>()", TypeRef.of("java.util.HashMap"));
    ci.accumulate(r.referencedTypes());
    ci.finalizeResolution();
    assertTrue(
        ci.importLines().stream().anyMatch(l -> l.contains("java.util.HashMap")),
        "collect should register HashMap import");
  }

  @Test
  void collect_skipsNameArgs() {
    TypeCollector ci = new TypeCollector("com.example");
    RawExpr r = RawExpr.typed("@N0", "someName");
    ci.accumulate(r.referencedTypes());
    ci.finalizeResolution();
    assertTrue(ci.importLines().isEmpty(), "name args produce no imports");
  }

  // ---- Typed templates: @ + kind + index (RawExpr.typed / RawExpr.unchecked) ----

  private static final TypeRef LIST = TypeRef.of("java.util.List");

  private static IllegalArgumentException typedFails(String template, Object... args) {
    return assertThrows(IllegalArgumentException.class, () -> RawExpr.typed(template, args));
  }

  @Test
  void typed_typeSlot_rendersShortNameAndContributesType() {
    RawExpr r = RawExpr.typed("@T0.of()", LIST);
    assertEquals("List.of()", r.render(ctx(false)));
    assertEquals(Set.of(LIST), r.referencedTypes());
  }

  @Test
  void typed_typeSlotGivenString_failsNamingSlotAndArgClass() {
    IllegalArgumentException e = typedFails("@T0.of()", "java.util.List");
    assertTrue(e.getMessage().contains("@T0"), e.getMessage());
    assertTrue(e.getMessage().contains("String"), e.getMessage());
  }

  @Test
  void typed_nameSlot_acceptsIdentifierAndDottedChain() {
    assertEquals("in.read()", RawExpr.typed("@N0.read()", "in").render(ctx(false)));
    assertEquals("dec.in.read()", RawExpr.typed("@N0.read()", "dec.in").render(ctx(false)));
    assertTrue(RawExpr.typed("@N0", "in").referencedTypes().isEmpty());
  }

  @Test
  void typed_nameSlot_rejectsNonIdentifiers() {
    typedFails("@N0", "a b");
    typedFails("@N0", "1x");
    typedFails("@N0", "a..b");
    typedFails("@N0", "");
  }

  @Test
  void typed_nameSlot_rejectsReservedWordsExceptThisSuperNew() {
    typedFails("@N0", "class");
    typedFails("@N0", "int");
    IllegalArgumentException e = typedFails("@N0", "a.class");
    assertTrue(e.getMessage().contains("@N0"), e.getMessage());
    assertEquals("this", RawExpr.typed("@N0", "this").render(ctx(false)));
    assertEquals("super", RawExpr.typed("@N0", "super").render(ctx(false)));
    assertEquals("new", RawExpr.typed("@N0", "new").render(ctx(false)));
    assertEquals("this.x", RawExpr.typed("@N0", "this.x").render(ctx(false)));
  }

  @Test
  void typed_stringSlot_rendersEscapedLiteral() {
    assertEquals("\"a\\\"b\\n\"", RawExpr.typed("@S0", "a\"b\n").render(ctx(false)));
  }

  @Test
  void typed_literalSlot_rendersValueOfIntegerAndBoolean() {
    assertEquals("5", RawExpr.typed("@L0", 5).render(ctx(false)));
    assertEquals("true", RawExpr.typed("@L0", true).render(ctx(false)));
  }

  @Test
  void typed_literalSlot_rejectsLongAndCharacter() {
    // Their Java literals need an L suffix or quotes, which String.valueOf does not produce.
    typedFails("@L0", 7L);
    typedFails("@L0", 'c');
  }

  @Test
  void typed_literalSlot_rejectsStringAndDouble() {
    typedFails("@L0", "5");
    IllegalArgumentException e = typedFails("@L0", 1.5d);
    assertTrue(e.getMessage().contains("Double"), e.getMessage());
  }

  @Test
  void typed_exprSlot_rendersLambdaAndUnionsItsTypes() {
    Lambda lambda = J.lambda("x", RawExpr.typed("@T0.of(x)", LIST));
    RawExpr r = RawExpr.typed("map(@E0)", lambda);
    assertEquals("map(x -> List.of(x))", r.render(ctx(false)));
    assertEquals(Set.of(LIST), r.referencedTypes());
  }

  @Test
  void typed_exprSlotGivenTypeRef_failsPointingToTypeSlot() {
    IllegalArgumentException e = typedFails("@E0.of()", LIST);
    assertTrue(e.getMessage().contains("@E0"), e.getMessage());
    assertTrue(e.getMessage().contains("@T"), e.getMessage());
  }

  @Test
  void typed_reusedAndOutOfOrderSlots_render() {
    assertEquals(
        "List.copyOf(List.of())", RawExpr.typed("@T0.copyOf(@T0.of())", LIST).render(ctx(false)));
    RawExpr r = RawExpr.typed("@E1.add(@T0.of())", LIST, RawExpr.typed("items"));
    assertEquals("items.add(List.of())", r.render(ctx(false)));
  }

  @Test
  void typed_sameIndexUnderTwoKinds_fails() {
    IllegalArgumentException e = typedFails("@T0 @N0", LIST);
    assertTrue(e.getMessage().contains("@T0"), e.getMessage());
    assertTrue(e.getMessage().contains("@N0"), e.getMessage());
  }

  @Test
  void typed_annotationsInText_stayText() {
    assertEquals(
        "@Nullable @Override List",
        RawExpr.typed("@Nullable @Override @T0", LIST).render(ctx(false)));
  }

  @Test
  void typed_unkindedDigitPlaceholder_fails() {
    typedFails("@0.add(@T1)", "items", LIST);
    typedFails("x = @0", LIST);
  }

  @Test
  void typed_unreferencedArgument_fails() {
    IllegalArgumentException e = typedFails("@T0.of()", LIST, "unused");
    assertTrue(e.getMessage().contains("1"), e.getMessage());
  }

  @Test
  void typed_missingArgument_fails() {
    typedFails("@T0.of(@N1)", LIST);
  }

  @Test
  void typed_indexDigitsAreGreedy() {
    List<Object> args = new ArrayList<>();
    StringBuilder template = new StringBuilder();
    for (int i = 0; i < 10; i++) {
      args.add("a" + i);
      template.append("@N").append(i).append(", ");
    }
    args.add(LIST);
    template.append("@T10");
    assertEquals(
        "a0, a1, a2, a3, a4, a5, a6, a7, a8, a9, List",
        RawExpr.typed(template.toString(), args.toArray()).render(ctx(false)));
  }

  @Test
  void typed_statementSyntaxInText_failsNamingTheNodeToUse() {
    assertTrue(typedFails("return x").getMessage().contains("Return"));
    assertTrue(typedFails("return @N0", "x").getMessage().contains("Return"));
    assertTrue(typedFails("  throw x").getMessage().contains("Throw"));
    assertTrue(typedFails("x;").getMessage().contains("ExprStatement"));
    assertTrue(typedFails("return x;").getMessage().contains("Return"));
    assertTrue(typedFails("{ }").getMessage().contains("block"));
    assertTrue(typedFails("x }").getMessage().contains("block"));
    assertTrue(typedFails("\"x\"").getMessage().contains("@S"));
  }

  @Test
  void typed_keywordCheckIsWordBounded() {
    assertEquals("returnValue", RawExpr.typed("returnValue").render(ctx(false)));
    assertEquals("throwable.getCause()", RawExpr.typed("throwable.getCause()").render(ctx(false)));
  }

  @Test
  void typed_lambdaMethodRefAndGenericsText_pass() {
    assertEquals("x -> x.y()", RawExpr.typed("x -> x.y()").render(ctx(false)));
    assertEquals("Foo::new", RawExpr.typed("Foo::new").render(ctx(false)));
    assertEquals("List<String>", RawExpr.typed("List<String>").render(ctx(false)));
    assertEquals("tag == 0", RawExpr.typed("tag == 0").render(ctx(false)));
  }

  @Test
  void typed_doubleAt_rendersLiteralAt() {
    assertEquals("@foo", RawExpr.typed("@@foo").render(ctx(false)));
    assertEquals("@T0", RawExpr.typed("@@T0").render(ctx(false)));
  }

  @Test
  void stringSlot_givenANonString_fails() {
    IllegalArgumentException e = typedFails("@S0", 5);
    assertTrue(e.getMessage().contains("@S0"), e.getMessage());
  }

  @Test
  void nameSlot_givenANonString_fails() {
    IllegalArgumentException e = typedFails("@N0", 5);
    assertTrue(e.getMessage().contains("@N0"), e.getMessage());
  }

  @Test
  void nameSlot_rejectsIgnorableCharacters() {
    typedFails("@N0", "a\u0000b");
    typedFails("@N0", "a\u00adb");
  }

  @Test
  void nullArgument_failsNamingTheSlotAndTemplate() {
    IllegalArgumentException used = typedFails("x(@N0)", new Object[] {null});
    assertTrue(used.getMessage().contains("@N0"), used.getMessage());
    assertTrue(used.getMessage().contains("x(@N0)"), used.getMessage());
    IllegalArgumentException unused = typedFails("x", new Object[] {null});
    assertTrue(unused.getMessage().contains("null"), unused.getMessage());
  }

  @Test
  void oversizedIndex_failsNamingTheTemplate() {
    IllegalArgumentException e = typedFails("@N99999999999", "a");
    assertTrue(e.getMessage().contains("@N99999999999"), e.getMessage());
  }

  @Test
  void templateEndingInAtOrAKindWithoutADigit_isText() {
    assertEquals("a @", RawExpr.typed("a @").render(ctx(false)));
    assertEquals("a @T", RawExpr.typed("a @T").render(ctx(false)));
    assertEquals("a @N", RawExpr.typed("a @N").render(ctx(false)));
  }

  @Test
  void tripleAtBeforeAKind_isALiteralAtThenASlot() {
    assertEquals("@List", RawExpr.typed("@@@T0", LIST).render(ctx(false)));
  }

  @Test
  void docTemplate_errorsNameAJavadocTemplate() {
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> RawExpr.docTemplate("@N0", 5));
    assertTrue(e.getMessage().startsWith("Javadoc template '@N0'"), e.getMessage());
  }

  @Test
  void unchecked_acceptsBracesAndQuotes() {
    assertEquals(
        "new int[] {1, \"a\"}", RawExpr.unchecked("new int[] {1, \"a\"}").render(ctx(false)));
  }

  @Test
  void unchecked_skipsTextCheckButKeepsKindCheck() {
    assertEquals("break; List", RawExpr.unchecked("break; @T0", LIST).render(ctx(false)));
    assertThrows(IllegalArgumentException.class, () -> RawExpr.unchecked("break; @T0", "x"));
    assertThrows(IllegalArgumentException.class, () -> RawExpr.unchecked("@T0", LIST, "unused"));
  }
}
