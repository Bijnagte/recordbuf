package bijnagte.recordbuf.avro.wrapper;

import bijnagte.recordbuf.avro.wkt.WktAvroBridge;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import bijnagte.recordbuf.runtime.format.FormatRegistry;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.avro.AvroTypeException;
import org.apache.avro.Schema;
import org.apache.avro.io.Encoder;
import org.apache.avro.io.ResolvingDecoder;
import org.jspecify.annotations.Nullable;

/**
 * The shared shapes of a wrapper's custom coders, written to an Avro {@link Encoder} and read from
 * a {@link ResolvingDecoder}. Each {@code write} method calls the encoder exactly as Avro's generic
 * writer does for the same schema, so its Avro binary and Avro JSON are identical. Each {@code
 * read} method uses the decoder's read methods and, for a record, its field order, so promotions,
 * defaults and a writer's different field order resolve through the decoder.
 *
 * <p>A {@code Nullable} method covers a {@code null}-first union {@code [null, X]}: it writes
 * branch 0 for an absent value and branch 1 for a present one, and reads the reader's branch. A
 * method without it covers the bare type, which is what a map value or a oneof-wrapper branch may
 * be.
 */
public final class WrapperWire {

  private static final int NULL_BRANCH = 0;
  private static final int VALUE_BRANCH = 1;

  /**
   * The branch of the unknown-field entry's {@code [null, long, bytes]} value the bridge writes.
   */
  private static final int UNKNOWN_BYTES_BRANCH = 2;

  private static final int UNKNOWN_NUMBER = 0;
  private static final int UNKNOWN_WIRE_TYPE = 1;
  private static final int UNKNOWN_VALUE = 2;

  private static final int ENVELOPE_FORMAT = 0;
  private static final int ENVELOPE_CONTENT_TYPE = 1;
  private static final int ENVELOPE_PAYLOAD = 2;

  private static final int DURATION_SECONDS = 0;
  private static final int DURATION_NANOS = 1;

  private static final long NANOS_PER_SECOND = 1_000_000_000L;

  private WrapperWire() {}

  // ---- the null-first union ----

  /**
   * Writes the branch of a {@code [null, X]} union: branch 0 and the null for an absent value, or
   * branch 1, after which the caller writes the value.
   *
   * @param out the encoder
   * @param present whether the value is present
   * @return {@code present}, so the caller writes the value when it is {@code true}
   * @throws IOException when the encoder fails
   */
  public static boolean writeNullFirstBranch(Encoder out, boolean present) throws IOException {
    if (present) {
      out.writeIndex(VALUE_BRANCH);
    } else {
      out.writeIndex(NULL_BRANCH);
      out.writeNull();
    }
    return present;
  }

  /**
   * Reads the branch of a {@code [null, X]} union, consuming the null of branch 0.
   *
   * @param in the decoder
   * @return whether the value is present, so the caller reads it when it is {@code true}
   * @throws IOException when the decoder fails
   * @throws AvroTypeException when the reader's branch is neither 0 nor 1
   */
  public static boolean readNullFirstBranch(ResolvingDecoder in) throws IOException {
    int branch = in.readIndex();
    if (branch == NULL_BRANCH) {
      in.readNull();
      return false;
    }
    if (branch == VALUE_BRANCH) {
      return true;
    }
    throw new AvroTypeException("expected a null-first union branch, got " + branch);
  }

  // ---- unknown fields ----

  /**
   * Writes the unknown-field array: one {@code RecordbufUnknownField} entry per captured field, as
   * {@code number}, {@code wireType} (the {@link WireType} name) and {@code value} (the bytes
   * branch, holding the field's exact post-tag bytes).
   *
   * @param out the encoder
   * @param unknown the record's carrier
   * @throws IOException when the encoder fails
   */
  public static void writeUnknownFields(Encoder out, UnknownFields unknown) throws IOException {
    List<UnknownField> fields = unknown.fields();
    out.writeArrayStart();
    out.setItemCount(fields.size());
    for (UnknownField field : fields) {
      out.startItem();
      out.writeInt(field.fieldNumber());
      out.writeString(field.wireType().name());
      out.writeIndex(UNKNOWN_BYTES_BRANCH);
      out.writeBytes(field.value());
    }
    out.writeArrayEnd();
  }

  /**
   * Reads the unknown-field array.
   *
   * @param in the decoder
   * @return the carrier, the shared empty one for an empty array
   * @throws IOException when the decoder fails
   * @throws IllegalArgumentException when an entry's value is not its bytes branch
   */
  public static UnknownFields readUnknownFields(ResolvingDecoder in) throws IOException {
    List<UnknownField> fields = new ArrayList<>();
    for (long n = in.readArrayStart(); n > 0; n = in.arrayNext()) {
      for (long i = 0; i < n; i++) {
        fields.add(readUnknownField(in));
      }
    }
    return UnknownFields.of(fields);
  }

  private static UnknownField readUnknownField(ResolvingDecoder in) throws IOException {
    int number = 0;
    WireType wireType = WireType.I32;
    byte[] value = new byte[0];
    for (Schema.Field field : in.readFieldOrder()) {
      switch (field.pos()) {
        case UNKNOWN_NUMBER -> number = in.readInt();
        case UNKNOWN_WIRE_TYPE -> wireType = WireType.valueOf(in.readString());
        case UNKNOWN_VALUE -> {
          if (in.readIndex() != UNKNOWN_BYTES_BRANCH) {
            throw new IllegalArgumentException(
                "an unknown field's value is not its bytes branch, which the bridge always writes");
          }
          ByteBuffer buffer = in.readBytes(null);
          value = new byte[buffer.remaining()];
          buffer.get(value);
        }
        default -> throw new AvroTypeException("unexpected unknown-field entry field " + field);
      }
    }
    return new UnknownField(number, wireType, value);
  }

  // ---- the dynamic well-known type envelope ----

  /**
   * Writes the envelope record: {@code format}, {@code contentType}, {@code payload}.
   *
   * @param out the encoder
   * @param envelope the envelope
   * @throws IOException when the encoder fails
   */
  public static void writeEnvelope(Encoder out, DynamicEnvelope envelope) throws IOException {
    out.writeString(envelope.format());
    out.writeString(envelope.contentType());
    out.writeString(envelope.payload());
  }

  /**
   * Writes the envelope under its {@code [null, envelope]} union.
   *
   * @param out the encoder
   * @param envelope the envelope, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   */
  public static void writeNullableEnvelope(Encoder out, @Nullable DynamicEnvelope envelope)
      throws IOException {
    if (envelope == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    writeEnvelope(out, envelope);
  }

  /**
   * Reads the envelope record. A field the writer lacks takes its schema default.
   *
   * @param in the decoder
   * @return the envelope
   * @throws IOException when the decoder fails
   */
  public static DynamicEnvelope readEnvelope(ResolvingDecoder in) throws IOException {
    String format = DynamicEnvelope.JSON;
    String contentType = "";
    String payload = "";
    for (Schema.Field field : in.readFieldOrder()) {
      switch (field.pos()) {
        case ENVELOPE_FORMAT -> format = in.readString();
        case ENVELOPE_CONTENT_TYPE -> contentType = in.readString();
        case ENVELOPE_PAYLOAD -> payload = in.readString();
        default -> throw new AvroTypeException("unexpected envelope field " + field);
      }
    }
    return new DynamicEnvelope(format, contentType, payload);
  }

  /**
   * Reads the envelope under its {@code [null, envelope]} union.
   *
   * @param in the decoder
   * @return the envelope, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable DynamicEnvelope readNullableEnvelope(ResolvingDecoder in)
      throws IOException {
    return readNullFirstBranch(in) ? readEnvelope(in) : null;
  }

  // ---- Duration ----

  /**
   * Writes a duration as the record {@code {seconds: long, nanos: int}}, with the floor pair {@code
   * toSeconds()} and {@code toNanosPart()}: {@code nanos} is never negative, so -1.5 s is seconds
   * -2 and nanos 500000000.
   *
   * @param out the encoder
   * @param duration the duration
   * @throws IOException when the encoder fails
   */
  public static void writeDuration(Encoder out, Duration duration) throws IOException {
    out.writeLong(duration.toSeconds());
    out.writeInt(duration.toNanosPart());
  }

  /**
   * Writes a duration under its {@code [null, Duration]} union.
   *
   * @param out the encoder
   * @param duration the duration, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   */
  public static void writeNullableDuration(Encoder out, @Nullable Duration duration)
      throws IOException {
    if (duration == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    writeDuration(out, duration);
  }

  /**
   * Reads the duration record, in whatever order the writer wrote its fields.
   *
   * @param in the decoder
   * @return the duration
   * @throws IOException when the decoder fails
   */
  public static Duration readDuration(ResolvingDecoder in) throws IOException {
    long seconds = 0;
    int nanos = 0;
    for (Schema.Field field : in.readFieldOrder()) {
      switch (field.pos()) {
        case DURATION_SECONDS -> seconds = in.readLong();
        case DURATION_NANOS -> nanos = in.readInt();
        default -> throw new AvroTypeException("unexpected duration field " + field);
      }
    }
    return Duration.ofSeconds(seconds, nanos % NANOS_PER_SECOND);
  }

  /**
   * Reads a duration under its {@code [null, Duration]} union.
   *
   * @param in the decoder
   * @return the duration, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Duration readNullableDuration(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? readDuration(in) : null;
  }

  // ---- Empty ----

  /**
   * Writes the {@code Empty} record, which has no fields and so writes nothing.
   *
   * @param out the encoder
   */
  public static void writeEmpty(Encoder out) {
    // The record has no fields: there is nothing to write.
  }

  /**
   * Writes {@code Empty} under its {@code [null, Empty]} union.
   *
   * @param out the encoder
   * @param empty the value, or {@code null} for an absent one
   * @throws IOException when the encoder fails
   */
  public static void writeNullableEmpty(Encoder out, @Nullable Empty empty) throws IOException {
    writeNullFirstBranch(out, empty != null);
  }

  /**
   * Reads the {@code Empty} record, consuming its (empty) field order.
   *
   * @param in the decoder
   * @return the shared {@code Empty} value
   * @throws IOException when the decoder fails
   */
  public static Empty readEmpty(ResolvingDecoder in) throws IOException {
    in.readFieldOrder();
    return Empty.instance();
  }

  /**
   * Reads {@code Empty} under its {@code [null, Empty]} union.
   *
   * @param in the decoder
   * @return the shared value, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Empty readNullableEmpty(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? readEmpty(in) : null;
  }

  // ---- Timestamp and logical-typed format fields ----

  /**
   * Writes a well-known {@code Timestamp} as a {@code [null, timestamp-micros]} union, dropping any
   * sub-microsecond digits as Avro's own conversion does.
   *
   * @param out the encoder
   * @param instant the timestamp, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   */
  public static void writeNullableTimestamp(Encoder out, @Nullable Instant instant)
      throws IOException {
    if (instant == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeLong(WrapperValues.timestampMicros(instant));
  }

  /**
   * Writes an {@link Instant} format field as a {@code [null, timestamp-micros]} union.
   *
   * @param out the encoder
   * @param instant the instant, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   * @throws IllegalArgumentException when the instant has sub-microsecond digits
   */
  public static void writeNullableInstant(Encoder out, @Nullable Instant instant)
      throws IOException {
    if (instant == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    long micros = WrapperValues.instantMicros(instant);
    writeNullFirstBranch(out, true);
    out.writeLong(micros);
  }

  /**
   * Reads a {@code [null, timestamp-micros]} union, for a well-known {@code Timestamp} and for an
   * {@link Instant} format field alike.
   *
   * @param in the decoder
   * @return the instant, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Instant readNullableInstant(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? WrapperValues.instant(in.readLong()) : null;
  }

  /**
   * Writes a {@link LocalDate} format field as a {@code [null, date]} union.
   *
   * @param out the encoder
   * @param date the date, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   */
  public static void writeNullableDate(Encoder out, @Nullable LocalDate date) throws IOException {
    if (date == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeInt(WrapperValues.epochDay(date));
  }

  /**
   * Reads a {@code [null, date]} union.
   *
   * @param in the decoder
   * @return the date, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable LocalDate readNullableDate(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? WrapperValues.localDate(in.readInt()) : null;
  }

  /**
   * Writes a {@link LocalTime} format field as a {@code [null, time-micros]} union.
   *
   * @param out the encoder
   * @param time the time, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   * @throws IllegalArgumentException when the time has sub-microsecond digits
   */
  public static void writeNullableTime(Encoder out, @Nullable LocalTime time) throws IOException {
    if (time == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    long micros = WrapperValues.timeMicros(time);
    writeNullFirstBranch(out, true);
    out.writeLong(micros);
  }

  /**
   * Reads a {@code [null, time-micros]} union.
   *
   * @param in the decoder
   * @return the time, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable LocalTime readNullableTime(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? WrapperValues.localTime(in.readLong()) : null;
  }

  /**
   * Writes a {@link LocalDateTime} format field as a {@code [null, local-timestamp-micros]} union.
   *
   * @param out the encoder
   * @param dateTime the date-time, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   * @throws IllegalArgumentException when the date-time has sub-microsecond digits
   */
  public static void writeNullableDateTime(Encoder out, @Nullable LocalDateTime dateTime)
      throws IOException {
    if (dateTime == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    long micros = WrapperValues.dateTimeMicros(dateTime);
    writeNullFirstBranch(out, true);
    out.writeLong(micros);
  }

  /**
   * Reads a {@code [null, local-timestamp-micros]} union.
   *
   * @param in the decoder
   * @return the date-time, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable LocalDateTime readNullableDateTime(ResolvingDecoder in)
      throws IOException {
    return readNullFirstBranch(in) ? WrapperValues.localDateTime(in.readLong()) : null;
  }

  /**
   * Writes a {@link UUID} format field as a {@code [null, uuid]} union.
   *
   * @param out the encoder
   * @param uuid the UUID, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   */
  public static void writeNullableUuid(Encoder out, @Nullable UUID uuid) throws IOException {
    if (uuid == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeString(uuid.toString());
  }

  /**
   * Reads a {@code [null, uuid]} union.
   *
   * @param in the decoder
   * @return the UUID, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable UUID readNullableUuid(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? UUID.fromString(in.readString()) : null;
  }

  // ---- format fields ----

  /**
   * Writes a format field as a {@code string}, formatted by the registry's format for its type.
   *
   * @param out the encoder
   * @param type the field's Java type
   * @param value the value
   * @param <T> the field's Java type
   * @throws IOException when the encoder fails
   */
  public static <T> void writeFormat(Encoder out, Class<T> type, T value) throws IOException {
    out.writeString(FormatRegistry.format(type).format(value));
  }

  /**
   * Writes a format field under a {@code [null, string]} union.
   *
   * @param out the encoder
   * @param type the field's Java type
   * @param value the value, or {@code null} for an absent one
   * @param <T> the field's Java type
   * @throws IOException when the encoder fails
   */
  public static <T> void writeNullableFormat(Encoder out, Class<T> type, @Nullable T value)
      throws IOException {
    if (value == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    writeFormat(out, type, value);
  }

  /**
   * Reads a format field's {@code string}, parsed by the registry's format for its type.
   *
   * @param in the decoder
   * @param type the field's Java type
   * @param <T> the field's Java type
   * @return the value
   * @throws IOException when the decoder fails
   */
  public static <T> T readFormat(ResolvingDecoder in, Class<T> type) throws IOException {
    return FormatRegistry.format(type).parse(in.readString());
  }

  /**
   * Reads a format field under a {@code [null, string]} union.
   *
   * @param in the decoder
   * @param type the field's Java type
   * @param <T> the field's Java type
   * @return the value, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static <T> @Nullable T readNullableFormat(ResolvingDecoder in, Class<T> type)
      throws IOException {
    return readNullFirstBranch(in) ? readFormat(in, type) : null;
  }

  // ---- FieldMask ----

  /**
   * Writes a {@code FieldMask} as a {@code [null, string]} union: the paths joined by commas, and
   * the null branch for an absent or empty mask.
   *
   * @param out the encoder
   * @param mask the mask, or {@code null} for an absent one
   * @throws IOException when the encoder fails
   */
  public static void writeNullableFieldMask(Encoder out, @Nullable FieldMask mask)
      throws IOException {
    String text = mask == null ? null : WktAvroBridge.fieldMaskToAvro(mask.paths());
    if (text == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeString(text);
  }

  /**
   * Reads a {@code FieldMask} under its {@code [null, string]} union.
   *
   * @param in the decoder
   * @return the mask, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable FieldMask readNullableFieldMask(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in)
        ? FieldMask.of(WktAvroBridge.fieldMaskFromAvro(in.readString()))
        : null;
  }

  /**
   * Reads a {@code FieldMask} under its {@code [null, string]} union as an element of a repeated
   * field: the null branch is the empty mask, as the record keeps it.
   *
   * @param in the decoder
   * @return the mask, empty for the null branch
   * @throws IOException when the decoder fails
   */
  public static FieldMask readFieldMaskOrEmpty(ResolvingDecoder in) throws IOException {
    FieldMask mask = readNullableFieldMask(in);
    return mask != null ? mask : FieldMask.empty();
  }

  // ---- bytes and the nullable wrapper unions ----

  /**
   * Writes a {@code bytes} value.
   *
   * @param out the encoder
   * @param bytes the bytes
   * @throws IOException when the encoder fails
   */
  public static void writeBytes(Encoder out, Bytes bytes) throws IOException {
    out.writeBytes(bytes.toByteArray());
  }

  /**
   * Reads a {@code bytes} value.
   *
   * @param in the decoder
   * @return the bytes, which own a copy of the content
   * @throws IOException when the decoder fails
   */
  public static Bytes readBytes(ResolvingDecoder in) throws IOException {
    return WrapperValues.bytes(in.readBytes(null));
  }

  /**
   * Writes bytes under a {@code [null, bytes]} union.
   *
   * @param out the encoder
   * @param bytes the bytes, or {@code null} for an absent value
   * @throws IOException when the encoder fails
   */
  public static void writeNullableBytes(Encoder out, @Nullable Bytes bytes) throws IOException {
    if (bytes == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    writeBytes(out, bytes);
  }

  /**
   * Reads bytes under a {@code [null, bytes]} union.
   *
   * @param in the decoder
   * @return the bytes, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Bytes readNullableBytes(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? readBytes(in) : null;
  }

  /**
   * Writes an {@code int} under a {@code [null, int]} union.
   *
   * @param out the encoder
   * @param value the value, or {@code null} for an absent one
   * @throws IOException when the encoder fails
   */
  public static void writeNullableInt(Encoder out, @Nullable Integer value) throws IOException {
    if (value == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeInt(value);
  }

  /**
   * Reads an {@code int} under a {@code [null, int]} union.
   *
   * @param in the decoder
   * @return the value, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Integer readNullableInt(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? in.readInt() : null;
  }

  /**
   * Writes a {@code long} under a {@code [null, long]} union.
   *
   * @param out the encoder
   * @param value the value, or {@code null} for an absent one
   * @throws IOException when the encoder fails
   */
  public static void writeNullableLong(Encoder out, @Nullable Long value) throws IOException {
    if (value == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeLong(value);
  }

  /**
   * Reads a {@code long} under a {@code [null, long]} union; a writer's {@code int} is promoted.
   *
   * @param in the decoder
   * @return the value, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Long readNullableLong(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? in.readLong() : null;
  }

  /**
   * Writes a {@code float} under a {@code [null, float]} union.
   *
   * @param out the encoder
   * @param value the value, or {@code null} for an absent one
   * @throws IOException when the encoder fails
   */
  public static void writeNullableFloat(Encoder out, @Nullable Float value) throws IOException {
    if (value == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeFloat(value);
  }

  /**
   * Reads a {@code float} under a {@code [null, float]} union.
   *
   * @param in the decoder
   * @return the value, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Float readNullableFloat(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? in.readFloat() : null;
  }

  /**
   * Writes a {@code double} under a {@code [null, double]} union.
   *
   * @param out the encoder
   * @param value the value, or {@code null} for an absent one
   * @throws IOException when the encoder fails
   */
  public static void writeNullableDouble(Encoder out, @Nullable Double value) throws IOException {
    if (value == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeDouble(value);
  }

  /**
   * Reads a {@code double} under a {@code [null, double]} union.
   *
   * @param in the decoder
   * @return the value, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Double readNullableDouble(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? in.readDouble() : null;
  }

  /**
   * Writes a {@code boolean} under a {@code [null, boolean]} union.
   *
   * @param out the encoder
   * @param value the value, or {@code null} for an absent one
   * @throws IOException when the encoder fails
   */
  public static void writeNullableBoolean(Encoder out, @Nullable Boolean value) throws IOException {
    if (value == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeBoolean(value);
  }

  /**
   * Reads a {@code boolean} under a {@code [null, boolean]} union.
   *
   * @param in the decoder
   * @return the value, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable Boolean readNullableBoolean(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? in.readBoolean() : null;
  }

  /**
   * Writes a {@code string} under a {@code [null, string]} union.
   *
   * @param out the encoder
   * @param value the value, or {@code null} for an absent one
   * @throws IOException when the encoder fails
   */
  public static void writeNullableString(Encoder out, @Nullable String value) throws IOException {
    if (value == null) {
      writeNullFirstBranch(out, false);
      return;
    }
    writeNullFirstBranch(out, true);
    out.writeString(value);
  }

  /**
   * Reads a {@code string} under a {@code [null, string]} union.
   *
   * @param in the decoder
   * @return the value, or {@code null} for the null branch
   * @throws IOException when the decoder fails
   */
  public static @Nullable String readNullableString(ResolvingDecoder in) throws IOException {
    return readNullFirstBranch(in) ? in.readString() : null;
  }
}
