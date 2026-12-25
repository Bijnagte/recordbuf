package bijnagte.recordbuf.fixture.unrecognized;

import java.util.UUID;
import bijnagte.recordbuf.fixture.unrecognized.rec.Report;
import bijnagte.recordbuf.fixture.unrecognized.rec.Gapped;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.unrecognized.rec.Animal;
import bijnagte.recordbuf.fixture.unrecognized.rec.AnimalData;
import bijnagte.recordbuf.fixture.unrecognized.rec.Dog;
import bijnagte.recordbuf.fixture.unrecognized.rec.Herd;
import bijnagte.recordbuf.fixture.unrecognized.rec.Leveled;
import bijnagte.recordbuf.fixture.unrecognized.rec.MaybeAnimal;
import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.fixture.unrecognized.rec.Levels;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import java.util.List;
import java.util.Map;

/**
 * The golden cases of family {@code unrecognized}.
 *
 * <ul>
 *   <li>{@code map-entry}: a map entry with a number the schema has no constant for. Every format but
 *       Jackson keeps it; Jackson JSON has the default. The entry comes last in the message, where
 *       protobuf-java writes it too.
 *   <li>{@code report}: every field of a message that holds messages with enums, and enums whose
 *       numbers have gaps.
 *   <li>{@code herd}, {@code maybe-animal}: flattened views that hold a oneof, with each member.
 *   <li>{@code leveled}: a required enum field.
 * </ul>
 */
public final class UnrecognizedCases extends JacksonGoldenCases {

  /** The golden family directory of the cases here. */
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
    Levels full =
        Levels.builder()
            .level(Level.LEVEL_LOW)
            .maybe(Level.LEVEL_UNSET)
            .all(List.of(Level.LEVEL_HIGH, Level.LEVEL_UNSET))
            .choice(Level.LEVEL_HIGH)
            .byName(Map.of("n", Level.LEVEL_LOW))
            .byId(Map.of(-5L, Level.LEVEL_HIGH))
            .byFlag(Map.of(true, Level.LEVEL_LOW))
            .byCode(Map.of(7, Level.LEVEL_HIGH))
            .byUuid(
                Map.of(UUID.fromString("2d7eec83-fbc0-4d95-a5f6-fcdea0c49bca"), Level.LEVEL_LOW))
            .levelUnrecognized("a field")
            .build();
    Report report =
        Report.builder()
            .main(full)
            .parts(List.of(full, Levels.builder().build()))
            .named(Map.of("k", full))
            .extra(full)
            .gapped(Gapped.GAPPED_TEN)
            .gaps(List.of(Gapped.GAPPED_FIVE, Gapped.GAPPED_ZERO))
            .gapByName(Map.of("g", Gapped.GAPPED_FIVE))
            .unrecognizedEnums("u")
            .requireRecognizedEnums("r")
            .build();
    AnimalData rex =
        AnimalData.builder().name("Rex").kind(Dog.builder().breed("Lab").build()).build();
    AnimalData fins =
        AnimalData.builder().name("Fins").kind(new AnimalData.Kind.SkuValue("F-1")).build();
    Herd herd =
        Herd.builder()
            .animals(
                List.of(
                    Animal.builder().id("1").data(rex).build(),
                    Animal.builder().id("2").data(fins).build()))
            .level(Level.LEVEL_HIGH)
            .levels(Map.of("k", Level.LEVEL_LOW))
            .unknowns_("u")
            .requireNoUnknowns_("r")
            .build();
    return List.of(
        build(jacksonLossless(FAMILY, "report", report)),
        build(jacksonLossless(FAMILY, "herd", herd)),
        build(
            jacksonLossless(
                FAMILY, "maybe-animal", MaybeAnimal.builder().id("1").data(rex).build())),
        build(
            jacksonLossless(FAMILY, "leveled", Leveled.builder().level(Level.LEVEL_LOW).build())),
        build(
            jacksonExpectedAfterTrip(
                FAMILY, "map-entry", known.toBuilder().unknownFields(numbers).build(), known)));
  }
}
