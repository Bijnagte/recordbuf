package bijnagte.recordbuf.fixture.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import bijnagte.recordbuf.fixture.golden.format.AvroBinaryFormat;
import bijnagte.recordbuf.fixture.graphqledges.parts.rec.Badge;
import bijnagte.recordbuf.fixture.graphqledges.rec.Duo;
import org.junit.jupiter.api.Test;

/**
 * A oneof whose two cases hold the same message ({@code Duo.pair}: {@code left} and {@code right},
 * both {@code parts.Badge}) rides its dedicated tag-and-value wrapper in Avro, so each case reads
 * back as itself rather than as whichever case the union lists first.
 */
class DuplicateOneofMessageTest {

  /**
   * Encodes through the generated converter and specific record and back. The golden Avro binary
   * adapter does the trust setup Avro's class validator needs, without replacing other tests'.
   */
  private static Duo roundTrip(Duo record) throws Exception {
    AvroBinaryFormat avro = new AvroBinaryFormat();
    return (Duo) avro.deserialize(avro.serialize(record), Duo.class);
  }

  private static Badge badge(String label) {
    return Badge.builder().label(label).build();
  }

  @Test
  void theLeftCaseRoundTripsAsLeft() throws Exception {
    Duo record = Duo.builder().pair(new Duo.Pair.LeftValue(badge("l"))).build();

    Duo back = roundTrip(record);

    assertInstanceOf(Duo.Pair.LeftValue.class, back.pair());
    assertEquals(record, back);
  }

  @Test
  void theRightCaseRoundTripsAsRight() throws Exception {
    Duo record = Duo.builder().pair(new Duo.Pair.RightValue(badge("r"))).build();

    Duo back = roundTrip(record);

    assertInstanceOf(Duo.Pair.RightValue.class, back.pair());
    assertEquals(record, back);
  }

  @Test
  void anUnsetOneofRoundTripsUnset() throws Exception {
    Duo record = Duo.builder().build();

    assertEquals(record, roundTrip(record));
  }
}
