package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.rec.BenchmarkSmall;
import bijnagte.recordbuf.runtime.UnknownFields;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.apache.avro.specific.SpecificData;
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
 * JMH benchmarks for the small (3-field) record through its Avro wrapper: the raw Avro binary datum
 * written and read through the wrapper's custom coders. The converter and native baselines are in
 * {@code :recordbuf-benchmarks-avro-native}; see {@code benchmarks/results/avro-wrappers.md}.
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

  /** The datum's bytes; the native module asserts the same constant on its own paths. */
  private static final String EXPECTED_HEX = "540874657374060261026202630000";

  private BenchmarkSmall record;
  private BenchmarkSmallAvro wrapper;
  private byte[] encoded;
  private AvroDatumCodec<BenchmarkSmallAvro> codec;
  private AvroDatumCodec<BenchmarkSmallAvro> indexedCodec;

  @Setup
  public void setup() throws IOException {
    record = new BenchmarkSmall(42, "test", List.of("a", "b", "c"), null, UnknownFields.empty());
    wrapper = BenchmarkSmallAvro.of(record);
    codec =
        new AvroDatumCodec<>(
            new SpecificDatumWriter<>(BenchmarkSmallAvro.class),
            new SpecificDatumReader<>(BenchmarkSmallAvro.class));
    indexedCodec =
        new AvroDatumCodec<>(
            new SpecificDatumWriter<>(BenchmarkSmallAvro.getClassSchema(), SpecificData.get()),
            new SpecificDatumReader<>(BenchmarkSmallAvro.class));
    encoded = codec.encode(wrapper);
    if (!AvroDatumCodec.hex(encoded).equals(EXPECTED_HEX)) {
      throw new IllegalStateException("wrapper bytes differ from the expected datum");
    }
    if (!Arrays.equals(encoded, indexedCodec.encode(wrapper))) {
      throw new IllegalStateException("indexed path wrote different bytes");
    }
    if (!codec.decode(encoded).record().equals(record)) {
      throw new IllegalStateException("wrapper decode differs from the record");
    }
  }

  @Benchmark
  public byte[] wrapperEncode() throws IOException {
    return codec.encode(BenchmarkSmallAvro.of(record));
  }

  @Benchmark
  public BenchmarkSmall wrapperDecode() throws IOException {
    return codec.decode(encoded).record();
  }

  /** Informational: the indexed path ({@code SpecificData.get()}), not the wrapper's coders. */
  @Benchmark
  public byte[] wrapperEncodeIndexed() throws IOException {
    return indexedCodec.encode(wrapper);
  }
}
