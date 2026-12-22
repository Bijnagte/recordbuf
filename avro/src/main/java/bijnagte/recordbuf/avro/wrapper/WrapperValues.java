package bijnagte.recordbuf.avro.wrapper;

import bijnagte.recordbuf.avro.ExactMicros;
import bijnagte.recordbuf.avro.UnknownFieldsAvro;
import bijnagte.recordbuf.avro.wkt.WktAvroBridge;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.UnknownFields;
import java.nio.ByteBuffer;
import java.time.Duration;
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
import java.util.function.Supplier;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.IndexedRecord;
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
  private static final long NANOS_PER_SECOND = 1_000_000_000L;

  private static final int DURATION_SECONDS = 0;
  private static final int DURATION_NANOS = 1;

  private static final int ENVELOPE_FORMAT = 0;
  private static final int ENVELOPE_CONTENT_TYPE = 1;
  private static final int ENVELOPE_PAYLOAD = 2;

  private static final int PAIR_KEY = 0;
  private static final int PAIR_VALUE = 1;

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
   * The entries of an Avro array of key and value records (a map whose key is not a string),
   * converted, in a new mutable map that keeps the array order. A later pair with the same key
   * wins.
   *
   * @param value the array Avro handed over, of records with a key and a value field
   * @param key the conversion of one key
   * @param entry the conversion of one value
   * @param <K> the converted key type
   * @param <V> the converted value type
   * @return the new map
   * @throws IllegalArgumentException when the value is not a collection of records
   */
  public static <K, V> Map<K, V> pairs(
      Object value, Function<Object, K> key, Function<Object, V> entry) {
    if (!(value instanceof Collection<?> collection)) {
      throw unsupported(value, "a list of pairs");
    }
    Map<K, V> converted = new LinkedHashMap<>();
    for (Object item : collection) {
      if (!(item instanceof IndexedRecord pair)) {
        throw unsupported(item, "a pair record");
      }
      converted.put(key.apply(pair.get(PAIR_KEY)), entry.apply(pair.get(PAIR_VALUE)));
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
   * Parses a schema constant of a generated class. Generated code calls this, not one of Avro's
   * parsers, because Avro moved them between versions: {@link Schema.Parser} is the one every
   * version has.
   *
   * @param json the schema, in pieces under the class-file limit of a string constant
   * @return the schema
   */
  public static Schema parseSchema(String... json) {
    return new Schema.Parser().parse(String.join("", json));
  }

  /**
   * The first constant of an enum: the proto3 default a record component without presence stands
   * for when it holds no constant.
   *
   * @param values the enum's constants, in declaration order
   * @param <E> the enum type
   * @return the first constant
   */
  public static <E extends Enum<E>> E firstConstant(E[] values) {
    return values[0];
  }

  /**
   * The enum constant whose name is {@code name}, or the first constant when none has that name:
   * the fallback the record's {@code forNumber} gives an undefined number, so an unknown name
   * converts instead of failing. The first constant of a proto3 enum is its zero default.
   *
   * @param values the enum's constants, in declaration order
   * @param name the name Avro handed over
   * @param <E> the enum type
   * @return the constant
   */
  public static <E extends Enum<E>> E enumByName(E[] values, String name) {
    for (E constant : values) {
      if (constant.name().equals(name)) {
        return constant;
      }
    }
    return values[0];
  }

  /**
   * A duration from a {@link Duration} or from a record with {@code seconds} and {@code nanos}
   * fields, such as the generated {@code Duration} carrier or a {@code GenericData.Record}.
   *
   * @param value the value Avro handed over
   * @return the duration
   * @throws IllegalArgumentException when the value is neither
   */
  public static Duration duration(Object value) {
    return switch (value) {
      case Duration duration -> duration;
      case IndexedRecord record ->
          Duration.ofSeconds(
              ((Number) record.get(DURATION_SECONDS)).longValue(),
              ((Number) record.get(DURATION_NANOS)).longValue() % NANOS_PER_SECOND);
      default -> throw unsupported(value, "a duration");
    };
  }

  /**
   * The {@code Empty} value from an {@link Empty} or from the empty record carrying it.
   *
   * @param value the value Avro handed over
   * @return the shared {@code Empty} value
   * @throws IllegalArgumentException when the value is neither
   */
  public static Empty empty(Object value) {
    if (value instanceof Empty || value instanceof IndexedRecord) {
      return Empty.instance();
    }
    throw unsupported(value, "an Empty");
  }

  /**
   * A {@code FieldMask} from its comma-joined paths; a {@code null} datum is the empty mask.
   *
   * @param value the value Avro handed over: a {@link CharSequence}, or {@code null}
   * @return the mask
   */
  public static FieldMask fieldMask(@Nullable Object value) {
    return FieldMask.of(WktAvroBridge.fieldMaskFromAvro(value == null ? null : value.toString()));
  }

  /**
   * A dynamic well-known type envelope from a {@link DynamicEnvelope} or from a record with {@code
   * format}, {@code contentType} and {@code payload} fields.
   *
   * @param value the value Avro handed over
   * @return the envelope
   * @throws IllegalArgumentException when the value is neither
   */
  public static DynamicEnvelope envelope(Object value) {
    return switch (value) {
      case DynamicEnvelope envelope -> envelope;
      case IndexedRecord record ->
          new DynamicEnvelope(
              string(record.get(ENVELOPE_FORMAT)),
              string(record.get(ENVELOPE_CONTENT_TYPE)),
              string(record.get(ENVELOPE_PAYLOAD)));
      default -> throw unsupported(value, "an envelope");
    };
  }

  /**
   * The record a nested message's datum stands for: the record itself, its wrapper, or any indexed
   * record (a {@code GenericData.Record} a generic reader produced) whose fields are put into a new
   * wrapper by name.
   *
   * @param datum the value Avro handed over
   * @param recordType the recordbuf record class
   * @param wrapperType the generated wrapper class of the record
   * @param newWrapper the wrapper's no-argument constructor
   * @param <R> the record type
   * @param <W> the wrapper type
   * @return the record
   * @throws IllegalArgumentException when the value is none of those
   */
  public static <R, W extends RecordWrapper<R, ?>> R recordOf(
      Object datum, Class<R> recordType, Class<W> wrapperType, Supplier<W> newWrapper) {
    if (recordType.isInstance(datum)) {
      return recordType.cast(datum);
    }
    if (wrapperType.isInstance(datum)) {
      return wrapperType.cast(datum).record();
    }
    if (!(datum instanceof IndexedRecord source)) {
      throw unsupported(datum, "a " + recordType.getSimpleName());
    }
    W wrapper = newWrapper.get();
    for (Schema.Field field : wrapper.getSchema().getFields()) {
      Schema.Field theirs = source.getSchema().getField(field.name());
      if (theirs != null) {
        wrapper.put(field.pos(), source.get(theirs.pos()));
      }
    }
    return wrapper.record();
  }

  /**
   * The unknown fields from a collection of {@code RecordbufUnknownField} entry records.
   *
   * @param value the collection Avro handed over
   * @return the carrier, with its own copy of every value
   * @throws IllegalArgumentException when the value is not a collection of records
   */
  public static UnknownFields unknownFields(Object value) {
    if (!(value instanceof Collection<?> collection)) {
      throw unsupported(value, "a list of unknown fields");
    }
    List<IndexedRecord> entries = new ArrayList<>(collection.size());
    for (Object item : collection) {
      if (!(item instanceof IndexedRecord entry)) {
        throw unsupported(item, "an unknown-field entry");
      }
      entries.add(entry);
    }
    return UnknownFieldsAvro.fromAvro(entries);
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
      case Long micros -> instant(micros.longValue());
      default -> throw unsupported(value, "an instant");
    };
  }

  /**
   * An instant from epoch microseconds, without boxing; what a decoder that has just read the long
   * calls.
   *
   * @param micros microseconds since the epoch
   * @return the instant
   */
  public static Instant instant(long micros) {
    return Instant.ofEpochSecond(
        Math.floorDiv(micros, MICROS_PER_SECOND),
        Math.floorMod(micros, MICROS_PER_SECOND) * 1_000L);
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
      case Integer days -> localDate(days.intValue());
      default -> throw unsupported(value, "a date");
    };
  }

  /**
   * A date from days since the epoch, without boxing.
   *
   * @param days days since the epoch
   * @return the date
   */
  public static LocalDate localDate(int days) {
    return LocalDate.ofEpochDay(days);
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
      case Long micros -> localTime(micros.longValue());
      default -> throw unsupported(value, "a time");
    };
  }

  /**
   * A time of day from microseconds since midnight, without boxing.
   *
   * @param micros microseconds since midnight
   * @return the time
   */
  public static LocalTime localTime(long micros) {
    return LocalTime.ofNanoOfDay(micros * 1_000L);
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
      case Long micros -> localDateTime(micros.longValue());
      default -> throw unsupported(value, "a date-time");
    };
  }

  /**
   * A local date-time from microseconds since the local epoch, without boxing.
   *
   * @param micros microseconds since the local epoch
   * @return the date-time
   */
  public static LocalDateTime localDateTime(long micros) {
    return LocalDateTime.ofEpochSecond(
        Math.floorDiv(micros, MICROS_PER_SECOND),
        (int) (Math.floorMod(micros, MICROS_PER_SECOND) * 1_000L),
        ZoneOffset.UTC);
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
