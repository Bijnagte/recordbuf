package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The typed {@link Javadoc} segments ({@link Javadoc#of}, {@link Javadoc#sentence} and the other
 * factories) render through {@link Javadoc#body}: template text and proto comments are escaped, a
 * type link resolves through the context, and placeholders that cannot be a doc are rejected at
 * construction.
 */
class JavadocTest {

  private static final ResolutionContext CTX = new ResolutionContext("a.b", Set.of());
  private static final TypeRef.Named PET = TypeRef.named("c.d", "Pet");

  // --- typed segments ---

  @Test
  void typePlaceholderRendersALinkAndReportsTheType() {
    Javadoc doc = Javadoc.of("Decodes a @T0.", PET);

    assertEquals("Decodes a {@link Pet}.", doc.body(CTX));
    assertEquals(Set.of(PET), doc.referencedTypes());
  }

  @Test
  void collidedTypeLinksByFullyQualifiedName() {
    ResolutionContext collided = new ResolutionContext("a.b", Set.of("Pet"));

    assertEquals("Decodes a {@link c.d.Pet}.", Javadoc.of("Decodes a @T0.", PET).body(collided));
  }

  @Test
  void genericTypeLinksItsErasure() {
    TypeRef.Named listOfPet = TypeRef.named("java.util", "List", PET);
    Javadoc doc = Javadoc.of("A @T0.", listOfPet);

    assertEquals("A {@link List}.", doc.body(CTX));
    assertEquals(Set.of(TypeRef.named("java.util", "List")), doc.referencedTypes());
  }

  @Test
  void primitiveOrArrayTypeIsRejected() {
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("@T0", TypeRef.Primitive.INT));
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("@T0", TypeRef.array(PET)));
  }

  @Test
  void namePlaceholderRendersACodeSpan() {
    assertEquals("Calls {@code new}.", Javadoc.of("Calls @N0.", "new").body(CTX));
  }

  @Test
  void literalPlaceholderRendersPlainText() {
    assertEquals("Holds 3 slots.", Javadoc.of("Holds @L0 slots.", 3).body(CTX));
  }

  @Test
  void expressionPlaceholderIsRejected() {
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("Is @E0.", J.raw("x + 1")));
  }

  @Test
  void textIsHtmlEscapedButACodeSpanIsNot() {
    assertEquals("a &lt; b", Javadoc.of("a < b").body(CTX));
    assertEquals("{@code List<String>}", Javadoc.of("@S0", "List<String>").body(CTX));
  }

  @Test
  void literalLinkOrCodeTagInTextIsRejected() {
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("See {@link Pet}."));
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("See {@code x}."));
  }

  @Test
  void stringThatACodeSpanCannotHoldRendersAsEscapedText() {
    assertEquals("a{", Javadoc.of("@S0", "a{").body(CTX));
    assertEquals("a}{", Javadoc.of("@S0", "a}{").body(CTX));
    assertEquals("a *&#47; b", Javadoc.of("@S0", "a */ b").body(CTX));
    assertEquals("C:&#92;users", Javadoc.of("@S0", "C:\\users").body(CTX));
    assertEquals("a\nb", Javadoc.of("@S0", "a\nb").body(CTX));
    assertEquals("a &lt;b&gt;\r\nc", Javadoc.of("@S0", "a <b>\r\nc").body(CTX));
    assertEquals("{@code {a}}", Javadoc.of("@S0", "{a}").body(CTX));
  }

  @Test
  void unsafeStringStartingWithAtDoesNotOpenABlockTag() {
    assertEquals("one\n&#64;deprecated {", Javadoc.of("one@S0", "\n@deprecated {").body(CTX));
  }

  @Test
  void codeSegmentRejectsALineBreakAndUnbalancedBraces() {
    assertThrows(IllegalArgumentException.class, () -> new Javadoc.Code("a\nb"));
    assertThrows(IllegalArgumentException.class, () -> new Javadoc.Code("a\rb"));
    assertThrows(IllegalArgumentException.class, () -> new Javadoc.Code("a{"));
    assertThrows(IllegalArgumentException.class, () -> new Javadoc.Code("a */ b"));
  }

  @Test
  void javadocTemplateErrorsNameAJavadocTemplate() {
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> Javadoc.of("@N0 and @0", "x"));
    assertTrue(message(e).startsWith("Javadoc template"), message(e));
  }

  @Test
  void textLineStartingWithAtIsEscaped() {
    assertEquals("&#64;deprecated x", Javadoc.of("@@deprecated x").body(CTX));
    assertEquals("a\n&#64;see x", Javadoc.of("a").lineBreak().sentence("@@see x").body(CTX));
    assertEquals("mid @ stays", Javadoc.of("mid @@ stays").body(CTX));
  }

  @Test
  void blockTagStillWritesItsOwnAt() {
    assertEquals("A.\n\n@throws x", Javadoc.of("A.").blockTag("throws", "x").body(CTX));
  }

  @Test
  void textEscapesCommentEndUnicodeEscapeAndInlineTagOpener() {
    assertEquals(
        "a *&#47; b C:&#92;users &#123;@literal x}",
        Javadoc.of("a */ b C:\\users {@literal x}").body(CTX));
  }

  @Test
  void falseSentenceIfAddsNothingAndSentencesJoinWithOneSpace() {
    Javadoc first = Javadoc.of("First.");

    assertEquals(first, first.sentenceIf(false, "Skipped @T0.", PET));
    assertEquals(
        "First. Second {@link Pet}. Third.",
        first.sentenceIf(true, "Second @T0.", PET).sentence("Third.").body(CTX));
    assertEquals("Only.", Javadoc.empty().sentence("Only.").body(CTX));
  }

  @Test
  void appendJoinsAnotherDocDirectlyAfterThisOne() {
    Javadoc head = Javadoc.of("Head.").lineBreak();
    Javadoc tail = Javadoc.of("Tail @T0.", PET);

    assertEquals("Head.\nTail {@link Pet}.", head.append(tail).body(CTX));
    assertEquals(Set.of(PET), head.append(tail).referencedTypes());
  }

  @Test
  void falseSentenceIfStillChecksItsTemplate() {
    assertThrows(
        IllegalArgumentException.class,
        () -> Javadoc.of("First.").sentenceIf(false, "See {@link Pet}."));
  }

  @Test
  void lineBreakParagraphAndBlockTagShapeTheBody() {
    Javadoc doc =
        Javadoc.of("One.")
            .lineBreak()
            .sentence("Two.")
            .paragraph()
            .sentence("Three.")
            .blockTag("throws", "@T0 when @N1 is null", PET, "name");

    assertEquals(
        "One.\nTwo.\n\n<p>Three.\n\n@throws {@link Pet} when {@code name} is null", doc.body(CTX));
  }

  @Test
  void blockTagNameMustBeATagName() {
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("x").blockTag("", "y"));
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("x").blockTag("@throws", "y"));
  }

  @Test
  void protoCommentEscapesCommentEnd() {
    assertEquals("see a *&#47; b", Javadoc.protoComment("see a */ b").body(CTX));
  }

  @Test
  void protoCommentEscapesUnicodeEscapePrefix() {
    assertEquals("C:&#92;users", Javadoc.protoComment("C:\\users").body(CTX));
  }

  @Test
  void protoCommentLineStartingWithAtKeepsItsIndent() {
    assertEquals("&#64;deprecated use X", Javadoc.protoComment("@deprecated use X").body(CTX));
    assertEquals(
        "first\n   &#64;deprecated use X\nmid @ stays",
        Javadoc.protoComment("first\n   @deprecated use X\nmid @ stays").body(CTX));
  }

  @Test
  void protoCommentLineAtStartIsEscapedPastAsterisksAndWhitespace() {
    assertEquals(
        "** &#64;deprecated x\n * &#64;see y\n*&#64;since z",
        Javadoc.protoComment("** @deprecated x\n * @see y\n*@since z").body(CTX));
  }

  @Test
  void protoCommentWithCrlfEscapesEveryLineStart() {
    assertEquals(
        "a\r\n&#64;one\r\n  &#64;two", Javadoc.protoComment("a\r\n@one\r\n  @two").body(CTX));
  }

  @Test
  void commentEndSplitAcrossAppendedDocsIsEscaped() {
    Javadoc joined = Javadoc.of("a *").append(Javadoc.of("/ b"));

    assertEquals("a *&#47; b", joined.body(CTX));
    assertEquals(
        "a *&#47; b", Javadoc.protoComment("a *").append(Javadoc.protoComment("/ b")).body(CTX));
  }

  @Test
  void tagOpenerSplitAcrossAppendedDocsIsEscaped() {
    assertEquals(
        "&#123;@literal x}",
        Javadoc.protoComment("{").append(Javadoc.protoComment("@literal x}")).body(CTX));
  }

  @Test
  void protoCommentEscapesInlineTagOpener() {
    assertEquals("&#123;@link X}", Javadoc.protoComment("{@link X}").body(CTX));
  }

  @Test
  void blankProtoCommentIsNotPresent() {
    assertFalse(Javadoc.protoComment("  \n ").present());
    assertFalse(Javadoc.empty().lineBreak().paragraph().present());
    assertTrue(Javadoc.protoComment("x").present());
  }

  private static String message(Throwable e) {
    return Objects.requireNonNull(e.getMessage());
  }
}
