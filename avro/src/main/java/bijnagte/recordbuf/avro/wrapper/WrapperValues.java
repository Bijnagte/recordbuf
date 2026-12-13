package bijnagte.recordbuf.avro.wrapper;

import bijnagte.recordbuf.avro.ExactMicros;
import bijnagte.recordbuf.runtime.Bytes;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.jspecify.annotations.Nullable;

/**
 * The value conversions of a wrapper's indexed accessors.
 *
 * <p>The {@code put} side reads what an Avro reader produces: {@code Utf8} or {@code String},
 * {@code ByteBuffer}, {@link GenericData.Array}, and for a logical type either the converted value
 * (when the reader's {@code SpecificData} has the conversion) or its base {@code int}, {@code long}
 * or {@code String}. The {@code get} side hands Avro its base representation: a logical value as
 * its {@code int} or {@code long}, bytes as a fresh {@code ByteBuffer}, and a repeated or map value
 * as a fresh mutable container.
 */
public final class WrapperValues {

  private static final long MICROS_PER_SECOND = 1_000_000L;

  private WrapperValues() {}

  // ---- put inputs ----

  /**
   * A string from a {@code Utf8}, {@code String} or any other {@link CharSequence}.
   *
   * @param value the value Avro handed over
   * @return its text
   * @throws IllegalArgumentException when the value is not a character sequence
   */
  public static String string(Object value) {
    if (value instanceof String text) {
      return text;
    }
    if (value instanceof CharSequence sequence) {
      return sequence.toString();
    }
    throw unsupported(value, "a string");
  }

  /**
   * Converts a value that may be absent (the null branch of a union).
   *
   * @param value the value Avro handed over, or {@code null}
   * @param convert the conversion of a present value
   * @param <T> the converted type
   * @return the converted value, or {@code null} for {@code null}
   */
  public static <T> @Nullable T orNull(@Nullable Object value, Function<Object, T> convert) {
    return value == null ? null : convert.apply(value);
  }

  /**
   * Bytes from a {@code ByteBuffer} (its remaining bytes, without moving its position), a {@code
   * byte[]} or a {@link Bytes}.
   *
   * @param value the value Avro handed over
   * @return the bytes
   * @throws IllegalArgumentException when the value is none of those
   */
  public static Bytes bytes(Object value) {
    return switch (value) {
      case Bytes bytes -> bytes;
      case ByteBuffer buffer -> {
        // A buffer over a whole array (what a decoder reads) is copied once, by Bytes.
        if (buffer.hasArray()
            && buffer.arrayOffset() == 0
            && buffer.position() == 0
            && buffer.remaining() == buffer.array().length) {
          yield Bytes.of(buffer.array());
        }
        byte[] copy = new byte[buffer.remaining()];
        buffer.duplicate().get(copy);
        yield Bytes.of(copy);
      }
      case byte[] array -> Bytes.of(array);
      default -> throw unsupported(value, "bytes");
    };
  }

  /**
   * The elements of an Avro array or any collection, each converted, in a new mutable list.
   *
   * @param value the {@link GenericData.Array} or collection Avro handed over
   * @param element the conversion of one element
   * @param <T> the converted element type
   * @return the new list
   * @throws IllegalArgumentException when the value is not a collection
   */
  public static <T> List<T> list(Object value, Function<Object, T> element) {
    if (!(value instanceof Collection<?> collection)) {
      throw unsupported(value, "a list");
    }
    List<T> converted = new ArrayList<>(collection.size());
    for (Object item : collection) {
      converted.add(element.apply(item));
    }
    return converted;
  }

  /**
   * The entries of an Avro map, converted, in a new mutable map that keeps the source order.
   *
   * @param value the map Avro handed over
   * @param key the conversion of one key
   * @param entry the conversion of one value
   * @param <K> the converted key type
   * @param <V> the converted value type
   * @return the new map
   * @throws IllegalArgumentException when the value is not a map
   */
  public static <K, V> Map<K, V> map(
      Object value, Function<Object, K> key, Function<Object, V> entry) {
    if (!(value instanceof Map<?, ?> source)) {
      throw unsupported(value, "a map");
    }
    Map<K, V> converted = new LinkedHashMap<>();
    for (Map.Entry<?, ?> item : source.entrySet()) {
      converted.put(key.apply(item.getKey()), entry.apply(item.getValue()));
    }
    return converted;
  }

  /**
   * An instant from an {@link Instant} or from epoch microseconds.
   *
   * @param value the value Avro handed over
   * @return the instant
   * @throws IllegalArgumentException when the value is neither
   */
  public static Instant instant(Object value) {
    return switch (value) {
      case Instant instant -> instant;
      case Long micros ->
          Instant.ofEpochSecond(
              Math.floorDiv(micros, MICROS_PER_SECOND),
              Math.floorMod(micros, MICROS_PER_SECOND) * 1_000L);
      default -> throw unsupported(value, "an instant");
    };
  }

  /**
   * A date from a {@link LocalDate} or from days since the epoch.
   *
   * @param value the value Avro handed over
   * @return the date
   * @throws IllegalArgumentException when the value is neither
   */
  public static LocalDate localDate(Object value) {
    return switch (value) {
      case LocalDate date -> date;
      case Integer days -> LocalDate.ofEpochDay(days);
      default -> throw unsupported(value, "a date");
    };
  }

  /**
   * A time of day from a {@link LocalTime} or from microseconds since midnight.
   *
   * @param value the value Avro handed over
   * @return the time
   * @throws IllegalArgumentException when the value is neither
   */
  public static LocalTime localTime(Object value) {
    return switch (value) {
      case LocalTime time -> time;
      case Long micros -> LocalTime.ofNanoOfDay(micros * 1_000L);
      default -> throw unsupported(value, "a time");
    };
  }

  /**
   * A local date-time from a {@link LocalDateTime} or from microseconds since the local epoch.
   *
   * @param value the value Avro handed over
   * @return the date-time
   * @throws IllegalArgumentException when the value is neither
   */
  public static LocalDateTime localDateTime(Object value) {
    return switch (value) {
      case LocalDateTime dateTime -> dateTime;
      case Long micros ->
          LocalDateTime.ofEpochSecond(
              Math.floorDiv(micros, MICROS_PER_SECOND),
              (int) (Math.floorMod(micros, MICROS_PER_SECOND) * 1_000L),
              ZoneOffset.UTC);
      default -> throw unsupported(value, "a date-time");
    };
  }

  /**
   * A UUID from a {@link UUID} or from its string form.
   *
   * @param value the value Avro handed over
   * @return the UUID
   * @throws IllegalArgumentException when the value is neither
   */
  public static UUID uuid(Object value) {
    return switch (value) {
      case UUID uuid -> uuid;
      case CharSequence text -> UUID.fromString(text.toString());
      default -> throw unsupported(value, "a UUID");
    };
  }

  // ---- logical values as their base representation ----

  /**
   * Epoch microseconds of an instant, dropping any sub-microsecond digits: what Avro's own {@code
   * timestamp-micros} conversion writes for a well-known {@code Timestamp}.
   *
   * @param instant the instant
   * @return the microseconds since the epoch
   * @throws ArithmeticException when they do not fit a {@code long}
   */
  public static long timestampMicros(Instant instant) {
    return Math.addExact(
        Math.multiplyExact(instant.getEpochSecond(), MICROS_PER_SECOND),
        instant.getNano() / 1_000L);
  }

  /**
   * Epoch microseconds of an instant that must have no sub-microsecond digits.
   *
   * @param instant the instant
   * @return the microseconds since the epoch
   * @throws IllegalArgumentException when it has sub-microsecond digits
   */
  public static long instantMicros(Instant instant) {
    ExactMicros.instant(instant);
    return timestampMicros(instant);
  }

  /**
   * Days since the epoch of a date.
   *
   * @param date the date
   * @return the epoch day
   */
  public static int epochDay(LocalDate date) {
    return Math.toIntExact(date.toEpochDay());
  }

  /**
   * Microseconds since midnight of a time that must have no sub-microsecond digits.
   *
   * @param time the time
   * @return the microseconds of the day
   * @throws IllegalArgumentException when it has sub-microsecond digits
   */
  public static long timeMicros(LocalTime time) {
    ExactMicros.time(time);
    return time.toNanoOfDay() / 1_000L;
  }

  /**
   * Microseconds since the local epoch of a date-time that must have no sub-microsecond digits.
   *
   * @param dateTime the date-time
   * @return the microseconds since {@code 1970-01-01T00:00}
   * @throws IllegalArgumentException when it has sub-microsecond digits
   */
  @SuppressWarnings("JavaLocalDateTimeGetNano") // the sub-second digits, added to the seconds
  public static long dateTimeMicros(LocalDateTime dateTime) {
    ExactMicros.dateTime(dateTime);
    return Math.addExact(
        Math.multiplyExact(dateTime.toEpochSecond(ZoneOffset.UTC), MICROS_PER_SECOND),
        dateTime.getNano() / 1_000L);
  }

  // ---- get outputs ----

  /**
   * A bytes value as a new {@code ByteBuffer} over a copy of its content. A reader reusing an
   * instance reads {@code bytes} into the old buffer's array, so a buffer over the record's own
   * array would corrupt the record.
   *
   * @param bytes the bytes
   * @return a buffer the caller may overwrite
   */
  public static ByteBuffer byteBuffer(Bytes bytes) {
    return ByteBuffer.wrap(bytes.toByteArray().clone());
  }

  /**
   * A new mutable Avro array of the values, each converted to its Avro form. A reader reusing an
   * instance clears the collection {@code get} returned, so it must not be the record's own.
   *
   * @param values the record's elements
   * @param arraySchema the array schema of the field
   * @param toAvro the conversion of one element to its Avro form
   * @param <T> the record's element type
   * @return the new array
   */
  public static <T> GenericData.Array<Object> copyList(
      Collection<? extends T> values, Schema arraySchema, Function<? super T, ?> toAvro) {
    GenericData.Array<Object> copy = new GenericData.Array<>(values.size(), arraySchema);
    for (T value : values) {
      copy.add(toAvro.apply(value));
    }
    return copy;
  }

  /**
   * A new mutable Avro array of the values, which are already in their Avro form.
   *
   * @param values the record's elements
   * @param arraySchema the array schema of the field
   * @return the new array
   */
  public static GenericData.Array<Object> copyList(Collection<?> values, Schema arraySchema) {
    return copyList(values, arraySchema, Function.identity());
  }

  /**
   * A new mutable map of the entries, each key and value converted to its Avro form. A reader
   * reusing an instance clears the map {@code get} returned, so it must not be the record's own.
   *
   * @param source the record's map
   * @param toAvroKey the conversion of one key to its Avro string
   * @param toAvroValue the conversion of one value to its Avro form
   * @param <K> the record's key type
   * @param <V> the record's value type
   * @return the new map, in the source order
   */
  public static <K, V> Map<String, Object> copyMap(
      Map<K, V> source, Function<? super K, String> toAvroKey, Function<? super V, ?> toAvroValue) {
    Map<String, Object> copy = new LinkedHashMap<>();
    for (Map.Entry<K, V> entry : source.entrySet()) {
      copy.put(toAvroKey.apply(entry.getKey()), toAvroValue.apply(entry.getValue()));
    }
    return copy;
  }

  /**
   * A new mutable map of the entries, whose values are already in their Avro form.
   *
   * @param source the record's string-keyed map
   * @return the new map, in the source order
   */
  public static Map<String, Object> copyMap(Map<String, ?> source) {
    return copyMap(source, Function.identity(), Function.identity());
  }

  private static IllegalArgumentException unsupported(Object value, String expected) {
    return new IllegalArgumentException(
        "cannot read " + value.getClass().getName() + " as " + expected);
  }
}
