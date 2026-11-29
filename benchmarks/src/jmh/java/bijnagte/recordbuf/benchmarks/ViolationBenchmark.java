package bijnagte.recordbuf.benchmarks;

import bijnagte.recordbuf.benchmarks.violations.rec.Batch;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;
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

/**
 * Decode of a message whose repeated UUID field carries {@code bad} unparseable elements among ten
 * good ones. {@code bad = 0} is the valid path, which must cost what it did before violations were
 * collected; larger values show the violating path's cost per bad element, and that the retained
 * report stays bounded at 100 violations however hostile the input.
 */
@BenchmarkMode(Mode.Throughput)
@State(Scope.Benchmark)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@Fork(1)
@OutputTimeUnit(TimeUnit.SECONDS)
public class ViolationBenchmark {

  @Param({"0", "1", "10", "1000"})
  public int bad;

  private byte[] wire;

  @Setup
  public void setup() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    for (int i = 0; i < 10; i++) {
      stream.writeString(1, new UUID(i, i).toString());
    }
    for (int i = 0; i < bad; i++) {
      stream.writeString(1, "not-a-uuid-" + i);
    }
    ByteArrayOutputStream at = new ByteArrayOutputStream();
    CodedOutputStream ts = CodedOutputStream.newInstance(at);
    ts.writeInt64(1, 1_700_000_000L);
    ts.flush();
    stream.writeByteArray(2, at.toByteArray());
    stream.flush();
    wire = out.toByteArray();
  }

  @Benchmark
  public Object decode() throws IOException {
    try {
      return Batch.fromBytes(wire);
    } catch (RecordViolationException e) {
      return e;
    }
  }
}
