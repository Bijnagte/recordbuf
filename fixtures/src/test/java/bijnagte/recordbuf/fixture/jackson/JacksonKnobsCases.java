package bijnagte.recordbuf.fixture.jackson;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.jackson.full.rec.Knobs;
import java.util.List;

/**
 * The golden case of family {@code jackson-knobs}: the per-field JSON-surface knob {@code
 * (recordbuf.json_name)} on {@link Knobs}. The renamed field shows under its override in the
 * Jackson golden and every field is emitted to every JSON surface, so the golden round-trips the
 * record unchanged.
 */
public final class JacksonKnobsCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "jackson-knobs";

  /** The option changes JSON only. */
  @Override
  public List<GoldenFormat> formats() {
    return List.of(jackson);
  }

  @Override
  public List<GoldenCase> cases() {
    return List.of(build(jacksonLossless(FAMILY, "knobs", knobs())));
  }

  /** A {@code Knobs} with all three fields set. */
  public static Knobs knobs() {
    return Knobs.builder().label("l").displayText("shown").secret("hidden").build();
  }
}
