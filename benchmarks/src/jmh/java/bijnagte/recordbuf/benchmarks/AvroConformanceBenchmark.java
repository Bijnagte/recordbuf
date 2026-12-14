package bijnagte.recordbuf.benchmarks;

import com.google.protobuf_test_messages.proto3.rec.TestAllTypesProto3;
import java.io.IOException;
import java.util.Arrays;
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
import protobuf_test_messages.proto3.TestAllTypesProto3Avro;

/**
 * JMH benchmarks for the conformance (TestAllTypesProto3) record through its Avro wrapper: the raw
 * Avro binary datum written and read through the wrapper's custom coders. The converter and native
 * baselines are in {@code :recordbuf-benchmarks-avro-native}; see {@code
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
public class AvroConformanceBenchmark {

  /** The datum's bytes; the native module asserts the same constant on its own paths. */
  private static final String EXPECTED_HEX =
      "54000000000000000000c3f548405839b4c876be05400108746573740000"
          + "0006464f4f16464f524549474e5f464f4f12414c4941535f464f4f000000"
          + "000000000000000000000000000000000000000000000000000000000000"
          + "000000000000000000000000000000000000000000000000000000000000"
          + "000000000000000000000000000000000000000000000000000002000002"
          + "000000000002000000000000000000000000000000000000000000000000"
          + "00000000";

  private TestAllTypesProto3 record;
  private TestAllTypesProto3Avro wrapper;
  private byte[] encoded;
  private AvroDatumCodec<TestAllTypesProto3Avro> codec;
  private AvroDatumCodec<TestAllTypesProto3Avro> indexedCodec;

  @Setup
  public void setup() throws IOException {
    record =
        TestAllTypesProto3.Interop.from(
            com.google.protobuf_test_messages.proto3.TestAllTypesProto3.newBuilder()
                .setOptionalInt32(42)
                .setOptionalString("test")
                .setOptionalBool(true)
                .setOptionalFloat(3.14f)
                .setOptionalDouble(2.718)
                .build());
    wrapper = TestAllTypesProto3Avro.of(record);
    codec =
        new AvroDatumCodec<>(
            new SpecificDatumWriter<>(TestAllTypesProto3Avro.class),
            new SpecificDatumReader<>(TestAllTypesProto3Avro.class));
    indexedCodec =
        new AvroDatumCodec<>(
            new SpecificDatumWriter<>(TestAllTypesProto3Avro.getClassSchema(), SpecificData.get()),
            new SpecificDatumReader<>(TestAllTypesProto3Avro.class));
    encoded = codec.encode(wrapper);
    if (!AvroDatumCodec.hex(encoded).equals(EXPECTED_HEX)) {
      throw new IllegalStateException("wrapper bytes differ from the expected datum");
    }
    if (!Arrays.equals(encoded, indexedCodec.encode(wrapper))) {
      throw new IllegalStateException("indexed path wrote different bytes");
    }
    if (!Arrays.equals(encoded, codec.encode(codec.decode(encoded)))) {
      throw new IllegalStateException("wrapper decode differs from the record");
    }
  }

  @Benchmark
  public byte[] wrapperEncode() throws IOException {
    return codec.encode(TestAllTypesProto3Avro.of(record));
  }

  @Benchmark
  public TestAllTypesProto3 wrapperDecode() throws IOException {
    return codec.decode(encoded).record();
  }

  /** Informational: the indexed path ({@code SpecificData.get()}), not the wrapper's coders. */
  @Benchmark
  public byte[] wrapperEncodeIndexed() throws IOException {
    return indexedCodec.encode(wrapper);
  }
}
