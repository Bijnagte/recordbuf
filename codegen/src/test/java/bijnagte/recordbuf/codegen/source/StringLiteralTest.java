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
  void aLiteralReferencesNoTypes() {
    assertTrue(new StringLiteral("x").referencedTypes().isEmpty());
  }

  @Test
  void aLiteralIsATemplateArgument() {
    RawExpr call = RawExpr.of("wiring.type(@0)", new StringLiteral("Pet"));

    assertEquals("wiring.type(\"Pet\")", call.render(CTX));
  }
}
