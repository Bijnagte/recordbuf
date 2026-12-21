package bijnagte.recordbuf.fixture.all;

import bijnagte.recordbuf.fixture.all.rec.Enums;
import bijnagte.recordbuf.fixture.all.rec.Flavor;
import bijnagte.recordbuf.fixture.all.rec.Hue;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import java.util.List;

/**
 * The golden cases of the all-cases enum theme: {@link Enums}, every enum shape (top-level and
 * nested, singular, packed and unpacked repeated, an alias enum, a oneof member). They replace the
 * families {@code interopenum}, {@code avroenum} and {@code enumalias}, with the same values.
 */
public final class EnumCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "all-enums";

  @Override
  public List<GoldenCase> cases() {
    Enums allDefault = Enums.builder().build();
    Enums repeatedPacked = repeatedPacked();
    return List.of(
        build(
            withAvroAfterTrip(
                jacksonLossless(FAMILY, "enums-populated", populated()), populated())),
        build(
            withAvroAfterTrip(
                jacksonLossless(FAMILY, "enums-all-default", allDefault), allDefault)),
        build(zeroEnum()),
        build(
            withAvroAfterTrip(
                jacksonLossless(FAMILY, "enums-repeated-packed", repeatedPacked), repeatedPacked)),
        build(
            withAvroAfterTrip(
                jacksonLossless(FAMILY, "enums-alias-populated", aliasPopulated()),
                aliasPopulated())));
  }

  /** A singular, a nested singular, an unpacked list and the oneof enum member, all set. */
  public static Enums populated() {
    return Enums.builder()
        .hue(Hue.HUE_GREEN)
        .kind(Enums.Kind.BETA)
        .choice(Enums.Kind.NEG)
        .unpackedKinds(List.of(Enums.Kind.ALPHA, Enums.Kind.NEG, Enums.Kind.KIND_ZERO))
        .unpackedHues(List.of(Hue.HUE_RED))
        .build();
  }

  /** The packed repeated enums, with a negative constant. */
  public static Enums repeatedPacked() {
    return Enums.builder()
        .packedKinds(List.of(Enums.Kind.ALPHA, Enums.Kind.NEG, Enums.Kind.KIND_ZERO))
        .packedHues(List.of(Hue.HUE_RED, Hue.HUE_GREEN))
        .build();
  }

  /** The case-colliding alias {@code foo}/{@code FOO} (number 1) and a mixed-case constant. */
  public static Enums aliasPopulated() {
    return Enums.builder().flavor(Flavor.FOO).flavors(List.of(Flavor.BAR, Flavor.FOO)).build();
  }

  /**
   * A nested singular enum explicitly at its zero constant: protobuf-java does not write it, so the
   * protobuf formats read back an absent enum.
   */
  private GoldenCase.Builder zeroEnum() {
    Enums record = Enums.builder().kind(Enums.Kind.KIND_ZERO).build();
    return withAvroAfterTrip(
        GoldenCase.builder(FAMILY, "enums-zero-enum", record)
            .expectedAfterTrip(protobufBinary, Enums.builder().build())
            .lossless(jackson)
            .expectedAfterTrip(proto3Json, Enums.builder().build()),
        record);
  }

  /** Avro always writes a singular enum, so an absent one reads back as the zero constant. */
  private GoldenCase.Builder withAvroAfterTrip(GoldenCase.Builder builder, Enums record) {
    Enums afterAvro =
        record.toBuilder()
            .hue(record.hue() == null ? Hue.HUE_UNSPECIFIED : record.hue())
            .kind(record.kind() == null ? Enums.Kind.KIND_ZERO : record.kind())
            .flavor(record.flavor() == null ? Flavor.FLAVOR_ZERO : record.flavor())
            .build();
    return builder.expectedAfterTrip(avroJson, afterAvro).expectedAfterTrip(avroBinary, afterAvro);
  }
}
