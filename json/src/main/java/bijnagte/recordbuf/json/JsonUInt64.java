package bijnagte.recordbuf.json;

import java.math.BigInteger;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;

/**
 * The proto3 JSON mapping for {@code google.protobuf.UInt64Value}: an unsigned 64-bit value,
 * rendered as the decimal number {@code 0}..{@code 18446744073709551615} — never the signed {@code
 * int64} bit pattern the record holds it as. The record keeps a {@code Long} (the Java type the
 * generator maps the wrapper to), so the pair re-interprets the bits: on write the bits as an
 * unsigned decimal (the upper half of the range does not fit a signed {@code long}, so the number
 * is written as a {@link BigInteger}), on read a {@code 0}..{@code 18446744073709551615} number (or
 * its string form, as the proto3 JSON mapping accepts) wrapped back into a {@code long}.
 *
 * <p>The twin of {@link JsonUInt32} for the 64-bit form: pinned per field through the
 * {@code @JsonSerialize} / {@code @JsonDeserialize} pair the generator emits on a {@code
 * UInt64Value} field, and deliberately NOT auto-registered in the {@link RecordbufJsonModule} —
 * registering it against {@link Long} would also change every {@code int64} field on the classpath.
 */
public final class JsonUInt64 {

  /** The largest value an unsigned 64-bit field holds: {@code 2^64 - 1}. */
  static final BigInteger MAX_UINT64 = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);

  private static final BigInteger TWO_64 = BigInteger.ONE.shiftLeft(64);

  private JsonUInt64() {}

  /**
   * Renders the unsigned value — for the upper half of the range (the negative bit patterns) the
   * decimal does not fit a signed {@code long}, so the number is written through a {@link
   * BigInteger}: {@code -1L} writes {@code 18446744073709551615}, never {@code -1}.
   */
  public static final class Serializer extends ValueSerializer<Long> {
    /** Creates the serializer. */
    public Serializer() {}

    @Override
    public Class<Long> handledType() {
      return Long.class;
    }

    @Override
    public void serialize(Long value, JsonGenerator gen, SerializationContext serializers) {
      gen.writeNumber(unsigned(value));
    }
  }

  /**
   * Reads an unsigned 64-bit value from a JSON number (or string, as the proto3 mapping accepts) in
   * {@code 0}..{@code 18446744073709551615}, wrapping it back into a {@code long}. The number form
   * is read through {@link JsonParser#getBigIntegerValue} so the upper half of the range survives;
   * JSON {@code null} keeps Jackson's null handling (the record's compact constructor applies the
   * field's presence default).
   */
  public static final class Deserializer extends ValueDeserializer<Long> {
    /** Creates the deserializer. */
    public Deserializer() {}

    @Override
    public Class<Long> handledType() {
      return Long.class;
    }

    @Override
    public Long deserialize(JsonParser p, DeserializationContext ctxt) {
      if (p.hasToken(JsonToken.VALUE_NUMBER_INT)) {
        BigInteger value = p.getBigIntegerValue();
        if (value.signum() < 0 || value.compareTo(MAX_UINT64) > 0) {
          throw ctxt.weirdNumberException(
              value.longValue(),
              Long.class,
              "out of the unsigned 64-bit range 0..18446744073709551615");
        }
        // The same bit-pattern wrap as the string form below: the range check above
        // guarantees the value fits in 64 bits, so longValue() is the lossless
        // low-64-bits read — 18446744073709551615 comes back as -1L.
        return value.longValue();
      }
      if (p.hasToken(JsonToken.VALUE_STRING)) {
        String text = p.getString();
        try {
          // The unsigned parse is the standard-library idiom: it accepts exactly
          // 0..18446744073709551615 and wraps it into the long bit pattern, so
          // 18446744073709551615 comes back as -1L.
          return Long.parseUnsignedLong(text);
        } catch (NumberFormatException e) {
          throw ctxt.weirdStringException(text, Long.class, "not an unsigned 64-bit integer");
        }
      }
      return (Long) ctxt.handleUnexpectedToken(Long.class, p);
    }
  }

  /** The bits, interpreted unsigned: a negative bit pattern is {@code value + 2^64}. */
  private static BigInteger unsigned(long value) {
    if (value >= 0) {
      return BigInteger.valueOf(value);
    }
    return BigInteger.valueOf(value).add(TWO_64);
  }
}
