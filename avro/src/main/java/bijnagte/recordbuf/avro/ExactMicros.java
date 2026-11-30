package bijnagte.recordbuf.avro;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.jspecify.annotations.Nullable;

/**
 * The precision guard of the opt-in Avro logical types. Avro's {@code time-micros}, {@code
 * timestamp-micros} and {@code local-timestamp-micros} hold whole microseconds, while {@link
 * LocalTime}, {@link Instant} and {@link LocalDateTime} hold nanoseconds. Converting a value with
 * sub-microsecond digits would silently round it, so these methods throw instead. A {@code null}
 * (an absent field) passes through.
 */
// The check is the nanosecond-of-second field alone, by design: a value is exact when its
// sub-microsecond digits are zero, whatever its seconds are.
@SuppressWarnings({
  "JavaInstantGetSecondsGetNano",
  "JavaLocalTimeGetNano",
  "JavaLocalDateTimeGetNano"
})
public final class ExactMicros {

  private ExactMicros() {}

  /**
   * Returns {@code value}, which must have no sub-microsecond digits.
   *
   * @throws IllegalArgumentException when it does
   */
  public static @Nullable Instant instant(@Nullable Instant value) {
    if (value != null) {
      require(value.getNano(), value);
    }
    return value;
  }

  /**
   * Returns {@code value}, which must have no sub-microsecond digits.
   *
   * @throws IllegalArgumentException when it does
   */
  public static @Nullable LocalTime time(@Nullable LocalTime value) {
    if (value != null) {
      require(value.getNano(), value);
    }
    return value;
  }

  /**
   * Returns {@code value}, which must have no sub-microsecond digits.
   *
   * @throws IllegalArgumentException when it does
   */
  public static @Nullable LocalDateTime dateTime(@Nullable LocalDateTime value) {
    if (value != null) {
      require(value.getNano(), value);
    }
    return value;
  }

  private static void require(int nanos, Object value) {
    if (nanos % 1_000 != 0) {
      throw new IllegalArgumentException(
          value
              + " has sub-microsecond digits, which an Avro logical type cannot hold; truncate it"
              + " or turn avro_logical_types off");
    }
  }
}
