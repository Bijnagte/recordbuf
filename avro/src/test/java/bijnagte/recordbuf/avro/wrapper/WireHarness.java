package bijnagte.recordbuf.avro.wrapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.Encoder;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.io.JsonEncoder;
import org.apache.avro.io.ResolvingDecoder;
import org.jspecify.annotations.Nullable;

/**
 * Test support: runs a wire helper and Avro's own {@link GenericDatumWriter} over the same schema
 * and datum, and decodes bytes through a {@link ResolvingDecoder}.
 */
final class WireHarness {

  /** A helper call that writes one value to an encoder. */
  @FunctionalInterface
  interface Write {
    void accept(Encoder out) throws IOException;
  }

  /** A helper call that reads one value from a resolving decoder. */
  @FunctionalInterface
  interface Read<T> {
    @Nullable T apply(ResolvingDecoder in) throws IOException;
  }

  private WireHarness() {}

  static Schema schema(String json) {
    return new Schema.Parser().parse(json);
  }

  /**
   * Asserts the helper writes the very bytes {@link GenericDatumWriter} writes for {@code datum}
   * under {@code schema}, in Avro binary and in Avro JSON.
   */
  static void assertSameAsGeneric(
      Schema schema, GenericData model, @Nullable Object datum, Write helper) throws IOException {
    assertArrayEquals(genericBinary(schema, model, datum), helperBinary(helper));
    assertEquals(
        new String(genericJson(schema, model, datum), StandardCharsets.UTF_8),
        new String(helperJson(schema, helper), StandardCharsets.UTF_8));
  }

  static byte[] helperBinary(Write helper) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    BinaryEncoder out = EncoderFactory.get().binaryEncoder(bytes, null);
    helper.accept(out);
    out.flush();
    return bytes.toByteArray();
  }

  static byte[] helperJson(Schema schema, Write helper) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    JsonEncoder out = EncoderFactory.get().jsonEncoder(schema, bytes);
    helper.accept(out);
    out.flush();
    return bytes.toByteArray();
  }

  static byte[] genericBinary(Schema schema, GenericData model, @Nullable Object datum)
      throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    BinaryEncoder out = EncoderFactory.get().binaryEncoder(bytes, null);
    new GenericDatumWriter<Object>(schema, model).write(datum, out);
    out.flush();
    return bytes.toByteArray();
  }

  static byte[] genericJson(Schema schema, GenericData model, @Nullable Object datum)
      throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    JsonEncoder out = EncoderFactory.get().jsonEncoder(schema, bytes);
    new GenericDatumWriter<Object>(schema, model).write(datum, out);
    out.flush();
    return bytes.toByteArray();
  }

  /** Reads binary {@code bytes} written under {@code writer} into the shape of {@code reader}. */
  static <T> @Nullable T readBinary(Schema writer, Schema reader, byte[] bytes, Read<T> helper)
      throws IOException {
    ResolvingDecoder in =
        DecoderFactory.get()
            .resolvingDecoder(writer, reader, DecoderFactory.get().binaryDecoder(bytes, null));
    @Nullable T value = helper.apply(in);
    in.drain();
    return value;
  }

  /**
   * Reads Avro JSON {@code bytes} written under {@code writer} into the shape of {@code reader}.
   */
  static <T> @Nullable T readJson(Schema writer, Schema reader, byte[] bytes, Read<T> helper)
      throws IOException {
    ResolvingDecoder in =
        DecoderFactory.get()
            .resolvingDecoder(
                writer,
                reader,
                DecoderFactory.get()
                    .jsonDecoder(writer, new String(bytes, StandardCharsets.UTF_8)));
    @Nullable T value = helper.apply(in);
    in.drain();
    return value;
  }

  /**
   * Writes with the helper, then reads the value back through a resolving decoder over the same
   * schema, in binary and in JSON, and asserts both reads equal {@code expected}.
   */
  static <T> void assertRoundTrips(Schema schema, T expected, Write writer, Read<T> reader)
      throws IOException {
    assertEquals(expected, readBinary(schema, schema, helperBinary(writer), reader));
    assertEquals(expected, readJson(schema, schema, helperJson(schema, writer), reader));
  }
}
