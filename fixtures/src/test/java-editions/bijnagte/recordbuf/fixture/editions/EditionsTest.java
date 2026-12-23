package bijnagte.recordbuf.fixture.editions;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.editions.rec.Tone;
import bijnagte.recordbuf.fixture.editions.rec.Tracked;
import bijnagte.recordbuf.fixture.editions24.Editions2024Proto;
import bijnagte.recordbuf.fixture.editions24.rec.Extended;
import bijnagte.recordbuf.fixture.editions24.rec.InFileClass;
import bijnagte.recordbuf.fixture.editions24.rec.Plain;
import bijnagte.recordbuf.fixture.editions24.rec.PlainsGrpc;
import bijnagte.recordbuf.fixture.usesit.rec.UsesEditions;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/** What the settings of an editions file mean for its records, against protobuf-java. */
class EditionsTest {

  /** Acceptance example 1 of the editions plan. */
  @Test
  void aTrackedFieldTellsUnsetFromItsDefault() {
    Tracked unset = Tracked.Interop.from(reference().build());
    assertNull(unset.count());
    assertNull(unset.name());
    assertNull(unset.data());
    assertNull(unset.tone());

    var sentAsDefault = reference().setCount(0).setName("").setTone(bijnagte.recordbuf.fixture.editions.Tone.TONE_UNSET).build();
    Tracked zero = Tracked.Interop.from(sentAsDefault);
    assertEquals(0, zero.count());
    assertEquals("", zero.name());
    assertEquals(Tone.TONE_UNSET, zero.tone());
    assertTrue(Tracked.Interop.to(zero).hasCount());
    assertEquals(sentAsDefault, Tracked.Interop.to(zero));
  }

  /** Acceptance example 2 of the editions plan, for a file and for one field. */
  @Test
  void anImplicitFieldIsNeverNull() throws Exception {
    assertEquals(int.class, component(Plain.class, "count"));
    assertEquals(Integer.class, component(Plain.class, "tracked"));
    assertEquals(int.class, component(Tracked.class, "plain"));
    assertEquals(Integer.class, component(Tracked.class, "count"));
    assertEquals(0, Plain.builder().build().count());
  }

  /** Acceptance example 8 of the editions plan, for the syntaxes that are supported. */
  @Test
  void eachMessageFollowsItsOwnFile() throws Exception {
    assertEquals(int.class, component(UsesEditions.class, "count"));
    UsesEditions record = UsesEditions.builder().tracked(Tracked.builder().build()).build();

    assertNull(Objects.requireNonNull(record.tracked()).count());
    // A proto3 field of an enum from an editions file does not track presence.
    assertEquals(Tone.TONE_UNSET, record.tone());
  }

  @Test
  void repeatedNumbersAreWrittenAsTheSchemaSays() throws Exception {
    var reference = reference().addPacked(1).addPacked(2).addExpanded(3).addExpanded(4).build();

    byte[] bytes = Tracked.Interop.to(Tracked.Interop.from(reference)).toByteArray();

    assertArrayEquals(new byte[] {0x3a, 2, 1, 2, 0x40, 3, 0x40, 4}, bytes);
  }

  @Test
  void interopFindsAMessageInTheClassOfItsFile() {
    var reference =
        Editions2024Proto.InFileClass.newBuilder()
            .setInner(
                Editions2024Proto.InFileClass.Inner
                    .newBuilder()
                    .setText("t"))
            .build();

    InFileClass record = InFileClass.Interop.from(reference);

    assertEquals("t", Objects.requireNonNull(record.inner()).text());
    assertEquals(reference, InFileClass.Interop.to(record));
  }

  @Test
  void extensionDataIsPassedOn() throws Exception {
    byte[] message = {0x08, 1, (byte) 0xa0, 0x06, 7}; // known: 1, extension 100: 7
    var reference = bijnagte.recordbuf.fixture.editions24.Extended.parseFrom(message);

    Extended record = Extended.Interop.from(reference);

    assertFalse(record.unknownFields().isEmpty());
    assertArrayEquals(message, Extended.Interop.to(record).toByteArray());
  }

  /** gRPC reflection serves the file's descriptor, which protobuf-java builds with the settings. */
  @Test
  void theFileDescriptorHasTheSettings() {
    var plain = bijnagte.recordbuf.fixture.editions24.Plain.getDescriptor();

    assertFalse(plain.findFieldByName("count").hasPresence());
    assertTrue(plain.findFieldByName("tracked").hasPresence());
    assertNotNull(PlainsGrpc.getServiceDescriptor().getSchemaDescriptor());
  }

  private static Class<?> component(Class<?> record, String name) throws Exception {
    return record.getMethod(name).getReturnType();
  }

  private static bijnagte.recordbuf.fixture.editions.Tracked.Builder reference() {
    return bijnagte.recordbuf.fixture.editions.Tracked.newBuilder();
  }
}
