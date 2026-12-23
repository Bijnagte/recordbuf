package bijnagte.recordbuf.avro.wrapper;

import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import bijnagte.recordbuf.runtime.format.FormatRegistry;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.avro.AvroTypeException;
import org.apache.avro.Schema;
import org.apache.avro.io.Encoder;
import org.apache.avro.io.ResolvingDecoder;

/**
 * The shared shapes of a wrapper's custom coders, written to an Avro {@link Encoder} and read from
 * a {@link ResolvingDecoder}. Each {@code write} method calls the encoder exactly as Avro's generic
 * writer does for the same schema, so its Avro binary and Avro JSON are identical. Each {@code
 * read} method uses the decoder's read methods and, for a record, its field order, so promotions,
 * defaults and a writer's different field order resolve through the decoder.
 *
 * <p>The methods cover the bare type, which is what a map value or a oneof-wrapper branch may be; a
 * generated coder wraps the {@code null}-first union {@code [null, X]} of an optional value itself,
 * and reads its branch with {@link #readNullFirstBranch}.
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
    List<UnknownField> fields = unknown.requireNumbers().fields();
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
    long first = in.readArrayStart();
    if (first <= 0) {
      return UnknownFields.empty();
    }
    List<UnknownField> fields = new ArrayList<>();
    for (long n = first; n > 0; n = in.arrayNext()) {
      for (long i = 0; i < n; i++) {
        fields.add(readUnknownField(in));
      }
    }
    return UnknownFields.of(fields);
  }

  private static UnknownField readUnknownField(ResolvingDecoder in) throws IOException {
    int number = 0;
    WireType wireType = WireType.VARINT;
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

  // ---- bytes ----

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
}
