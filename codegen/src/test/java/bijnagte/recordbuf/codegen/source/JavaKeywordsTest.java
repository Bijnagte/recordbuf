package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** {@link JavaKeywords}: reserved words get an underscore, contextual keywords pass through. */
class JavaKeywordsTest {

  @Test
  void reservedWordsAndLiteralsAreReserved() {
    for (String word : new String[] {"class", "default", "goto", "true", "null", "_"}) {
      assertTrue(JavaKeywords.isReserved(word), word);
    }
  }

  @Test
  void contextualKeywordsAndOrdinaryNamesAreNot() {
    for (String word : new String[] {"var", "yield", "record", "sealed", "permits", "getPet"}) {
      assertFalse(JavaKeywords.isReserved(word), word);
    }
  }

  @Test
  void fiveContextualKeywordsCannotNameAType() {
    for (String word : new String[] {"var", "yield", "record", "sealed", "permits"}) {
      assertTrue(JavaKeywords.isRestrictedTypeName(word), word);
    }
    for (String word : new String[] {"when", "module", "Record", "class", "Pet"}) {
      assertFalse(JavaKeywords.isRestrictedTypeName(word), word);
    }
  }

  @Test
  void safeAppendsAnUnderscoreOnlyWhenNeeded() {
    assertEquals("new_", JavaKeywords.safe("new"));
    assertEquals("getPet", JavaKeywords.safe("getPet"));
  }
}
