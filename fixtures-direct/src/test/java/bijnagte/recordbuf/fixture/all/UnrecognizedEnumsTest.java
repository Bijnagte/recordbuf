package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.fixture.unrecognized.rec.Levels;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** Enum numbers without a constant through the codec, with protobuf-java as the reference. */
class UnrecognizedEnumsTest {

  private static final UUID ID = UUID.fromString("2d7eec83-fbc0-4d95-a5f6-fcdea0c49bca");

  /** Acceptance example 9 of the editions plan. */
  @Test
  void aSingularFieldReportsTheNumberItDidNotUnderstand() throws IOException {
    Levels unknown = decode(b -> b.setLevelValue(99).setMaybeValue(98));
    assertEquals(Level.LEVEL_UNSET, unknown.level());
    assertEquals(99, unknown.levelUnrecognized_());
    assertNull(unknown.maybe());
    assertEquals(98, unknown.maybeUnrecognized());

    Levels known =
        decode(b ->
            b.setLevel(bijnagte.recordbuf.fixture.unrecognized.Level.LEVEL_LOW)
                .setMaybe(bijnagte.recordbuf.fixture.unrecognized.Level.LEVEL_UNSET));
    assertNull(known.levelUnrecognized_());
    assertNull(known.maybeUnrecognized());
    assertNull(Levels.builder().build().levelUnrecognized_());
  }

  @Test
  void repeatedFieldsAndOneofMembersReportTheirNumbers() throws IOException {
    Levels levels =
        decode(b ->
            b.addAll(bijnagte.recordbuf.fixture.unrecognized.Level.LEVEL_LOW)
                .addAllValue(99)
                .addAll(bijnagte.recordbuf.fixture.unrecognized.Level.LEVEL_HIGH)
                .addAllValue(98)
                .setPickedValue(97));

    assertEquals(List.of(Level.LEVEL_LOW, Level.LEVEL_HIGH), levels.all());
    assertEquals(List.of(99, 98), levels.allUnrecognized());
    assertNull(levels.choice());
    assertEquals(97, levels.pickedUnrecognized());
  }

  /** Acceptance example 6 of the editions plan. */
  @Test
  void aMapKeepsTheKeyAndReportsTheNumber() throws IOException {
    Levels levels =
        decode(b ->
            b.putByName("a", bijnagte.recordbuf.fixture.unrecognized.Level.LEVEL_HIGH)
                .putByNameValue("b", 99));

    assertEquals(Map.of("a", Level.LEVEL_HIGH, "b", Level.LEVEL_UNSET), levels.byName());
    assertEquals(Map.of("b", 99), levels.byNameUnrecognized());
    assertEquals(Map.of("a", 2, "b", 99), reference(levels).getByNameValueMap());
  }

  @Test
  void changingOrRemovingAKeyDropsItsNumberAndNoOther() throws IOException {
    Levels read = decode(b -> b.putByNameValue("a", 98).putByNameValue("b", 99));

    Map<String, Level> changed = new HashMap<>(read.byName());
    changed.put("b", Level.LEVEL_LOW);
    assertEquals(
        Map.of("a", 98, "b", 1),
        reference(read.toBuilder().byName(changed).build()).getByNameValueMap());

    Map<String, Level> removed = new HashMap<>(read.byName());
    removed.remove("b");
    Levels without = read.toBuilder().byName(removed).build();
    assertEquals(Map.of("a", 98), reference(without).getByNameValueMap());
    assertEquals(Map.of("a", 98), without.byNameUnrecognized());

    Levels other = read.toBuilder().choice(new Levels.Choice.TextValue("x")).build();
    assertEquals(read.byNameUnrecognized(), other.byNameUnrecognized());
  }

  @Test
  void everyKindOfKeyKeepsItsNumber() throws IOException {
    Levels levels =
        decode(b ->
            b.putByIdValue(-5L, 99)
                .putByFlagValue(false, 98)
                .putByCodeValue(7, -1)
                .putByUuidValue(ID.toString(), 97));

    assertEquals(Map.of(-5L, 99), levels.byIdUnrecognized());
    assertEquals(Map.of(false, 98), levels.byFlagUnrecognized());
    assertEquals(Map.of(7, -1), levels.byCodeUnrecognized());
    assertEquals(Map.of(ID, 97), levels.byUuidUnrecognized());
    var written = reference(levels);
    assertEquals(Map.of(-5L, 99), written.getByIdValueMap());
    assertEquals(Map.of(false, 98), written.getByFlagValueMap());
    assertEquals(Map.of(7, -1), written.getByCodeValueMap());
    assertEquals(Map.of(ID.toString(), 97), written.getByUuidValueMap());
  }

  /** Whatever came before it, the last value of a field or key counts. */
  @Test
  void theLastOccurrenceCounts() throws IOException {
    int[][] orders = {{99, 1}, {99, 0}, {1, 99}, {0, 99}, {99, 98}, {99, 1, 98}, {99, 0, 1}};
    for (int[] numbers : orders) {
      var field = bijnagte.recordbuf.fixture.unrecognized.Levels.newBuilder();
      byte[] singular = new byte[0];
      byte[] entries = new byte[0];
      for (int number : numbers) {
        // Written by hand: protobuf-java leaves a zero out.
        singular = concat(singular, new byte[] {0x08, (byte) number});
        entries = concat(entries, field.clear().putByNameValue("k", number).build().toByteArray());
      }
      int last = numbers[numbers.length - 1];
      Integer unrecognized = last > 2 ? last : null;

      Levels one = Levels.fromBytes(singular);
      assertEquals(unrecognized, one.levelUnrecognized_(), Arrays.toString(numbers));
      assertEquals(last, reference(one).getLevelValue());

      Levels keyed = Levels.fromBytes(entries);
      assertEquals(unrecognized, keyed.byNameUnrecognized().get("k"));
      assertEquals(Map.of("k", last), reference(keyed).getByNameValueMap());
    }
  }

  @Test
  void aRecordReadBackFromItsOwnBytesIsEqual() throws IOException {
    Levels levels =
        decode(b ->
            b.setLevelValue(99)
                .addAllValue(98)
                .putByNameValue("a", 97)
                .putByName("b", bijnagte.recordbuf.fixture.unrecognized.Level.LEVEL_LOW));

    assertEquals(levels, Levels.fromBytes(levels.toByteArray()));
    assertArrayEquals(levels.toByteArray(), Levels.fromBytes(levels.toByteArray()).toByteArray());
  }

  /** Unknown fields built by hand can hold anything under the number of a map. */
  @Test
  void anUnknownFieldThatIsNoEntryIsPassedOnAndNotReported() throws IOException {
    UnknownFields odd =
        UnknownFields.of(
            List.of(
                new UnknownField(6, WireType.LENGTH_DELIMITED, new byte[] {2, 0x0a, 5}),
                new UnknownField(6, WireType.VARINT, new byte[] {1}),
                new UnknownField(10, WireType.LENGTH_DELIMITED, new byte[] {3, 0x0a, 1, 'x'})));
    Levels levels = Levels.builder().unknownFields(odd).build();

    assertTrue(levels.byNameUnrecognized().isEmpty());
    assertTrue(levels.byUuidUnrecognized().isEmpty());
    assertEquals(odd, levels.unknownFields());
  }

  private static Levels decode(
      Consumer<bijnagte.recordbuf.fixture.unrecognized.Levels.Builder> fields) throws IOException {
    var builder = bijnagte.recordbuf.fixture.unrecognized.Levels.newBuilder();
    fields.accept(builder);
    return Levels.fromBytes(builder.build().toByteArray());
  }

  private static bijnagte.recordbuf.fixture.unrecognized.Levels reference(Levels record)
      throws IOException {
    return bijnagte.recordbuf.fixture.unrecognized.Levels.parseFrom(record.toByteArray());
  }

  private static byte[] concat(byte[] first, byte[] second) {
    byte[] both = new byte[first.length + second.length];
    System.arraycopy(first, 0, both, 0, first.length);
    System.arraycopy(second, 0, both, first.length, second.length);
    return both;
  }
}
