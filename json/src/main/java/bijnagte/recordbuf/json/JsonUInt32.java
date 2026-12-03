package bijnagte.recordbuf.json;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;

/**
 * The proto3 JSON mapping for {@code google.protobuf.UInt32Value}: an unsigned 32-bit value,
 * rendered as the decimal number {@code 0}..{@code 4294967295} — never the signed {@code int32} bit
 * pattern the record holds it as. The record keeps an {@code Integer} (the Java type the generator
 * maps the wrapper to), so the pair re-interprets the bits: on write {@code value & 0xFFFFFFFFL},
 * on read a {@code 0}..{@code 4294967295} number (or its string form, as the proto3 JSON mapping
 * accepts) masked back into an {@code int}.
 *
 * <p>This is the one 32-bit form the Jackson JSON surface renders unsigned; plain {@code uint32} /
 * {@code fixed32} scalars stay signed bit patterns (see the JSON surface in the strategy). It is
 * therefore wired per field, through the {@code @JsonSerialize} / {@code @JsonDeserialize} pair the
 * generator emits on a {@code UInt32Value} field, and deliberately NOT auto-registered in the
 * {@link RecordbufJsonModule} — registering it against {@link Integer} would also change every
 * {@code int32} field on the classpath.
 */
public final class JsonUInt32 {

  /** The largest value an unsigned 32-bit field holds: {@code 2^32 - 1}. */
  static final long MAX_UINT32 = 0xFFFFFFFFL;

  private JsonUInt32() {}

  /**
   * Renders the unsigned value with {@link Integer#toUnsignedLong} — the standard-library idiom for
   * "the bits, interpreted unsigned": {@code -1} writes {@code 4294967295}, never {@code -1}.
   */
  public static final class Serializer extends ValueSerializer<Integer> {
    /** Creates the serializer. */
    public Serializer() {}

    @Override
    public Class<Integer> handledType() {
      return Integer.class;
    }

    @Override
    public void serialize(Integer value, JsonGenerator gen, SerializationContext serializers) {
      gen.writeNumber(Integer.toUnsignedLong(value));
    }
  }

  /**
   * Reads an unsigned 32-bit value from a JSON number (or string, as the proto3 mapping accepts) in
   * {@code 0}..{@code 4294967295}, masking it back into an {@code int}. JSON {@code null} keeps
   * Jackson's null handling (the record's compact constructor applies the field's presence
   * default).
   */
  public static final class Deserializer extends ValueDeserializer<Integer> {
    /** Creates the deserializer. */
    public Deserializer() {}

    @Override
    public Class<Integer> handledType() {
      return Integer.class;
    }

    @Override
    public Integer deserialize(JsonParser p, DeserializationContext ctxt) {
      if (p.hasToken(JsonToken.VALUE_NUMBER_INT)) {
        return readUnsigned(p.getLongValue(), ctxt);
      }
      if (p.hasToken(JsonToken.VALUE_STRING)) {
        String text = p.getString();
        try {
          // The unsigned parse is the standard-library idiom: it accepts exactly
          // 0..4294967295 and wraps it into the int bit pattern, so 4294967295 comes back as -1.
          return Integer.parseUnsignedInt(text);
        } catch (NumberFormatException e) {
          throw ctxt.weirdStringException(text, Integer.class, "not an unsigned 32-bit integer");
        }
      }
      return (Integer) ctxt.handleUnexpectedToken(Integer.class, p);
    }
  }

  /** The range check shared by the number form (the string form is checked by parseUnsignedInt). */
  private static int readUnsigned(long value, DeserializationContext ctxt) {
    if (value < 0 || value > MAX_UINT32) {
      throw ctxt.weirdNumberException(
          value, Integer.class, "out of the unsigned 32-bit range 0..4294967295");
    }
    return (int) value;
  }
}
