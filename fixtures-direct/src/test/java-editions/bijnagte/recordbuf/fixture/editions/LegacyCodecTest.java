package bijnagte.recordbuf.fixture.editions;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.fixture.legacy.rec.Closed;
import bijnagte.recordbuf.fixture.legacy.rec.ClosedEnums;
import bijnagte.recordbuf.fixture.legacy.rec.HoldsRequired;
import bijnagte.recordbuf.fixture.legacy.rec.Open;
import bijnagte.recordbuf.fixture.legacy.rec.Required;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Required fields and closed enums on the wire, with protobuf-java as the reference. */
class LegacyCodecTest {

  @Test
  void aMissingRequiredFieldFailsTheDecodeWithItsPath() {
    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> Required.fromBytes(new byte[0]));
    assertEquals(List.of("id", "count", "kind", "inner", "data", "flag"), paths(e));

    byte[] nested = {0x0a, 0, 0x12, 2, 0x0a, 0, 0x12, 0}; // one: {}, many: [{name: ""}, {}]
    assertEquals(
        List.of("one.name", "many[1].name"),
        paths(assertThrows(RecordViolationException.class, () -> HoldsRequired.fromBytes(nested))));
  }

  /** A closed field keeps a known value and the number; an open one has the last of the two. */
  @Test
  void aKnownAndAnUnknownNumberInBothOrders() throws IOException {
    byte[][] orders = {{0x08, 1, 0x08, 99}, {0x08, 99, 0x08, 1}, {0x08, 0, 0x08, 99}};
    for (byte[] message : orders) {
      ClosedEnums closed = roundTrip(message);
      assertEquals(message[1] == 0 ? Closed.CLOSED_ZERO : Closed.CLOSED_ONE, closed.one());
      assertEquals("one = 99", String.valueOf(closed.oneUnrecognized()));
    }
    assertEquals(Open.OPEN_FIVE, roundTrip(new byte[] {0x48, 99, 0x48, 5}).open());
    assertNull(roundTrip(new byte[] {0x48, 5, 0x48, 99}).open());
  }

  @Test
  void anUnknownNumberAloneLeavesTheFieldUnset() throws IOException {
    ClosedEnums closed = roundTrip(new byte[] {0x08, 99, 0x20, 98});

    assertNull(closed.one());
    assertNull(closed.choice());
    assertEquals("picked = 98", String.valueOf(closed.pickedUnrecognized()));
  }

  @Test
  void anUnknownNumberDoesNotReplaceAnotherOneofMember() throws IOException {
    ClosedEnums text = roundTrip(new byte[] {0x2a, 1, 'x', 0x20, 99});

    assertEquals(new ClosedEnums.Choice.TextValue("x"), text.choice());
  }

  @Test
  void aMapKeepsAKnownValueWhateverFollows() throws IOException {
    byte[] unknownLast = {0x1a, 5, 0x0a, 1, 'k', 0x10, 1, 0x1a, 5, 0x0a, 1, 'k', 0x10, 99};
    assertEquals(Map.of("k", Closed.CLOSED_ONE), ClosedEnums.fromBytes(unknownLast).byName());

    byte[] unknownFirst = {0x1a, 5, 0x0a, 1, 'k', 0x10, 99, 0x1a, 5, 0x0a, 1, 'k', 0x10, 1};
    ClosedEnums read = ClosedEnums.fromBytes(unknownFirst);
    assertEquals(Map.of("k", Closed.CLOSED_ONE), read.byName());
    assertEquals(Map.of(), read.byNameUnrecognized());
  }

  @Test
  void settingAClosedFieldDropsItsNumber() throws IOException {
    ClosedEnums read = ClosedEnums.fromBytes(new byte[] {0x08, 1, 0x08, 99});

    assertArrayEquals(
        new byte[] {0x08, 2}, read.toBuilder().one(Closed.CLOSED_TWO).build().toByteArray());
  }

  /** With a mapper that keeps unknown values, the JSON of the field is the value it has. */
  @Test
  void theJsonHasTheKnownValue() throws IOException {
    JsonMapper mapper =
        JsonMapper.builder().addModule(RecordbufJsonModule.keepUnknownEnums(e -> {})).build();

    ClosedEnums both = ClosedEnums.fromBytes(new byte[] {0x08, 1, 0x08, 99});
    ClosedEnums unknown = ClosedEnums.fromBytes(new byte[] {0x08, 99});

    assertEquals(
        "CLOSED_ONE", mapper.readTree(mapper.writeValueAsString(both)).get("one").asString());
    assertEquals(99, mapper.readTree(mapper.writeValueAsString(unknown)).get("one").asInt());
  }

  /** The record of {@code message}, after checking that its bytes mean the same. */
  private static ClosedEnums roundTrip(byte[] message) throws IOException {
    ClosedEnums record = ClosedEnums.fromBytes(message);
    assertEquals(
        bijnagte.recordbuf.fixture.legacy.ClosedEnums.parseFrom(message),
        bijnagte.recordbuf.fixture.legacy.ClosedEnums.parseFrom(record.toByteArray()));
    return record;
  }

  private static List<String> paths(RecordViolationException e) {
    return e.getConstraintViolations().stream().map(v -> v.getPropertyPath().toString()).toList();
  }
}
