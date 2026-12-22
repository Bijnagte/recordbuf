package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.rec.BenchConfig;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificDatumWriter;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/** The config workload through its Avro wrapper. */
@BenchmarkMode(Mode.Throughput)
@State(Scope.Benchmark)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@Fork(
    value = 1,
    jvmArgsAppend =
        "-Dorg.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.benchmarks,bijnagte.recordbuf.avro.wkt")
@OutputTimeUnit(TimeUnit.SECONDS)
public class AvroConfigBenchmark {

  @Param({Workloads.SMALL, Workloads.LARGE})
  public String size;

  private BenchConfig record;
  private byte[] encoded;
  private AvroDatumCodec<BenchConfigAvro> codec;

  @Setup
  public void setup() throws IOException {
    record = Workloads.config(size);
    codec =
        new AvroDatumCodec<>(
            new SpecificDatumWriter<>(BenchConfigAvro.class),
            new SpecificDatumReader<>(BenchConfigAvro.class));
    encoded = codec.encode(BenchConfigAvro.of(record));
    String expected =
        size.equals(Workloads.SMALL) ? Workloads.CONFIG_SMALL : Workloads.CONFIG_LARGE;
    Workloads.checkDatum(encoded, expected);
    BenchConfig decoded = codec.decode(encoded).record();
    if (!decoded.equals(record)) {
      throw new IllegalStateException("wrapper decode differs from the record");
    }
    if (!Arrays.equals(encoded, codec.encode(BenchConfigAvro.of(decoded)))) {
      throw new IllegalStateException("decoded record encodes differently");
    }
  }

  @Benchmark
  public byte[] wrapperEncode() throws IOException {
    return codec.encode(BenchConfigAvro.of(record));
  }

  @Benchmark
  public BenchConfig wrapperDecode() throws IOException {
    return codec.decode(encoded).record();
  }
}
