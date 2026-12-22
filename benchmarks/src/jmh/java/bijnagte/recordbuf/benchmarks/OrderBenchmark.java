package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.rec.BenchOrder;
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

/** The order workload through the recordbuf codec, protobuf-java and the interop paths. */
@BenchmarkMode(Mode.Throughput)
@State(Scope.Benchmark)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@Fork(1)
@OutputTimeUnit(TimeUnit.SECONDS)
public class OrderBenchmark {

  @Param({Workloads.SMALL, Workloads.LARGE})
  public String size;

  private BenchOrder record;
  private byte[] encoded;
  private bijnagte.recordbuf.benchmarks.BenchOrder proto;
  private ProtoSizeCache sizes;

  @Setup
  public void setup() throws IOException {
    record = Workloads.order(size);
    encoded = record.toByteArray();
    int expectedBytes =
        size.equals(Workloads.SMALL)
            ? Workloads.ORDER_SMALL_PROTO_BYTES
            : Workloads.ORDER_LARGE_PROTO_BYTES;
    if (encoded.length != expectedBytes) {
      throw new IllegalStateException(
          "encoded " + encoded.length + " bytes, expected " + expectedBytes);
    }
    proto = BenchOrder.Interop.to(record);
    sizes = new ProtoSizeCache(proto);
    if (!Arrays.equals(encoded, proto.toByteArray())) {
      throw new IllegalStateException("protobuf-java bytes differ from recordbuf bytes");
    }
    if (!Arrays.equals(encoded, protoEncodeUncached())) {
      throw new IllegalStateException("uncached protobuf-java bytes differ");
    }
    if (!BenchOrder.fromBytes(encoded).equals(record)) {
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
  public BenchOrder decode() throws IOException {
    return BenchOrder.fromBytes(encoded);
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
  public bijnagte.recordbuf.benchmarks.BenchOrder protoDecode() throws IOException {
    return bijnagte.recordbuf.benchmarks.BenchOrder.parseFrom(encoded);
  }

  @Benchmark
  public bijnagte.recordbuf.benchmarks.BenchOrder toProto() {
    return BenchOrder.Interop.to(record);
  }

  @Benchmark
  public BenchOrder fromProto() {
    return BenchOrder.Interop.from(proto);
  }

  @Benchmark
  public byte[] interopEncode() {
    return BenchOrder.Interop.to(record).toByteArray();
  }

  @Benchmark
  public BenchOrder interopDecode() throws IOException {
    return BenchOrder.Interop.from(bijnagte.recordbuf.benchmarks.BenchOrder.parseFrom(encoded));
  }
}
