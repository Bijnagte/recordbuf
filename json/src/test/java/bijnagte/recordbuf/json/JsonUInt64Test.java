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
 * The {@code UInt64Value} pair: the signed bits a record holds render as the unsigned decimal value
 * (the upper half of the range does not fit a signed {@code long}), and reading it back yields the
 * same bits. Pinned per field (as the generator emits it), deliberately NOT auto-registered — a
 * bare {@code Long} field must stay signed.
 */
class JsonUInt64Test {

  /** A generated-record-style component: the pair pinned per field, as the generator emits it. */
  record Pinned(
      @JsonSerialize(using = JsonUInt64.Serializer.class)
          @JsonDeserialize(using = JsonUInt64.Deserializer.class)
          @Nullable Long bits) {}

  /** An un-annotated component: proves the pair does not leak into plain int64 fields. */
  record Plain(@Nullable Long bits) {}

  private static final JsonMapper MAPPER = new JsonMapper();

  @Test
  void theUpperHalfOfTheRangeRendersUnsigned() {
    // -1L holds the bits of 18446744073709551615; Long.MIN_VALUE holds 2^63.
    assertEquals("{\"bits\":18446744073709551615}", MAPPER.writeValueAsString(new Pinned(-1L)));
    assertEquals(
        "{\"bits\":9223372036854775808}", MAPPER.writeValueAsString(new Pinned(Long.MIN_VALUE)));
    assertEquals("{\"bits\":0}", MAPPER.writeValueAsString(new Pinned(0L)));
    assertEquals(
        "{\"bits\":9223372036854775807}", MAPPER.writeValueAsString(new Pinned(Long.MAX_VALUE)));
  }

  @Test
  void readsNumbersAndStringsBackIntoTheSameBits() {
    assertEquals(-1L, MAPPER.readValue("{\"bits\":18446744073709551615}", Pinned.class).bits());
    assertEquals(
        Long.MIN_VALUE,
        MAPPER.readValue("{\"bits\":\"9223372036854775808\"}", Pinned.class).bits());
    assertEquals(
        Long.MAX_VALUE,
        MAPPER.readValue("{\"bits\":\"9223372036854775807\"}", Pinned.class).bits());
    assertEquals(0L, MAPPER.readValue("{\"bits\":0}", Pinned.class).bits());
  }

  @Test
  void rejectsNegativeAndOutOfRangeValues() {
    assertThrows(JacksonException.class, () -> MAPPER.readValue("{\"bits\":-1}", Pinned.class));
    assertThrows(
        JacksonException.class,
        () -> MAPPER.readValue("{\"bits\":18446744073709551616}", Pinned.class));
    assertThrows(JacksonException.class, () -> MAPPER.readValue("{\"bits\":\"-1\"}", Pinned.class));
    assertThrows(
        JacksonException.class,
        () -> MAPPER.readValue("{\"bits\":\"18446744073709551616\"}", Pinned.class));
    assertThrows(
        JacksonException.class, () -> MAPPER.readValue("{\"bits\":\"abc\"}", Pinned.class));
    // A fractional number is not an integer at all.
    assertThrows(JacksonException.class, () -> MAPPER.readValue("{\"bits\":1.5}", Pinned.class));
  }

  @Test
  void jsonNullStaysNull() {
    assertNull(MAPPER.readValue("{\"bits\":null}", Pinned.class).bits());
  }

  @Test
  void withoutTheAnnotationsALongFieldStillRendersSigned() {
    assertEquals("{\"bits\":-1}", MAPPER.writeValueAsString(new Plain(-1L)));
  }
}
