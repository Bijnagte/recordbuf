package bijnagte.recordbuf.fixture.proto2;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.proto2.rec.Color;
import bijnagte.recordbuf.fixture.proto2.rec.Legacy;
import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.fixture.unrecognized.rec.Levels;
import java.util.List;
import java.util.Map;

/** The golden cases of family {@code proto2}: a message of a proto2 file, groups included. */
public final class Proto2Cases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "proto2";

  @Override
  public List<GoldenCase> cases() {
    Legacy.ResultData result =
        Legacy.ResultData.builder()
            .text("t")
            .part(
                List.of(
                    Legacy.ResultData.Part.builder().size(1).build(),
                    Legacy.ResultData.Part.builder().build()))
            .build();
    Legacy set =
        Legacy.builder()
            .id("i")
            .count(0)
            .color(Color.RED)
            .unpacked(List.of(1, 2))
            .packed(List.of(3, 4))
            .resultdata(result)
            .row(List.of(Legacy.Row.builder().cell(0).build()))
            .choice(Legacy.Picked.builder().x(9).build())
            .level(Level.LEVEL_UNSET)
            .levels(List.of(Level.LEVEL_HIGH, Level.LEVEL_UNSET))
            .byName(Map.of("k", Level.LEVEL_LOW))
            .nested(Levels.builder().level(Level.LEVEL_LOW).build())
            .build();
    return List.of(
        build(jacksonLossless(FAMILY, "set", set)),
        build(jacksonLossless(FAMILY, "only-required", Legacy.builder().id("").build())));
  }
}
