package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.rec.BenchmarkSmall;
import bijnagte.recordbuf.benchmarks.rec.BenchmarkSmallAvroConverter;
import bijnagte.recordbuf.runtime.UnknownFields;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificDatumWriter;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * JMH benchmarks for the small (3-field) record through Avro's native classes: the converter path
 * (record, generated converter, native class, Avro's datum writer) and the native class alone. The
 * wrapper benchmarks are in {@code :recordbuf-benchmarks}; see {@code
 * benchmarks/results/avro-wrappers.md}.
 */
@BenchmarkMode(Mode.Throughput)
@State(Scope.Benchmark)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@Fork(
    value = 1,
    jvmArgsAppend =
        "-Dorg.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.benchmarks,protobuf_test_messages.proto3,bijnagte.recordbuf.avro.wkt")
@OutputTimeUnit(TimeUnit.SECONDS)
public class AvroSmallMessageBenchmark {

  /** The datum's bytes; the wrapper module asserts the same constant on its own paths. */
  private static final String EXPECTED_HEX = "540874657374060261026202630000";

  private BenchmarkSmall record;
  private BenchmarkSmallAvro nativeDatum;
  private byte[] encoded;
  private AvroDatumCodec<BenchmarkSmallAvro> codec;

  @Setup
  public void setup() throws IOException {
    record = new BenchmarkSmall(42, "test", List.of("a", "b", "c"), null, UnknownFields.empty());
    nativeDatum = BenchmarkSmallAvroConverter.fromRecord(record);
    codec =
        new AvroDatumCodec<>(
            new SpecificDatumWriter<>(BenchmarkSmallAvro.class),
            new SpecificDatumReader<>(BenchmarkSmallAvro.class));
    encoded = codec.encode(nativeDatum);
    if (!AvroDatumCodec.hex(encoded).equals(EXPECTED_HEX)) {
      throw new IllegalStateException("native bytes differ from the expected datum");
    }
    if (!Arrays.equals(encoded, codec.encode(BenchmarkSmallAvroConverter.fromRecord(record)))) {
      throw new IllegalStateException("converter bytes differ from native bytes");
    }
    if (!BenchmarkSmallAvroConverter.toRecord(codec.decode(encoded)).equals(record)) {
      throw new IllegalStateException("converter decode differs from the record");
    }
  }

  @Benchmark
  public byte[] converterEncode() throws IOException {
    return codec.encode(BenchmarkSmallAvroConverter.fromRecord(record));
  }

  @Benchmark
  public BenchmarkSmall converterDecode() throws IOException {
    return BenchmarkSmallAvroConverter.toRecord(codec.decode(encoded));
  }

  @Benchmark
  public byte[] nativeEncode() throws IOException {
    return codec.encode(nativeDatum);
  }

  @Benchmark
  public BenchmarkSmallAvro nativeDecode() throws IOException {
    return codec.decode(encoded);
  }
}
