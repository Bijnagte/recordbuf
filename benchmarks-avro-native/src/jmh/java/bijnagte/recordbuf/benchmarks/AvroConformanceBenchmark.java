package bijnagte.recordbuf.benchmarks;

import com.google.protobuf_test_messages.proto3.rec.TestAllTypesProto3;
import com.google.protobuf_test_messages.proto3.rec.TestAllTypesProto3AvroConverter;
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
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import protobuf_test_messages.proto3.TestAllTypesProto3Avro;

/**
 * JMH benchmarks for the conformance (TestAllTypesProto3) record through Avro's native classes: the
 * converter path (record, generated converter, native class, Avro's datum writer) and the native
 * class alone. The wrapper benchmarks are in {@code :recordbuf-benchmarks}; see {@code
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

  /** The datum's bytes; the wrapper module asserts the same constant on its own paths. */
  private static final String EXPECTED_HEX =
      "54000000000000000000c3f548405839b4c876be05400108746573740000"
          + "0006464f4f16464f524549474e5f464f4f12414c4941535f464f4f000000"
          + "000000000000000000000000000000000000000000000000000000000000"
          + "000000000000000000000000000000000000000000000000000000000000"
          + "000000000000000000000000000000000000000000000000000002000002"
          + "000000000002000000000000000000000000000000000000000000000000"
          + "00000000";

  private TestAllTypesProto3 record;
  private TestAllTypesProto3Avro nativeDatum;
  private byte[] encoded;
  private AvroDatumCodec<TestAllTypesProto3Avro> codec;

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
    nativeDatum = TestAllTypesProto3AvroConverter.fromRecord(record);
    codec =
        new AvroDatumCodec<>(
            new SpecificDatumWriter<>(TestAllTypesProto3Avro.class),
            new SpecificDatumReader<>(TestAllTypesProto3Avro.class));
    encoded = codec.encode(nativeDatum);
    if (!AvroDatumCodec.hex(encoded).equals(EXPECTED_HEX)) {
      throw new IllegalStateException("native bytes differ from the expected datum");
    }
    if (!Arrays.equals(encoded, codec.encode(TestAllTypesProto3AvroConverter.fromRecord(record)))) {
      throw new IllegalStateException("converter bytes differ from native bytes");
    }
    if (!Arrays.equals(
        encoded,
        codec.encode(
            TestAllTypesProto3AvroConverter.fromRecord(
                TestAllTypesProto3AvroConverter.toRecord(codec.decode(encoded)))))) {
      throw new IllegalStateException("converter decode differs from the record");
    }
  }

  @Benchmark
  public byte[] converterEncode() throws IOException {
    return codec.encode(TestAllTypesProto3AvroConverter.fromRecord(record));
  }

  @Benchmark
  public TestAllTypesProto3 converterDecode() throws IOException {
    return TestAllTypesProto3AvroConverter.toRecord(codec.decode(encoded));
  }

  @Benchmark
  public byte[] nativeEncode() throws IOException {
    return codec.encode(nativeDatum);
  }

  @Benchmark
  public TestAllTypesProto3Avro nativeDecode() throws IOException {
    return codec.decode(encoded);
  }
}
