package bijnagte.recordbuf.fixture.golden.format;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.all.rec.Combined;
import bijnagte.recordbuf.fixture.all.rec.Nesting;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.golden.GoldenAssertions;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import bijnagte.recordbuf.fixture.jackson.off.rec.Off;
import com.google.protobuf.InvalidProtocolBufferException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.AssertionFailedError;

/**
 * Tests of {@link ProtobufBinaryFormat} through the golden matrix: committed goldens under {@code
 * golden/_adapters/} pass forward and reverse (reverse includes the protobuf-java oracle), and bad
 * goldens written to a temp directory fail where expected.
 */
class ProtobufBinaryFormatTest {

  private static final String FAMILY = "_adapters";

  private final ProtobufBinaryFormat format = new ProtobufBinaryFormat();

  private static Combined int32Min() {
    return Combined.builder().i(Integer.MIN_VALUE).build();
  }

  private static Nesting nestedMessage() {
    return Nesting.builder()
        .single(Part.builder().id(7).name("ab").build())
        .items(List.of(Part.builder().id(1).name("x").build()))
        .build();
  }

  /** The committed goldens: every generated test passes (forward, then reverse with oracle). */
  @TestFactory
  Stream<DynamicNode> committedGoldens_passForwardAndReverse() {
    GoldenCase int32 =
        GoldenCase.builder(FAMILY, "int32-min", int32Min()).lossless(format).build(List.of(format));
    GoldenCase nested =
        GoldenCase.builder(FAMILY, "message-nested", nestedMessage())
            .lossless(format)
            .build(List.of(format));
    return GoldenMatrix.of(GoldenStore.classpath(), List.of(format)).tests(List.of(int32, nested));
  }

  /** The committed hex is what protobuf-java itself writes for the equivalent message. */
  @Test
  void committedGoldens_equalProtobufJavaToByteArray() {
    byte[] int32 =
        bijnagte.recordbuf.fixture.all.Combined.newBuilder()
            .setI(Integer.MIN_VALUE)
            .build()
            .toByteArray();
    byte[] nested =
        bijnagte.recordbuf.fixture.all.Nesting.newBuilder()
            .setSingle(bijnagte.recordbuf.fixture.all.Part.newBuilder().setId(7).setName("ab"))
            .addItems(bijnagte.recordbuf.fixture.all.Part.newBuilder().setId(1).setName("x"))
            .build()
            .toByteArray();

    GoldenStore store = GoldenStore.classpath();
    assertArrayEquals(int32, store.loadBinary(FAMILY, "int32-min", "pb.hex"));
    assertArrayEquals(nested, store.loadBinary(FAMILY, "message-nested", "pb.hex"));
  }

  @Test
  void goldenWithOneFlippedByte_failsForward(@TempDir Path goldenDir) throws IOException {
    byte[] flipped = int32Bytes();
    flipped[flipped.length - 1] ^= 0x01;
    Path golden = goldenDir.resolve(FAMILY).resolve("int32-min.pb.hex");
    Files.createDirectories(golden.getParent());
    Files.writeString(golden, GoldenAssertions.encodeHex(flipped), StandardCharsets.UTF_8);
    GoldenCase goldenCase =
        GoldenCase.builder(FAMILY, "int32-min", int32Min()).lossless(format).build(List.of(format));

    List<DynamicTest> tests = run(goldenDir, goldenCase);

    DynamicTest forward = find(tests, FAMILY + "/int32-min [pb.hex] forward");
    AssertionFailedError error = assertThrows(AssertionFailedError.class, forward.getExecutable());
    assertTrue(error.getMessage().contains("offset 10"), error.getMessage());
  }

  /**
   * A non-minimal varint is valid wire format that recordbuf decodes, but protobuf-java rewrites it
   * minimally, so the oracle check rejects the golden. The oracle runs before the record decode.
   */
  @Test
  void nonCanonicalGolden_failsTheProtobufJavaOracleEvenThoughRecordbufDecodesIt()
      throws Exception {
    byte[] overLongVarint = {0x08, (byte) 0x81, 0x00};
    assertEquals(
        Combined.builder().i(1).build(),
        Combined.Interop.from(bijnagte.recordbuf.fixture.all.Combined.parseFrom(overLongVarint)));

    AssertionFailedError error =
        assertThrows(
            AssertionFailedError.class, () -> format.deserialize(overLongVarint, Combined.class));

    assertTrue(error.getMessage().contains("protobuf-java oracle"), error.getMessage());
  }

  @Test
  void recordWithoutReferenceClass_isApplicableAndDecodesViaFromBytes() throws Exception {
    Off off = Off.builder().name("n").build();

    // The jackson test protos have no protobuf-java reference class, so the oracle is skipped,
    // but the format applies: the record decodes through its own fromBytes.
    assertEquals(Optional.empty(), format.notApplicableReason(off));
    assertEquals(off, format.deserialize(format.serialize(off), Off.class));
  }

  @Test
  void recordWithReferenceClass_isApplicable() {
    assertEquals(Optional.empty(), format.notApplicableReason(int32Min()));
  }

  @Test
  void serialize_isTheRecordCodecOutput() throws Exception {
    assertArrayEquals(int32Bytes(), format.serialize(int32Min()));
  }

  @Test
  void serialize_rejectsANonRecordbufObject() {
    assertThrows(IllegalArgumentException.class, () -> format.serialize("not a record"));
  }

  @Test
  void deserialize_malformedBytes_surfaceTheCodecException() {
    byte[] truncatedVarint = {0x08, (byte) 0x80};

    assertThrows(
        InvalidProtocolBufferException.class,
        () -> format.deserialize(truncatedVarint, Combined.class));
  }

  @Test
  void deserialize_returnsTheDecodedRecord() throws Exception {
    assertEquals(int32Min(), format.deserialize(int32Bytes(), Combined.class));
  }

  private static byte[] int32Bytes() {
    return bijnagte.recordbuf.fixture.all.Combined.newBuilder()
        .setI(Integer.MIN_VALUE)
        .build()
        .toByteArray();
  }

  private List<DynamicTest> run(Path goldenDir, GoldenCase goldenCase) {
    return GoldenMatrix.of(GoldenStore.inDirectory(goldenDir), List.<GoldenFormat>of(format))
        .tests(List.of(goldenCase))
        .map(DynamicTest.class::cast)
        .toList();
  }

  private static DynamicTest find(List<DynamicTest> tests, String displayName) {
    return tests.stream()
        .filter(test -> test.getDisplayName().equals(displayName))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no test " + displayName + " in " + tests));
  }
}
