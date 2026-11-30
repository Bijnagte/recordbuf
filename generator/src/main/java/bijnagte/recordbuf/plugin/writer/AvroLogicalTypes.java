package bijnagte.recordbuf.plugin.writer;

import org.jspecify.annotations.Nullable;

/**
 * The mapping of a {@code recordbuf.java_type} format field to an Avro logical type, on by default
 * and switched off with {@code recordbuf.avro_logical_types = false} or the {@code
 * avro_logical_types=off} plugin parameter, when every format field is a plain nullable string.
 *
 * <p>Only types an Avro logical type holds without loss of meaning are mapped: {@code LocalDate}
 * ({@code date}), {@code LocalTime} ({@code time-micros}), {@code LocalDateTime} ({@code
 * local-timestamp-micros}), {@code Instant} ({@code timestamp-micros}) and {@code UUID} ({@code
 * uuid}). {@code OffsetDateTime} and {@code ZonedDateTime} would lose their offset or zone, {@code
 * Duration} and {@code Period} have no matching logical type, and {@code decimal} needs a fixed
 * precision and scale a {@code BigDecimal} does not have, so those stay strings. The micros types
 * hold fewer digits than the Java types, so the converter fails on a value with sub-microsecond
 * digits instead of rounding it.
 */
public final class AvroLogicalTypes {

  /**
   * The Avro schema fragment of one logical type, and the runtime check its converter applies.
   *
   * @param schema the schema JSON of the underlying type and its {@code logicalType}
   * @param exactMicros the {@code ExactMicros} method that guards precision, or null for a type
   *     that loses none
   */
  record Mapping(String schema, @Nullable String exactMicros) {}

  private AvroLogicalTypes() {}

  /** The mapping for a format field's Java type, or {@code null} when it stays a string. */
  static @Nullable Mapping of(String javaType) {
    return switch (javaType) {
      case "java.time.LocalDate" ->
          new Mapping("{\"type\":\"int\",\"logicalType\":\"date\"}", null);
      case "java.time.LocalTime" ->
          new Mapping("{\"type\":\"long\",\"logicalType\":\"time-micros\"}", "time");
      case "java.time.LocalDateTime" ->
          new Mapping("{\"type\":\"long\",\"logicalType\":\"local-timestamp-micros\"}", "dateTime");
      case "java.time.Instant" ->
          new Mapping("{\"type\":\"long\",\"logicalType\":\"timestamp-micros\"}", "instant");
      case "java.util.UUID" -> new Mapping("{\"type\":\"string\",\"logicalType\":\"uuid\"}", null);
      default -> null;
    };
  }
}
