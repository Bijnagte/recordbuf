package bijnagte.recordbuf.fixture.odd;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.odd.rec.OptionalBytes;
import bijnagte.recordbuf.fixture.odd.rec.Pet;
import bijnagte.recordbuf.fixture.odd.rec.RecordViolationException;
import bijnagte.recordbuf.fixture.odd.rec.Shade;
import bijnagte.recordbuf.fixture.odd.rec.Wire;
import bijnagte.recordbuf.runtime.Bytes;
import java.util.List;
import java.util.Map;

/**
 * The golden cases of family {@code odd}: types with a lower-case proto name, and types named like
 * ones of the runtime, and {@code optional bytes}. What they prove is mostly that the generated code
 * compiles.
 */
public final class OddNamesCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "odd";

  @Override
  public List<GoldenCase> cases() {
    Pet friend = Pet.builder().name("b").home(Shade.SHADE_DARK).build();
    Wire wire =
        Wire.builder()
            .label("w")
            .next(Wire.builder().label("n").build())
            .lengths(List.of(1L, 2L))
            .build();
    Pet pet =
        Pet.builder()
            .name("a")
            .type(Pet.Kind.KIND_DOG)
            .tags(List.of(Pet.Tag.builder().text("t").build()))
            .friends(Map.of("b", friend))
            .home(wire)
            .build();
    RecordViolationException failure =
        RecordViolationException.builder()
            .reason("r")
            .causes(Map.of("c", RecordViolationException.builder().reason("i").build()))
            .build();
    return List.of(
        build(jacksonLossless(FAMILY, "pet", pet)),
        build(jacksonLossless(FAMILY, "failure", failure)),
        build(
            jacksonLossless(
                FAMILY,
                "optional-bytes",
                OptionalBytes.builder().data(Bytes.of(new byte[] {1, 2})).build())),
        build(
            jacksonLossless(
                FAMILY,
                "optional-bytes-empty",
                OptionalBytes.builder().data(Bytes.of(new byte[0])).build())),
        build(
            jacksonLossless(
                FAMILY, "optional-bytes-absent", OptionalBytes.builder().build())));
  }
}
