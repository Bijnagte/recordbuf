package bijnagte.recordbuf.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code UInt32Value} pair: the signed bits a record holds render as the unsigned decimal
 * value, and reading it back yields the same bits. Pinned per field (as the generator emits it),
 * deliberately NOT auto-registered — a bare {@code Integer} field must stay signed.
 */
class JsonUInt32Test {

  /** A generated-record-style component: the pair pinned per field, as the generator emits it. */
  record Pinned(
      @JsonSerialize(using = JsonUInt32.Serializer.class)
          @JsonDeserialize(using = JsonUInt32.Deserializer.class)
          @Nullable Integer bits) {}

  /** An un-annotated component: proves the pair does not leak into plain int32 fields. */
  record Plain(@Nullable Integer bits) {}

  private static final JsonMapper MAPPER = new JsonMapper();

  @Test
  void theUpperHalfOfTheRangeRendersUnsigned() {
    // -1 holds the bits of 4294967295; -65536 holds 0xFFFF0000.
    assertEquals("{\"bits\":4294967295}", MAPPER.writeValueAsString(new Pinned(-1)));
    assertEquals("{\"bits\":4294901760}", MAPPER.writeValueAsString(new Pinned(-65536)));
    assertEquals("{\"bits\":0}", MAPPER.writeValueAsString(new Pinned(0)));
    assertEquals("{\"bits\":2147483647}", MAPPER.writeValueAsString(new Pinned(Integer.MAX_VALUE)));
  }

  @Test
  void readsNumbersAndStringsBackIntoTheSameBits() {
    assertEquals(-1, MAPPER.readValue("{\"bits\":4294967295}", Pinned.class).bits());
    assertEquals(-65536, MAPPER.readValue("{\"bits\":\"4294901760\"}", Pinned.class).bits());
    assertEquals(
        Integer.MAX_VALUE, MAPPER.readValue("{\"bits\":\"2147483647\"}", Pinned.class).bits());
  }

  @Test
  void rejectsNegativeAndOutOfRangeValues() {
    assertThrows(JacksonException.class, () -> MAPPER.readValue("{\"bits\":-1}", Pinned.class));
    assertThrows(
        JacksonException.class, () -> MAPPER.readValue("{\"bits\":4294967296}", Pinned.class));
    assertThrows(JacksonException.class, () -> MAPPER.readValue("{\"bits\":\"-1\"}", Pinned.class));
    assertThrows(
        JacksonException.class, () -> MAPPER.readValue("{\"bits\":\"abc\"}", Pinned.class));
  }

  @Test
  void jsonNullStaysNull() {
    assertNull(MAPPER.readValue("{\"bits\":null}", Pinned.class).bits());
  }

  @Test
  void withoutTheAnnotationsAnIntegerFieldStillRendersSigned() {
    assertEquals("{\"bits\":-1}", MAPPER.writeValueAsString(new Plain(-1)));
  }
}
