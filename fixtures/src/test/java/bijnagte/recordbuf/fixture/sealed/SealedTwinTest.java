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
import bijnagte.recordbuf.fixture.sealed.rec.Companion;
import bijnagte.recordbuf.fixture.sealed.rec.Listing;
import bijnagte.recordbuf.fixture.sealed.rec.Pet;
import bijnagte.recordbuf.fixture.sealed.rec.PetRecord;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import bijnagte.recordbuf.runtime.UnknownChecks;
import java.util.ArrayList;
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

  /** What the goldens of the other formats would check, for the messages without a twin too. */
  @TestFactory
  Stream<DynamicTest> everyCaseComesBackFromEveryFormat() {
    SealedCases source = new SealedCases();
    return source.cases().stream()
        .flatMap(c ->
            source.allFormats().stream()
                .filter(format -> format.notApplicableReason(c.record()).isEmpty())
                .map(format ->
                    DynamicTest.dynamicTest(
                        c.name() + " " + format.label(), () -> roundTrip(c.record(), format))));
  }

  private static void roundTrip(Object record, GoldenFormat format) throws Exception {
    Class<?> type = MessageTypes.of(record);
    switch (format) {
      case GoldenFormat.Json json ->
          assertEquals(record, json.deserialize(json.serialize(record), type));
      case GoldenFormat.Binary binary -> {
        byte[] bytes = binary.serialize(record);
        assertEquals(record, binary.deserialize(bytes, type));
        // Other ways to read the same bytes, such as Avro's by index.
        for (GoldenFormat variant : binary.variants()) {
          if (variant instanceof GoldenFormat.Binary other) {
            assertEquals(record, other.deserialize(bytes, type), variant.label());
          }
        }
      }
    }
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

  /** What a service that passes JSON on keeps, reports and writes is the same with and without. */
  @TestFactory
  Stream<DynamicTest> unknownValuesAreThoseOfTheTwin() {
    return Stream.of(
            "{\"kind\":\"fish\",\"scales\":true}",
            "{\"kind\":\"dog\",\"size\":\"HUGE\",\"indoor\":\"yes\",\"x\":1}",
            "{\"kind\":\"dog\",\"size\":7}",
            "{\"kind\":\"cat\",\"breed\":\"Lab\"}",
            "{\"kind\":\"onlySize\",\"onlySize\":\"HUGE\",\"mood\":\"SAD\"}",
            "{\"kind\":\"far\",\"text\":\"x\",\"owner\":\"bank\"}",
            "{\"kind\":\"hound\",\"breed\":\"wolf\",\"wild\":true}",
            "{\"kind\":\"hound\",\"breed\":\"lab\",\"haircut\":\"x\"}",
            "{\"breed\":\"lab\"}")
        .flatMap(json ->
            Stream.of(Pet.class, PetRecord.class, Listing.class, Companion.class)
                .map(type ->
                    DynamicTest.dynamicTest(
                        type.getSimpleName() + " " + json, () -> checkUnknowns(json, type))));
  }

  private static void checkUnknowns(String json, Class<?> type) throws Exception {
    List<String> reported = new ArrayList<>();
    JsonMapper keeping =
        JsonMapper.builder()
            .addModule(RecordbufJsonModule.keepUnknowns(u -> reported.add(u.toString())))
            .build();
    UnknownChecks<?> sealed = (UnknownChecks<?>) keeping.readValue(json, type);
    List<String> ofSealed = List.copyOf(reported);
    reported.clear();
    UnknownChecks<?> twin =
        (UnknownChecks<?>) keeping.readValue(json, Class.forName(type.getName() + "Twin"));

    assertEquals(reported, ofSealed);
    assertEquals(twin.unknowns().toString(), sealed.unknowns().toString());
    assertEquals(
        keeping.readTree(keeping.writeValueAsString(twin)),
        keeping.readTree(keeping.writeValueAsString(sealed)));
  }
}
