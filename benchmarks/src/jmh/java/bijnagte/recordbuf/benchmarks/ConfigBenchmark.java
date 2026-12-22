package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.rec.BenchConfig;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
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

/** The config workload through the recordbuf codec, protobuf-java and the interop paths. */
@BenchmarkMode(Mode.Throughput)
@State(Scope.Benchmark)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@Fork(1)
@OutputTimeUnit(TimeUnit.SECONDS)
public class ConfigBenchmark {

  @Param({Workloads.SMALL, Workloads.LARGE})
  public String size;

  private BenchConfig record;
  private byte[] encoded;
  private bijnagte.recordbuf.benchmarks.BenchConfig proto;
  private ProtoSizeCache sizes;

  @Setup
  public void setup() throws IOException {
    record = Workloads.config(size);
    encoded = record.toByteArray();
    int expectedBytes =
        size.equals(Workloads.SMALL)
            ? Workloads.CONFIG_SMALL_PROTO_BYTES
            : Workloads.CONFIG_LARGE_PROTO_BYTES;
    if (encoded.length != expectedBytes) {
      throw new IllegalStateException(
          "encoded " + encoded.length + " bytes, expected " + expectedBytes);
    }
    proto = BenchConfig.Interop.to(record);
    sizes = new ProtoSizeCache(proto);
    if (!Arrays.equals(encoded, proto.toByteArray())) {
      throw new IllegalStateException("protobuf-java bytes differ from recordbuf bytes");
    }
    if (!Arrays.equals(encoded, protoEncodeUncached())) {
      throw new IllegalStateException("uncached protobuf-java bytes differ");
    }
    if (!BenchConfig.fromBytes(encoded).equals(record)) {
      throw new IllegalStateException("decode differs from the record");
    }
    if (!protoDecode().equals(proto)) {
      throw new IllegalStateException("protobuf-java decode differs");
    }
  }

  @Benchmark
  public byte[] encode() throws IOException {
    return record.toByteArray();
  }

  @Benchmark
  public BenchConfig decode() throws IOException {
    return BenchConfig.fromBytes(encoded);
  }

  @Benchmark
  public byte[] protoEncode() {
    return proto.toByteArray();
  }

  /** protobuf-java with its stored sizes cleared, as for a newly built message. */
  @Benchmark
  public byte[] protoEncodeUncached() {
    sizes.clear();
    return proto.toByteArray();
  }

  @Benchmark
  public bijnagte.recordbuf.benchmarks.BenchConfig protoDecode() throws IOException {
    return bijnagte.recordbuf.benchmarks.BenchConfig.parseFrom(encoded);
  }

  @Benchmark
  public bijnagte.recordbuf.benchmarks.BenchConfig toProto() {
    return BenchConfig.Interop.to(record);
  }

  @Benchmark
  public BenchConfig fromProto() {
    return BenchConfig.Interop.from(proto);
  }

  @Benchmark
  public byte[] interopEncode() {
    return BenchConfig.Interop.to(record).toByteArray();
  }

  @Benchmark
  public BenchConfig interopDecode() throws IOException {
    return BenchConfig.Interop.from(bijnagte.recordbuf.benchmarks.BenchConfig.parseFrom(encoded));
  }
}
