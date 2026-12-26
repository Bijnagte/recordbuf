package bijnagte.recordbuf.fixture.sealed;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.format.AvroBinaryFormat;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.golden.format.Proto3JsonFormat;
import bijnagte.recordbuf.fixture.golden.format.AvroJsonFormat;
import bijnagte.recordbuf.fixture.golden.format.MessageTypes;
import bijnagte.recordbuf.fixture.golden.format.ProtobufBinaryFormat;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.json.JsonMapper;

/** A sealed message is, outside Java, the same as its twin without the option. */
class SealedTwinTest {

  private static final JsonMapper M = JsonMapper.builder().build();

  @TestFactory
  Stream<DynamicTest> everyFormatIsThatOfTheTwin() {
    return new SealedCases()
        .cases().stream()
            .filter(c -> twin(c.record()) != null)
            .map(c -> DynamicTest.dynamicTest(c.name(), () -> check(c)));
  }

  private static Class<?> twin(Object record) {
    Class<?> type = MessageTypes.of(record);
    try {
      return Class.forName(type.getName() + "Twin");
    } catch (ClassNotFoundException e) {
      return null;
    }
  }

  /** The Avro bytes after the header, whose schema fingerprint has the name of the message. */
  private static byte[] avro(Object record) throws Exception {
    byte[] bytes = new AvroBinaryFormat().serialize(record);
    return Arrays.copyOfRange(bytes, 10, bytes.length);
  }

  private static void check(GoldenCase sealed) throws Exception {
    Object record = sealed.record();
    ProtobufBinaryFormat wire = new ProtobufBinaryFormat();
    byte[] bytes = wire.serialize(record);

    Object twin = wire.deserialize(bytes, twin(record));

    assertArrayEquals(bytes, wire.serialize(twin));
    assertEquals(M.readTree(M.writeValueAsString(twin)), M.readTree(M.writeValueAsString(record)));
    assertArrayEquals(avro(twin), avro(record));
    assertEquals(
        new AvroJsonFormat().serialize(twin).replace("Twin", ""),
        new AvroJsonFormat().serialize(record));

    // Each reads what the other wrote.
    String json = M.writeValueAsString(record);
    assertEquals(twin, M.readValue(json, twin.getClass()));
    assertEquals(record, M.readValue(M.writeValueAsString(twin), MessageTypes.of(record)));
    for (GoldenFormat.Json format : List.of(new Proto3JsonFormat(), new AvroJsonFormat())) {
      if (format.notApplicableReason(record).isEmpty()) {
        assertEquals(twin, format.deserialize(format.serialize(twin), twin.getClass()));
      }
    }
    AvroBinaryFormat avro = new AvroBinaryFormat();
    assertEquals(twin, avro.deserialize(avro.serialize(twin), twin.getClass()));
  }
}
