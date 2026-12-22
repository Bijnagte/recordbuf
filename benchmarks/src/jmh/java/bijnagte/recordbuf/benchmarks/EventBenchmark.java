package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.rec.BenchEvent;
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

/** The event workload through the recordbuf codec, protobuf-java and the interop paths. */
@BenchmarkMode(Mode.Throughput)
@State(Scope.Benchmark)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@Fork(1)
@OutputTimeUnit(TimeUnit.SECONDS)
public class EventBenchmark {

  @Param({Workloads.SMALL, Workloads.LARGE})
  public String size;

  private BenchEvent record;
  private byte[] encoded;
  private bijnagte.recordbuf.benchmarks.BenchEvent proto;
  private ProtoSizeCache sizes;

  @Setup
  public void setup() throws IOException {
    record = Workloads.event(size);
    encoded = record.toByteArray();
    int expectedBytes =
        size.equals(Workloads.SMALL)
            ? Workloads.EVENT_SMALL_PROTO_BYTES
            : Workloads.EVENT_LARGE_PROTO_BYTES;
    if (encoded.length != expectedBytes) {
      throw new IllegalStateException(
          "encoded " + encoded.length + " bytes, expected " + expectedBytes);
    }
    proto = BenchEvent.Interop.to(record);
    sizes = new ProtoSizeCache(proto);
    if (!Arrays.equals(encoded, proto.toByteArray())) {
      throw new IllegalStateException("protobuf-java bytes differ from recordbuf bytes");
    }
    if (!Arrays.equals(encoded, protoEncodeUncached())) {
      throw new IllegalStateException("uncached protobuf-java bytes differ");
    }
    if (!BenchEvent.fromBytes(encoded).equals(record)) {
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
  public BenchEvent decode() throws IOException {
    return BenchEvent.fromBytes(encoded);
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
  public bijnagte.recordbuf.benchmarks.BenchEvent protoDecode() throws IOException {
    return bijnagte.recordbuf.benchmarks.BenchEvent.parseFrom(encoded);
  }

  @Benchmark
  public bijnagte.recordbuf.benchmarks.BenchEvent toProto() {
    return BenchEvent.Interop.to(record);
  }

  @Benchmark
  public BenchEvent fromProto() {
    return BenchEvent.Interop.from(proto);
  }

  @Benchmark
  public byte[] interopEncode() {
    return BenchEvent.Interop.to(record).toByteArray();
  }

  @Benchmark
  public BenchEvent interopDecode() throws IOException {
    return BenchEvent.Interop.from(bijnagte.recordbuf.benchmarks.BenchEvent.parseFrom(encoded));
  }
}
