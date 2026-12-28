package bijnagte.recordbuf.fixture.jackson;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.jsoncompat.rec.Dog;
import bijnagte.recordbuf.fixture.jsoncompat.rec.Pet;
import bijnagte.recordbuf.fixture.jsoncompat.rec.Status;
import bijnagte.recordbuf.runtime.Bytes;
import java.util.List;
import java.util.Map;

/**
 * The options that fit an existing JSON API, {@code (recordbuf.json_alias)} and {@code
 * (recordbuf.json_omit_default)}: a record with every default, and one with none.
 */
public final class JsonCompatCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "json-compat";

  /** The options change JSON only. */
  @Override
  public List<GoldenFormat> formats() {
    return List.of(jackson);
  }

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "defaults", defaults())),
        build(jacksonLossless(FAMILY, "values", values())));
  }

  static Pet defaults() {
    return Pet.builder().species(Dog.builder().build()).build();
  }

  static Pet values() {
    return Pet.builder()
        .id("p-1")
        .status(Status.ADOPTED)
        .tags(List.of("", "a"))
        .statuses(Map.of("k", Status.AVAILABLE))
        .visits(7)
        .weight(-0.0)
        .vaccinated(true)
        .chip(Bytes.of(new byte[] {1}))
        .displayName("Rex")
        .species(Dog.builder().breed("Lab").build())
        .build();
  }
}
