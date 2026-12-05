package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The {@link Javadoc#builder()} fluent builder: a single {@link Javadoc.Builder#text} call accepts
 * several varargs segments and all segments are concatenated (joined together) into the rendered
 * text. Repeated {@code text(...)} calls also concatenate. Because the renderer emits a javadoc
 * purely from its {@code raw()} string, the builder being byte-equivalent to {@code new
 * Javadoc(concat)} is the proof that "all text is joined together when rendered" holds without
 * changing any rendered output.
 *
 * <p>The typed segments ({@link Javadoc#of}, {@link Javadoc#sentence} and the other factories)
 * render through {@link Javadoc#body}: template text and proto comments are escaped, a type link
 * resolves through the context, and placeholders that cannot be a doc are rejected at construction.
 */
class JavadocTest {

  private static final ResolutionContext CTX = new ResolutionContext("a.b", Set.of());
  private static final TypeRef.Named PET = TypeRef.named("c.d", "Pet");

  @Test
  void builderWithNoTextRendersNothing() {
    assertFalse(Javadoc.builder().build().present());
    assertEquals(Javadoc.empty(), Javadoc.builder().build());
    assertEquals(null, Javadoc.builder().build().raw());
  }

  @Test
  void oneTextCallConcatenatesVarargsSegments() {
    assertEquals("x y z", Javadoc.builder().text("x ", "y ", "z").build().raw());
  }

  @Test
  void repeatedTextCallsConcatenate() {
    assertEquals("ab", Javadoc.builder().text("a").text("b").build().raw());
  }

  @Test
  void builderRendersExpectedText() {
    Javadoc built = Javadoc.builder().text("Wire codec for the ", "Sample", " record.").build();
    assertEquals("Wire codec for the Sample record.", built.raw());
    assertTrue(built.present());
  }

  @Test
  void nullSegmentRendersNothing() {
    // A nullable source segment passes straight through: a null arg yields no text, exactly
    // like a blank comment, so the builder can replace the direct nullable constructor call.
    assertFalse(Javadoc.builder().text((String) null).build().present());
    assertEquals(Javadoc.empty(), Javadoc.builder().text((String) null).build());
  }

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
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("Is @E0.", RawExpr.of("x + 1")));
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
  void codeSpanThatCannotBeWrittenIsRejected() {
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("@S0", "a{"));
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("@S0", "a}{"));
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("@S0", "a */ b"));
    assertThrows(IllegalArgumentException.class, () -> Javadoc.of("@S0", "C:\\users"));
    assertEquals("{@code {a}}", Javadoc.of("@S0", "{a}").body(CTX));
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
  void appendRejectsARawTextDoc() {
    assertThrows(
        IllegalStateException.class, () -> Javadoc.of("Head.").append(new Javadoc("raw text")));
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
  void protoCommentEscapesInlineTagOpener() {
    assertEquals("&#123;@link X}", Javadoc.protoComment("{@link X}").body(CTX));
  }

  @Test
  void blankProtoCommentIsNotPresent() {
    assertFalse(Javadoc.protoComment("  \n ").present());
    assertFalse(Javadoc.empty().lineBreak().paragraph().present());
    assertTrue(Javadoc.protoComment("x").present());
  }

  @Test
  void rawJavadocCannotBeExtendedOrMixed() {
    assertThrows(IllegalStateException.class, () -> new Javadoc("raw").sentence("More."));
    assertThrows(
        IllegalArgumentException.class, () -> new Javadoc("raw", List.of(new Javadoc.Text("x"))));
  }
}
