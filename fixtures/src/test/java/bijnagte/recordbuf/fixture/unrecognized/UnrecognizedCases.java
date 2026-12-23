package bijnagte.recordbuf.fixture.unrecognized;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.fixture.unrecognized.rec.Levels;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import java.util.List;
import java.util.Map;

/**
 * The golden case of family {@code unrecognized}: a map entry with a number the schema has no
 * constant for. Every format but Jackson keeps it; Jackson JSON has the default. The entry comes
 * last in the message, where protobuf-java writes it too.
 */
public final class UnrecognizedCases extends JacksonGoldenCases {

  /** The golden family directory of the case here. */
  public static final String FAMILY = "unrecognized";

  @Override
  public List<GoldenCase> cases() {
    UnknownFields numbers =
        UnknownFields.of(
            List.of(
                // The entry "b": 98, after its length.
                new UnknownField(
                    6, WireType.LENGTH_DELIMITED, new byte[] {5, 0x0a, 1, 'b', 0x10, 98})));
    Levels known =
        Levels.builder()
            .byName(Map.of("b", Level.LEVEL_UNSET))
            .level(Level.LEVEL_LOW)
            .build();
    return List.of(
        build(
            jacksonExpectedAfterTrip(
                FAMILY, "map-entry", known.toBuilder().unknownFields(numbers).build(), known)));
  }
}
