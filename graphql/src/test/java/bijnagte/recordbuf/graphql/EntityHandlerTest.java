package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EntityHandlerTest {

  record Holder(Object id) {}

  private static Object parse(Class<?> keyType, Object value) {
    return EntityHandler.loaded(Holder.class, "id", keyType).readKey(Map.of("id", value));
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

  record PetId(String id) {}

  @Test
  void aScalarHandlerHasItsOneKeyField() {
    EntityHandler<Holder> handler = EntityHandler.loaded(Holder.class, "id", String.class);

    assertEquals("id", handler.keyField());
    assertEquals(List.of("id"), handler.keyFields());
  }

  @Test
  void aViewHandlerConvertsTheKeyFieldsIntoTheViewAndNormalizesIt() {
    PetId normalized = new PetId("normalized");
    EntityHandler<Holder> handler =
        EntityHandler.loadedByView(Holder.class, List.of("id"), PetId.class, key -> normalized);

    assertEquals(normalized, handler.readKey(Map.of("id", "p1")));
  }

  @Test
  void aViewHandlerParsesASingleLeafViewWithJackson() {
    EntityHandler<Holder> handler =
        EntityHandler.loadedByView(Holder.class, List.of("id"), PetId.class, key -> key);

    assertEquals(new PetId("p1"), handler.readKey(Map.of("id", "p1")));
    assertThrows(RuntimeException.class, () -> handler.readKey(Map.of("id", Map.of("nested", 1))));
  }

  record AnimalId(String tenantId, String id) {}

  @Test
  void aViewHandlerReadsEveryKeyFieldOfARepresentationAndIgnoresTheRest() {
    EntityHandler<Holder> handler =
        EntityHandler.loadedByView(
            Holder.class, List.of("tenantId", "id"), AnimalId.class, key -> key);

    assertEquals("tenantId id", handler.keyField());
    assertEquals(
        new AnimalId("t1", "a1"),
        handler.readKey(Map.of("__typename", "Animal", "tenantId", "t1", "id", "a1")));
  }
}
