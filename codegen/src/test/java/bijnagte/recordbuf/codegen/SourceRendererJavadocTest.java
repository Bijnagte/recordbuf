package bijnagte.recordbuf.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Javadoc emission on the {@link SourceRenderer} level: a {@code Javadoc} block is emitted as a
 * clean block comment (no {@code <pre>}/{@code <code>} protobuf boilerplate) with only the
 * HTML-significant characters {@code & / < / >} escaped at render time. A bare {@code @} in the
 * comment body stays intact, matching recordbuf's clean-output style.
 *
 * <p>Proto source comments come from {@code source_code_info} and are raw text; nothing in the
 * model is HTML-escaped, so the escaping must land in the renderer.
 *
 * <p>A segment {@link Javadoc} renders through {@link SourceRenderer#javadoc(Javadoc,
 * ResolutionContext)}, and the file's collect pass gathers its type links, so a linked type is
 * imported or qualified by the same collision rule as a type in code.
 */
class SourceRendererJavadocTest {

  private static final String PKG = "a.b";
  private static final ResolutionContext CTX = new ResolutionContext(PKG, Set.of());
  private static final TypeRef.Named PET = TypeRef.named("c.d", "Pet");

  @Test
  void noOpForNullOrBlankCommentReturnsEmpty() {
    assertTrue(SourceRenderer.javadoc(null).isBlank(), "null raw renders nothing");
    assertTrue(SourceRenderer.javadoc("   \n\t  ").isBlank(), "blank raw renders nothing");
  }

  @Test
  void emitsMultilineBlockComment() {
    String out = SourceRenderer.javadoc("Line one.\nLine two.");
    assertTrue(out.startsWith("/**"), "block opens with /**");
    assertTrue(out.contains(" * Line one."), "first content line prefixed ' * '");
    assertTrue(out.contains(" * Line two."), "second content line prefixed ' * '");
    assertTrue(out.trim().endsWith("*/"), "block closed by */");
  }

  @Test
  void escapesHtmlSignificantCharacters() {
    String out =
        SourceRenderer.javadoc(
            "See <tag> and & ampersand, plus @NotNull stays bare; &amp; becomes &amp;amp;.");
    assertTrue(out.contains("&lt;tag&gt;"), "angle brackets escape to &lt;/&gt;");
    assertFalse(out.contains("<tag>"), "raw <tag> must be escaped");
    assertTrue(out.contains("&amp;"), "bare & escapes to &amp;");
    assertFalse(out.contains("& amp"), "raw ' & ' must be escaped");
    assertTrue(out.contains("@NotNull"), "bare @ is left intact");
    assertTrue(out.contains("&amp;amp;"), "a source '&amp;' becomes '&amp;amp;'");
  }

  @Test
  void emptyLineInSourceCommentRendersAsStar() {
    String out = SourceRenderer.javadoc("First.\n\nSecond.");
    assertTrue(out.contains(" *\n"), "a blank source line renders as ' *'");
    assertTrue(out.contains(" * First."), "first line still renders its text");
    assertTrue(out.contains(" * Second."), "second line still renders its text");
  }

  @Test
  void trimsLeadingAndTrailingBlankLines() {
    String out = SourceRenderer.javadoc("\n\nFirst\n  Second  \n");
    assertTrue(out.startsWith("/**"), "leading blank lines trimmed; block opens with /**");
    assertFalse(out.trim().endsWith("  */"), "trailing blank lines trimmed");
  }

  @Test
  void emitsAtZeroIndentFormattingIsTheFormattersJob() {
    // The renderer no longer indents Javadoc (or anything else): it emits at column 0 and a
    // formatter (GJF in production) owns the whitespace layout, including Javadoc alignment. So a
    // Javadoc block has no leading whitespace regardless of nesting -- the renderer owns structure
    // only.
    String out = SourceRenderer.javadoc("Nested");
    assertTrue(out.startsWith("/**"), "block opens at column 0, no leading indent");
    assertTrue(out.contains(" * Nested"), "content line prefixed ' * ' at column 0");
    assertFalse(out.startsWith(" "), "no leading whitespace -- formatting is the formatter's job");
  }

  @Test
  void escapeHtmlIsIdempotentForUnaffectedChars() {
    assertEquals("hello", SourceRenderer.escapeHtml("hello"));
    assertEquals("@Nullable", SourceRenderer.escapeHtml("@Nullable"));
    assertEquals("a.b.c", SourceRenderer.escapeHtml("a.b.c"));
  }

  @Test
  void escapeHtmlHandlesAllThreeSpecialChars() {
    assertTrue(SourceRenderer.escapeHtml("a & b").equals("a &amp; b"));
    assertTrue(SourceRenderer.escapeHtml("a < b").equals("a &lt; b"));
    assertTrue(SourceRenderer.escapeHtml("a > b").equals("a &gt; b"));
  }

  // The bare-@ ordering and @Deprecated-on-its-own-line tests from the original JavadocEmissionTest
  // tested JavaWriter.line() behavior (raw text line emission), not the Javadoc block-comment
  // renderer. Since those are not Javadoc-block-concerns and SourceRenderer renders via Type nodes
  // (not raw line emission), they do not need a SourceRenderer equivalent.

  // --- segment docs ---

  private static String render(ClassSpec c) {
    return SourceRenderer.render(new JavaFile(PKG, Javadoc.empty(), c, new TypeCollector(PKG)));
  }

  @Test
  void linkedTypeIsImported() {
    String out =
        render(ClassSpec.named("Codec").javadoc(Javadoc.of("Decodes a @T0.", PET)).build());

    assertTrue(out.contains("import c.d.Pet;\n"), out);
    assertTrue(out.contains(" * Decodes a {@link Pet}.\n"), out);
  }

  @Test
  void linkedTypeSharingAShortNameWithACodeTypeIsQualifiedLikeIt() {
    String out =
        render(
            ClassSpec.named("Codec")
                .javadoc(Javadoc.of("Decodes a @T0.", PET))
                .field(Component.type(TypeRef.named("e.f", "Pet"), "other").build())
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
            ClassSpec.named("Codec")
                .field(
                    Component.named("int", "size")
                        .javadoc(Javadoc.of("Counts @T0.", TypeRef.named("x.y", "Field")))
                        .build())
                .method(
                    Method.named("run")
                        .javadoc(Javadoc.of("Runs @T0.", TypeRef.named("x.y", "Job")))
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
            new JavaFile(
                PKG,
                Javadoc.empty(),
                RecordSpec.named(self).javadoc(Javadoc.of("A @T0.", self)).build(),
                new TypeCollector(PKG)));

    assertFalse(out.contains("import "), out);
    assertTrue(out.contains(" * A {@link Pet}.\n"), out);
  }

  @Test
  void docOnlyTypeChangesNoOtherTypesResolution() {
    ClassSpec.Builder plain =
        ClassSpec.named("Codec")
            .field(Component.type(TypeRef.named("java.util", "List"), "items").build())
            .field(Component.type(TypeRef.named("x.y", "Map"), "index").build());
    String without = render(plain.build());
    String with = render(plain.javadoc(Javadoc.of("Links @T0.", PET)).build());

    String withoutDocOrImport =
        with.replace("import c.d.Pet;\n", "").replace("/**\n * Links {@link Pet}.\n*/\n", "");
    assertEquals(without, withoutDocOrImport);
  }

  @Test
  void segmentDocFramesLinesParagraphsAndBlockTags() {
    Javadoc doc =
        Javadoc.of("One.")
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
  void protoCommentWithoutSpecialCharactersRendersLikeTheRawText() {
    for (String comment :
        List.of(
            "Plain.",
            "  Leading and trailing.  \n",
            "Line one.\n\nLine three, with <tag> & a mid-line @ sign.",
            " Indented first line.\n   second line\n")) {
      assertEquals(
          SourceRenderer.javadoc(new Javadoc(comment), CTX),
          SourceRenderer.javadoc(Javadoc.protoComment(comment), CTX),
          comment);
    }
  }

  @Test
  void protoCommentEscapesWhatWouldBreakTheBlock() {
    String out =
        SourceRenderer.javadoc(
            Javadoc.protoComment("see a */ b, C:\\users\n  @deprecated old\n{@link Missing}"), CTX);

    assertEquals(
        "/**\n * see a *&#47; b, C:&#92;users\n *   &#64;deprecated old\n * &#123;@link Missing}\n*/",
        out);
  }

  @Test
  void rawDocRendersThroughTheContextEntryPointUnchanged() {
    assertEquals(
        SourceRenderer.javadoc("a < b"), SourceRenderer.javadoc(new Javadoc("a < b"), CTX));
    assertEquals("", SourceRenderer.javadoc(Javadoc.empty(), CTX));
  }
}
