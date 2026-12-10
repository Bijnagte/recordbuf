package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The {@link StringLiteral} value: quoted, escaped, and usable as a {@link RawExpr} argument. */
class StringLiteralTest {

  private static final ResolutionContext CTX = new ResolutionContext("p", Set.of());

  @Test
  void plainTextIsQuoted() {
    assertEquals("\"Pet\"", new StringLiteral("Pet").render(CTX));
  }

  @Test
  void quotesBackslashesAndLineBreaksAreEscaped() {
    assertEquals("\"a\\\"b\\\\c\\nd\\re\\tf\"", new StringLiteral("a\"b\\c\nd\re\tf").render(CTX));
  }

  @Test
  void otherControlCharactersAreThreeDigitOctalEscapes() {
    // Three digits always: "\0" followed by "1" would read as "\01", a different character.
    assertEquals("\\0001\\007\\010\\037\\177", StringLiteral.escape("\0" + "1\007\b\037\177"));
  }

  @Test
  void backslashUIsEscapedAndNoUnicodeEscapeIsWritten() {
    assertEquals("\\\\u000a", StringLiteral.escape("\\u000a"));
  }

  @Test
  void formatCharactersAreUnicodeEscapes() {
    // RIGHT-TO-LEFT OVERRIDE, ZERO WIDTH SPACE, and the supplementary TAG LATIN SMALL LETTER A
    // written as its two escaped surrogates; ordinary non-ASCII text stays as it is.
    assertEquals(
        "a\\u202Eb\\u200Bc\\uDB40\\uDC61d\u00e9",
        StringLiteral.escape("a\u202Eb\u200Bc\uDB40\uDC61d\u00e9"));
    assertEquals("\\u2066", StringLiteral.escapeChar('\u2066'));
  }

  @Test
  void aFormatCharacterAfterABackslashStillGetsAnActiveUnicodeEscape() {
    // The text backslash is doubled, so the escape's backslash follows an even run and javac reads
    // it as a unicode escape (JLS 3.3).
    assertEquals("\\\\\\u202E", StringLiteral.escape("\\\u202E"));
  }

  @Test
  void charEscapeHandlesQuoteBackslashAndLineBreak() {
    assertEquals("\\'", StringLiteral.escapeChar('\''));
    assertEquals("\\\\", StringLiteral.escapeChar('\\'));
    assertEquals("\\n", StringLiteral.escapeChar('\n'));
    assertEquals("\\r", StringLiteral.escapeChar('\r'));
    assertEquals("\\t", StringLiteral.escapeChar('\t'));
    assertEquals("\\000", StringLiteral.escapeChar('\0'));
    assertEquals("\"", StringLiteral.escapeChar('"'));
    assertEquals(";", StringLiteral.escapeChar(';'));
  }

  @Test
  void aLiteralReferencesNoTypes() {
    assertTrue(new StringLiteral("x").referencedTypes().isEmpty());
  }

  @Test
  void aLiteralIsATemplateArgument() {
    RawExpr call = J.raw("wiring.type(@E0)", new StringLiteral("Pet"));

    assertEquals("wiring.type(\"Pet\")", call.render(CTX));
  }
}
