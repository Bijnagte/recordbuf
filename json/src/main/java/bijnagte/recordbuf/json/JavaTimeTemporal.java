package bijnagte.recordbuf.json;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;

/**
 * The (de)serializers of the {@code Timestamp} and {@code Duration} fields of a generated record,
 * which holds them as {@link Instant} and {@link Duration}. Each is ISO 8601 text, what {@link
 * Instant#toString()} and {@link Duration#toString()} give, and nothing else reads. The proto3 JSON
 * mapping, with its {@code 1.5s} durations, is what the generated {@code Interop} is for.
 *
 * <p>Jackson instantiates (de)serializers through no-arg constructors, so each is a public class
 * with one.
 */
public final class JavaTimeTemporal {

  private JavaTimeTemporal() {}

  /** Serializes an {@link Instant} as an RFC 3339 / ISO 8601 string. */
  public static final class InstantIsoSerializer extends ValueSerializer<Instant> {
    public InstantIsoSerializer() {}

    @Override
    public Class<Instant> handledType() {
      return Instant.class;
    }

    @Override
    public void serialize(Instant value, JsonGenerator gen, SerializationContext serializers) {
      gen.writeString(value.toString());
    }
  }

  /** Reads an {@link Instant} from an RFC 3339 / ISO 8601 string. */
  public static final class InstantIsoDeserializer extends ValueDeserializer<Instant> {
    public InstantIsoDeserializer() {}

    @Override
    public Class<Instant> handledType() {
      return Instant.class;
    }

    @Override
    public Instant deserialize(JsonParser p, DeserializationContext ctxt) {
      return p.hasToken(JsonToken.VALUE_STRING)
          ? parseIsoInstant(p.getString())
          : (Instant) ctxt.handleUnexpectedToken(Instant.class, p);
    }
  }

  /** Serializes a {@link Duration} as an ISO 8601 duration string ({@code PT3661S}). */
  public static final class DurationIsoSerializer extends ValueSerializer<Duration> {
    public DurationIsoSerializer() {}

    @Override
    public Class<Duration> handledType() {
      return Duration.class;
    }

    @Override
    public void serialize(Duration value, JsonGenerator gen, SerializationContext serializers) {
      gen.writeString(value.toString());
    }
  }

  /** Reads a {@link Duration} from an ISO 8601 duration string. */
  public static final class DurationIsoDeserializer extends ValueDeserializer<Duration> {
    public DurationIsoDeserializer() {}

    @Override
    public Class<Duration> handledType() {
      return Duration.class;
    }

    @Override
    public Duration deserialize(JsonParser p, DeserializationContext ctxt) {
      return p.hasToken(JsonToken.VALUE_STRING)
          ? Duration.parse(p.getString())
          : (Duration) ctxt.handleUnexpectedToken(Duration.class, p);
    }
  }

  /** Instant's first / last year, which {@code OffsetDateTime} (years ±999,999,999) cannot hold. */
  private static final Pattern EDGE_YEAR = Pattern.compile("([+-])1000000000(-.*)");

  /** One Gregorian cycle: the calendar repeats exactly every 400 years (146,097 days). */
  private static final long CYCLE_SECONDS = 146_097L * 86_400L;

  /**
   * Parse an ISO 8601 / RFC 3339 instant. {@link Instant#toString()} renders Instant's first and
   * last year ({@code ±1000000000}), but the JDK's ISO parser rejects those years; such a text is
   * parsed one 400-year cycle toward zero and shifted back by exactly that cycle, so every {@link
   * Instant} the serializer writes reads back unchanged.
   */
  static Instant parseIsoInstant(String text) {
    try {
      return Instant.from(OffsetDateTime.parse(text));
    } catch (DateTimeParseException e) {
      Matcher edge = EDGE_YEAR.matcher(text);
      if (!edge.matches()) {
        throw e;
      }
      boolean negative = edge.group(1).equals("-");
      Instant shifted =
          Instant.from(
              OffsetDateTime.parse((negative ? "-999999600" : "+999999600") + edge.group(2)));
      return negative ? shifted.minusSeconds(CYCLE_SECONDS) : shifted.plusSeconds(CYCLE_SECONDS);
    }
  }
}
