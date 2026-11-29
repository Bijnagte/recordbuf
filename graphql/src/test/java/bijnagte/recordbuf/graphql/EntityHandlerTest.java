package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigInteger;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EntityHandlerTest {

  record Holder(Object id) {}

  private static Object parse(Class<?> keyType, Object value) {
    return EntityHandler.loaded(Holder.class, "id", keyType).parseKey(value);
  }

  @Test
  void stringKeyKeepsTheText() {
    assertEquals("abc", parse(String.class, "abc"));
  }

  @Test
  void integerKeyParsesNumbersAndNumericStrings() {
    assertEquals(7, parse(Integer.class, 7));
    assertEquals(7, parse(Integer.class, "7"));
    assertEquals(7, parse(Integer.class, 7L));
  }

  @Test
  void longKeyParsesBigIntegersWithinRange() {
    assertEquals(Long.MIN_VALUE, parse(Long.class, BigInteger.valueOf(Long.MIN_VALUE)));
  }

  @Test
  void numericKeyOutOfRangeIsRejected() {
    assertThrows(ArithmeticException.class, () -> parse(Integer.class, 1L << 40));
    assertThrows(IllegalArgumentException.class, () -> parse(Long.class, "abc"));
    assertThrows(IllegalArgumentException.class, () -> parse(Long.class, true));
  }

  @Test
  void booleanKeyParsesBooleansAndStrictStrings() {
    assertEquals(true, parse(Boolean.class, true));
    assertEquals(false, parse(Boolean.class, "false"));
    assertThrows(IllegalArgumentException.class, () -> parse(Boolean.class, "yes"));
  }

  @Test
  void formatKeyGoesThroughTheFormatRegistry() {
    UUID id = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    assertEquals(id, parse(UUID.class, id.toString()));
  }
}
