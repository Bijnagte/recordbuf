package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** {@link BinaryLiteral}: octal escapes for non-printable bytes, pieces joined with {@code +}. */
class BinaryLiteralTest {

  private static final ResolutionContext CTX = new ResolutionContext("p", Set.of());

  @Test
  void printableAsciiIsKeptAndQuotesAndBackslashesAreEscaped() {
    assertEquals("\"a\\\"b\\\\c\"", new BinaryLiteral("a\"b\\c").render(CTX));
  }

  @Test
  void everyOtherByteIsAnOctalEscape() {
    assertEquals("\"\\000\\012\\177\\377\"", new BinaryLiteral("\0\n\u007f\u00ff").render(CTX));
  }

  @Test
  void longDataIsSplitIntoPieces() {
    String rendered = new BinaryLiteral("x".repeat(100)).render(CTX);
    assertEquals(
        "\"" + "x".repeat(40) + "\" + \"" + "x".repeat(40) + "\" + \"" + "x".repeat(20) + "\"",
        rendered);
  }

  @Test
  void noDataIsAnEmptyString() {
    assertEquals("\"\"", new BinaryLiteral("").render(CTX));
  }

  @Test
  void aCharacterAboveAByteIsRejected() {
    assertThrows(IllegalArgumentException.class, () -> new BinaryLiteral("\u0100"));
  }

  @Test
  void aLiteralReferencesNoTypes() {
    assertTrue(new BinaryLiteral("x").referencedTypes().isEmpty());
  }
}
