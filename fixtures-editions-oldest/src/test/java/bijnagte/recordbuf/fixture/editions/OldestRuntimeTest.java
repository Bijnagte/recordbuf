package bijnagte.recordbuf.fixture.editions;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.fixture.editions.rec.Tone;
import bijnagte.recordbuf.fixture.editions.rec.Tracked;
import bijnagte.recordbuf.fixture.editions24.rec.Extended;
import bijnagte.recordbuf.fixture.editions24.rec.InFileClass;
import bijnagte.recordbuf.fixture.editions24.rec.Plain;
import bijnagte.recordbuf.fixture.editions26.rec.Latest;
import bijnagte.recordbuf.runtime.Bytes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Records of editions files decode and encode on a protobuf-java that predates editions. */
class OldestRuntimeTest {

  @Test
  void theRuntimeIsTheOldOne() {
    // What protobuf-java 4 needs for the classes of an editions file.
    assertThrows(
        ClassNotFoundException.class, () -> Class.forName("com.google.protobuf.JavaFeaturesProto"));
  }

  @Test
  void trackedFieldsRoundTrip() throws Exception {
    Tracked unset = Tracked.builder().build();
    assertNull(Tracked.fromBytes(unset.toByteArray()).count());

    Tracked set =
        Tracked.builder()
            .count(0)
            .name("")
            .data(Bytes.of(new byte[] {1}))
            .tone(Tone.TONE_WARM)
            .child(unset)
            .packed(List.of(1, 2))
            .expanded(List.of(3, 4))
            .byName(Map.of("k", Tone.TONE_WARM))
            .choice(new Tracked.Choice.NumberValue(0))
            .build();
    assertEquals(set, Tracked.fromBytes(set.toByteArray()));
  }

  @Test
  void theOtherEditionsRoundTrip() throws Exception {
    Plain plain =
        Plain.builder()
            .count(1)
            .tracked(0)
            .nested(
                InFileClass.builder().inner(InFileClass.Inner.builder().text("t").build()).build())
            .build();
    assertEquals(plain, Plain.fromBytes(plain.toByteArray()));

    Latest latest = Latest.builder().count(0).numbers(List.of(1L)).names(Map.of(1, "a")).build();
    assertEquals(latest, Latest.fromBytes(latest.toByteArray()));

    byte[] extended = {0x08, 1, (byte) 0xa0, 0x06, 7};
    assertArrayEquals(extended, Extended.fromBytes(extended).toByteArray());
  }
}
