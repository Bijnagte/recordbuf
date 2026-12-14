package bijnagte.recordbuf.benchmarks;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HexFormat;
import org.apache.avro.io.BinaryDecoder;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificDatumWriter;

/**
 * Writes and reads the raw Avro binary datum (no single-object header) through one reused {@link
 * BinaryEncoder}, {@link BinaryDecoder} and output buffer, so the Avro benchmarks measure the same
 * work whatever class they encode. Not thread-safe: hold it in a {@code Scope.Benchmark} state.
 *
 * <p>This file is also compiled by {@code :recordbuf-benchmarks-avro-native}.
 *
 * @param <T> the Avro datum class
 */
final class AvroDatumCodec<T> {

  private final SpecificDatumWriter<T> writer;
  private final SpecificDatumReader<T> reader;
  private final ByteArrayOutputStream out = new ByteArrayOutputStream(256);
  private BinaryEncoder encoder;
  private BinaryDecoder decoder;

  AvroDatumCodec(SpecificDatumWriter<T> writer, SpecificDatumReader<T> reader) {
    this.writer = writer;
    this.reader = reader;
  }

  /** The datum's raw binary encoding. */
  byte[] encode(T datum) throws IOException {
    out.reset();
    encoder = EncoderFactory.get().binaryEncoder(out, encoder);
    writer.write(datum, encoder);
    encoder.flush();
    return out.toByteArray();
  }

  /** The datum the raw binary encoding {@code bytes} holds. */
  T decode(byte[] bytes) throws IOException {
    decoder = DecoderFactory.get().binaryDecoder(bytes, decoder);
    return reader.read(null, decoder);
  }

  /** The lowercase hex of {@code bytes}, for the results file's cross-module check. */
  static String hex(byte[] bytes) {
    return HexFormat.of().formatHex(bytes);
  }
}
