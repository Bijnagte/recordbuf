package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Javadoc emission on the {@link SourceRenderer} level: a {@code Javadoc} block is emitted as a
 * clean block comment (no {@code <pre>}/{@code <code>} protobuf boilerplate) with only the
 * HTML-significant characters {@code & / < / >} escaped at render time. A bare {@code @} in the
 * comment body stays intact, matching recordbuf's clean-output style.
 *
 * <p>Proto source comments come from {@code source_code_info} and are raw text; nothing in the
 * model is HTML-escaped, so the escaping lands in the doc's segments at render time.
 *
 * <p>A {@link Javadoc} renders through {@link SourceRenderer#javadoc(Javadoc, ResolutionContext)},
 * and the file's collect pass gathers its type links, so a linked type is imported or qualified by
 * the same collision rule as a type in code.
 */
class SourceRendererJavadocTest {

  private static final String PKG = "a.b";
  private static final ResolutionContext CTX = new ResolutionContext(PKG, Set.of());
  private static final TypeRef.Named PET = TypeRef.named("c.d", "Pet");

  private static String comment(String text) {
    return SourceRenderer.javadoc(J.protoComment(text), CTX);
  }

  @Test
  void noOpForBlankCommentReturnsEmpty() {
    assertTrue(comment("").isBlank(), "empty comment renders nothing");
    assertTrue(comment("   \n\t  ").isBlank(), "blank comment renders nothing");
  }

  @Test
  void emitsMultilineBlockComment() {
    String out = comment("Line one.\nLine two.");
    assertTrue(out.startsWith("/**"), "block opens with /**");
    assertTrue(out.contains(" * Line one."), "first content line prefixed ' * '");
    assertTrue(out.contains(" * Line two."), "second content line prefixed ' * '");
    assertTrue(out.trim().endsWith("*/"), "block closed by */");
  }

  @Test
  void escapesHtmlSignificantCharacters() {
    String out =
        comment("See <tag> and & ampersand, plus @NotNull stays bare; &amp; becomes &amp;amp;.");
    assertTrue(out.contains("&lt;tag&gt;"), "angle brackets escape to &lt;/&gt;");
    assertFalse(out.contains("<tag>"), "raw <tag> must be escaped");
    assertTrue(out.contains("&amp;"), "bare & escapes to &amp;");
    assertFalse(out.contains("& amp"), "raw ' & ' must be escaped");
    assertTrue(out.contains("@NotNull"), "bare @ is left intact");
    assertTrue(out.contains("&amp;amp;"), "a source '&amp;' becomes '&amp;amp;'");
  }

  @Test
  void emptyLineInSourceCommentRendersAsStar() {
    String out = comment("First.\n\nSecond.");
    assertTrue(out.contains(" *\n"), "a blank source line renders as ' *'");
    assertTrue(out.contains(" * First."), "first line still renders its text");
    assertTrue(out.contains(" * Second."), "second line still renders its text");
  }

  @Test
  void trimsLeadingAndTrailingBlankLines() {
    String out = comment("\n\nFirst\n  Second  \n");
    assertTrue(out.startsWith("/**"), "leading blank lines trimmed; block opens with /**");
    assertFalse(out.trim().endsWith("  */"), "trailing blank lines trimmed");
  }

  @Test
  void emitsAtZeroIndentFormattingIsTheFormattersJob() {
    // The renderer no longer indents Javadoc (or anything else): it emits at column 0 and a
    // formatter (GJF in production) owns the whitespace layout, including Javadoc alignment. So a
    // Javadoc block has no leading whitespace regardless of nesting -- the renderer owns structure
    // only.
    String out = comment("Nested");
    assertTrue(out.startsWith("/**"), "block opens at column 0, no leading indent");
    assertTrue(out.contains(" * Nested"), "content line prefixed ' * ' at column 0");
    assertFalse(out.startsWith(" "), "no leading whitespace -- formatting is the formatter's job");
  }

  // The bare-@ ordering and @Deprecated-on-its-own-line tests from the original JavadocEmissionTest
  // tested JavaWriter.line() behavior (raw text line emission), not the Javadoc block-comment
  // renderer. Since those are not Javadoc-block-concerns and SourceRenderer renders via Type nodes
  // (not raw line emission), they do not need a SourceRenderer equivalent.

  // --- segment docs ---

  private static ClassSpec.Builder codec() {
    return J.classType(TypeRef.named("", "Codec"));
  }

  private static String render(ClassSpec c) {
    return SourceRenderer.render(J.javaFile(PKG, c, Set.of()));
  }

  @Test
  void linkedTypeIsImported() {
    String out = render(codec().javadoc(J.doc("Decodes a @T0.", PET)).build());

    assertTrue(out.contains("import c.d.Pet;\n"), out);
    assertTrue(out.contains(" * Decodes a {@link Pet}.\n"), out);
  }

  @Test
  void linkedTypeSharingAShortNameWithACodeTypeIsQualifiedLikeIt() {
    String out =
        render(
            codec()
                .javadoc(J.doc("Decodes a @T0.", PET))
                .field(J.field(TypeRef.named("e.f", "Pet"), "other").build())
                .build());

    assertFalse(out.contains("import c.d.Pet;"), out);
    assertFalse(out.contains("import e.f.Pet;"), out);
    assertTrue(out.contains(" * Decodes a {@link c.d.Pet}.\n"), out);
    assertTrue(out.contains("e.f.Pet other;"), out);
  }

  @Test
  void linksInMemberDocsAreCollected() {
    String out =
        render(
            codec()
                .field(
                    J.field(TypeRef.Primitive.INT, "size")
                        .javadoc(J.doc("Counts @T0.", TypeRef.named("x.y", "Field")))
                        .build())
                .method(
                    J.method("run")
                        .javadoc(J.doc("Runs @T0.", TypeRef.named("x.y", "Job")))
                        .build())
                .build());

    assertTrue(out.contains("import x.y.Field;"), out);
    assertTrue(out.contains("import x.y.Job;"), out);
    assertTrue(out.contains(" * Counts {@link Field}.\n"), out);
    assertTrue(out.contains(" * Runs {@link Job}.\n"), out);
  }

  @Test
  void selfLinkRendersTheShortNameWithNoImport() {
    TypeRef.Named self = TypeRef.named(PKG, "Pet");
    String out =
        SourceRenderer.render(
            J.javaFile(PKG, J.record(self).javadoc(J.doc("A @T0.", self)).build(), Set.of()));

    assertFalse(out.contains("import "), out);
    assertTrue(out.contains(" * A {@link Pet}.\n"), out);
  }

  @Test
  void docOnlyTypeChangesNoOtherTypesResolution() {
    ClassSpec.Builder plain =
        codec()
            .field(J.field(TypeRef.named("java.util", "List"), "items").build())
            .field(J.field(TypeRef.named("x.y", "Map"), "index").build());
    String without = render(plain.build());
    String with = render(plain.javadoc(J.doc("Links @T0.", PET)).build());

    String withoutDocOrImport =
        with.replace("import c.d.Pet;\n", "").replace("/**\n * Links {@link Pet}.\n*/\n", "");
    assertEquals(without, withoutDocOrImport);
  }

  @Test
  void segmentDocFramesLinesParagraphsAndBlockTags() {
    Javadoc doc =
        J.doc("One.")
            .lineBreak()
            .sentence("Two.")
            .paragraph()
            .sentence("Three.")
            .blockTag("throws", "@T0 on a null", PET);

    assertEquals(
        "/**\n * One.\n * Two.\n *\n * <p>Three.\n *\n * @throws {@link Pet} on a null\n*/",
        SourceRenderer.javadoc(doc, CTX));
  }

  @Test
  void protoCommentWithoutSpecialCharactersRendersAsItsText() {
    assertEquals("/**\n * Plain.\n*/", comment("Plain."));
    assertEquals("/**\n * Leading and trailing.\n*/", comment("  Leading and trailing.  \n"));
    assertEquals(
        "/**\n * Line one.\n *\n * Line three, with &lt;tag&gt; &amp; a mid-line @ sign.\n*/",
        comment("Line one.\n\nLine three, with <tag> & a mid-line @ sign."));
    assertEquals(
        "/**\n * Indented first line.\n *    second line\n*/",
        comment(" Indented first line.\n   second line\n"));
  }

  @Test
  void protoCommentEscapesWhatWouldBreakTheBlock() {
    String out = comment("see a */ b, C:\\users\n  @deprecated old\n{@link Missing}");

    assertEquals(
        "/**\n * see a *&#47; b, C:&#92;users\n *   &#64;deprecated old\n * &#123;@link Missing}\n*/",
        out);
  }

  @Test
  void emptyDocRendersNothing() {
    assertEquals("", SourceRenderer.javadoc(J.doc(""), CTX));
  }
}
