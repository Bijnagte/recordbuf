package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.rec.BenchConfig;
import bijnagte.recordbuf.benchmarks.rec.BenchConfigAvroConverter;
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

/** The config workload through the generated converter and Avro's native classes. */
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
  private BenchConfigAvro prebuilt;
  private byte[] encoded;
  private AvroDatumCodec<BenchConfigAvro> codec;

  @Setup
  public void setup() throws IOException {
    record = Workloads.config(size);
    prebuilt = BenchConfigAvroConverter.fromRecord(record);
    codec =
        new AvroDatumCodec<>(
            new SpecificDatumWriter<>(BenchConfigAvro.class),
            new SpecificDatumReader<>(BenchConfigAvro.class));
    encoded = codec.encode(prebuilt);
    String expected =
        size.equals(Workloads.SMALL) ? Workloads.CONFIG_SMALL : Workloads.CONFIG_LARGE;
    Workloads.checkDatum(encoded, expected);
    if (!Arrays.equals(encoded, converterEncode())) {
      throw new IllegalStateException("converter path wrote different bytes");
    }
    if (!converterDecode().equals(record)) {
      throw new IllegalStateException("converter decode differs from the record");
    }
    // Not compared as bytes: the native classes key maps with Utf8, which iterates in another
    // order.
    if (!BenchConfigAvroConverter.toRecord(nativeDecode()).equals(record)) {
      throw new IllegalStateException("native decode differs from the record");
    }
  }

  @Benchmark
  public byte[] converterEncode() throws IOException {
    return codec.encode(BenchConfigAvroConverter.fromRecord(record));
  }

  @Benchmark
  public BenchConfig converterDecode() throws IOException {
    return BenchConfigAvroConverter.toRecord(codec.decode(encoded));
  }

  @Benchmark
  public byte[] nativeEncode() throws IOException {
    return codec.encode(prebuilt);
  }

  @Benchmark
  public BenchConfigAvro nativeDecode() throws IOException {
    return codec.decode(encoded);
  }
}
