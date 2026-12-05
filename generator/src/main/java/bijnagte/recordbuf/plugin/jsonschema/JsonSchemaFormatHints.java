package bijnagte.recordbuf.plugin.jsonschema;

import java.time.DayOfWeek;
import java.time.Month;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON Schema keywords that describe the string form of a {@code recordbuf.java_type} format
 * field for the JDK types the runtime formats out of the box.
 *
 * <p>A hint is only emitted where it is valid for every value the format renders. {@code LocalTime}
 * and {@code LocalDateTime} have no offset, so the RFC 3339 {@code time} and {@code date-time}
 * formats would be wrong; {@code ZonedDateTime} renders a bracketed zone id that is not RFC 3339
 * either. Those, and any type this table does not know, stay a plain string. This is the only place
 * the plugin knows a Java type by name: records and codecs stay catalog-free.
 */
final class JsonSchemaFormatHints {

  private static final String INTEGER = "^-?[0-9]+$";
  private static final String DECIMAL = "^-?[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?$";

  private static final Map<String, String> FORMATS =
      Map.ofEntries(
          Map.entry("java.util.UUID", "uuid"),
          Map.entry("java.net.URI", "uri"),
          Map.entry("java.time.LocalDate", "date"),
          Map.entry("java.time.Instant", "date-time"),
          Map.entry("java.time.OffsetDateTime", "date-time"),
          Map.entry("java.time.Duration", "duration"),
          Map.entry("java.time.Period", "duration"),
          Map.entry("java.util.regex.Pattern", "regex"));

  private JsonSchemaFormatHints() {}

  /** Adds the hint for {@code javaType}, if the table has one, to a {@code type: string} schema. */
  static void apply(@Nullable String javaType, ObjectNode schema) {
    if (javaType == null) {
      return;
    }
    String format = FORMATS.get(javaType);
    if (format != null) {
      schema.put("format", format);
      return;
    }
    switch (javaType) {
      case "java.math.BigInteger" -> schema.put("pattern", INTEGER);
      case "java.math.BigDecimal" -> schema.put("pattern", DECIMAL);
      case "java.time.DayOfWeek" ->
          names(schema.putArray("enum"), Arrays.stream(DayOfWeek.values()).map(Enum::name));
      case "java.time.Month" ->
          names(schema.putArray("enum"), Arrays.stream(Month.values()).map(Enum::name));
      default -> {}
    }
  }

  private static void names(ArrayNode into, Stream<String> names) {
    names.forEach(into::add);
  }
}
