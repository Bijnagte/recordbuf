package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.wideshapes.rec.LocalNames;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Fields named like the locals generated decoders and converters use. */
class LocalNamesTest {

  private final LocalNames names =
      LocalNames.builder()
          .v(List.of(LocalNames.Kind.KIND_ONE))
          .e(List.of(1, 2))
          .unknown("u")
          .tag("t")
          .in("i")
          .build();

  @Test
  void theCodecRoundTripsThem() throws Exception {
    assertEquals(names, LocalNames.fromBytes(names.toByteArray()));
    assertEquals(names, names.toBuilder().build());
  }

  @Test
  void theConverterRoundTripsThem() {
    assertEquals(names, LocalNames.Interop.from(LocalNames.Interop.to(names)));
  }
}
