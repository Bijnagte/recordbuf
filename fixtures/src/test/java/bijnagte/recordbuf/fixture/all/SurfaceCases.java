package bijnagte.recordbuf.fixture.all;

import bijnagte.recordbuf.fixture.all.rec.Annotated;
import bijnagte.recordbuf.fixture.all.rec.JsonKnobs;
import bijnagte.recordbuf.fixture.all.rec.NameEdges;
import bijnagte.recordbuf.fixture.all.rec.Stage;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The golden cases of the all-cases surface theme: {@link NameEdges} (field names that stress the
 * Java camel-case rule), {@link Annotated} (Javadoc and {@code @Deprecated} emission) and {@link
 * JsonKnobs} (the per-field JSON knobs and temporal renderings). They replace the families {@code
 * interopnames}, {@code edgenames}, {@code annotations}, {@code jacksonformat} and the knobs of
 * {@code jackson-knobs}, with the same values.
 */
public final class SurfaceCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "all-surface";

  /** A timestamp with nanosecond digits, which Avro's microsecond timestamps truncate. */
  public static final Instant NANOS_AT = Instant.ofEpochSecond(1_763_614_896L, 789_012_345);

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "name-edges-populated", nameEdgesPopulated())),
        build(jacksonLossless(FAMILY, "name-edges-all-default", NameEdges.builder().build())),
        build(jacksonLossless(FAMILY, "annotated-populated", annotatedPopulated())),
        build(
            jacksonLossless(FAMILY, "annotated-all-default", Annotated.builder().build())
                // Avro always writes a singular enum, so the absent one reads back as the zero
                // constant.
                .expectedAfterTrip(avroJson, annotatedAfterAvro())
                .expectedAfterTrip(avroBinary, annotatedAfterAvro())),
        build(
            jacksonLossless(FAMILY, "json-knobs-probe", probe())
                .expectedAfterTrip(avroJson, probeAtMicros())
                .expectedAfterTrip(avroBinary, probeAtMicros())),
        build(jacksonLossless(FAMILY, "json-knobs-names", knobs())));
  }

  /** Every field of both name groups set to a distinct value. */
  public static NameEdges nameEdgesPopulated() {
    return NameEdges.builder()
        .fieldname1(11)
        .fieldName2(22)
        .fieldName4(-33)
        .field0name5(44)
        .field0Name6(-55)
        .fieldName7(66)
        .fieldName9(-77)
        .fieldName15(88)
        .fieldName16(-99)
        .fieldName17(101)
        .list2Values(List.of(1, 2, 3))
        .map3Entries(entries("a", 10, "b", 20))
        .fieldName3(31)
        .fieldName8(-38)
        .fieldName10(410)
        .fIELDNAME11(-411)
        .fIELDName12(412)
        .fieldName13(-413)
        .fieldName14(414)
        .fieldName18(-418)
        .build();
  }

  @SuppressWarnings("deprecation")
  private static Annotated annotatedPopulated() {
    return Annotated.builder()
        .id(7)
        .note("hello <tag> & friends")
        .content(Annotated.Content.builder().body("body").build())
        .tags(entries("k", 1, "j", -2))
        .stage(Stage.STAGE_ACTIVE)
        .build();
  }

  private static Annotated annotatedAfterAvro() {
    return Annotated.builder().stage(Stage.STAGE_UNSET).build();
  }

  /** The timestamp, the canonical duration and the repeated timestamps. */
  public static JsonKnobs probe() {
    return JsonKnobs.builder()
        .at(NANOS_AT)
        .span(Duration.ofSeconds(3661, 500_000_000))
        .whens(List.of(Instant.EPOCH, Instant.ofEpochSecond(1, 250_000_000)))
        .build();
  }

  private static JsonKnobs probeAtMicros() {
    return probe().toBuilder().at(NANOS_AT.truncatedTo(ChronoUnit.MICROS)).build();
  }

  /** The {@code json_name} knob: a renamed property and two controls. */
  public static JsonKnobs knobs() {
    return JsonKnobs.builder().label("l").displayText("shown").secret("hidden").build();
  }

  private static Map<String, Integer> entries(String k1, int v1, String k2, int v2) {
    Map<String, Integer> map = new LinkedHashMap<>();
    map.put(k1, v1);
    map.put(k2, v2);
    return map;
  }
}
