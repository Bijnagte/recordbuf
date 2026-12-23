package bijnagte.recordbuf.fixture.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf_test_messages.proto2.rec.TestAllTypesProto2;
import java.io.IOException;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The binary scenarios of the conformance suite against {@code TestAllTypesProto2}. Upstream runs
 * the same scenarios for each message type, whose fields have the same numbers, so the inputs come
 * from the proto3 mirrors. What a proto2 message makes of them differs, in packing, defaults and
 * closed enums; protobuf-java is the reference for that.
 */
class Proto2ConformanceTest {

  @TestFactory
  Stream<DynamicTest> validData() {
    Map<String, byte[]> inputs = BinaryValidDataConformanceTest.inputs();
    assertTrue(inputs.size() > 300, "only " + inputs.size() + " scenarios");
    return inputs.entrySet().stream()
        .map(e -> DynamicTest.dynamicTest(e.getKey(), () -> assertSameMeaning(e.getValue())));
  }

  @TestFactory
  Stream<DynamicTest> malformedData() {
    return BinaryMalformedConformanceTest.inputs().entrySet().stream()
        .map(e ->
            DynamicTest.dynamicTest(e.getKey(), () -> assertRejected(e.getKey(), e.getValue())));
  }

  private static void assertSameMeaning(byte[] input) throws IOException {
    byte[] output = CodecOrInterop.encode(CodecOrInterop.decode(TestAllTypesProto2.class, input));

    assertEquals(reference(input), reference(output));
  }

  /**
   * recordbuf rejects every one of these. protobuf-java accepts some: a proto2 message has no UTF-8
   * check, and its parser takes tags that do not fit 32 bits.
   */
  private static void assertRejected(String name, byte[] input) {
    // Through Interop, protobuf-java has read the tags already.
    assumeTrue(
        BinaryMalformedConformanceTest.codecGenerated() || !name.startsWith("BadTag_"),
        "only the codec reads tags strictly");
    assertThrows(Exception.class, () -> CodecOrInterop.decode(TestAllTypesProto2.class, input));
  }

  private static com.google.protobuf_test_messages.proto2.TestAllTypesProto2 reference(
      byte[] message) throws InvalidProtocolBufferException {
    return com.google.protobuf_test_messages.proto2.TestAllTypesProto2.parseFrom(message);
  }
}
