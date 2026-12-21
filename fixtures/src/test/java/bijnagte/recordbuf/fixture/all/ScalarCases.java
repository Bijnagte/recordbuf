package bijnagte.recordbuf.fixture.all;

import bijnagte.recordbuf.fixture.all.rec.Canonical;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.all.rec.Presence;
import bijnagte.recordbuf.fixture.all.rec.Scalars;
import bijnagte.recordbuf.fixture.all.rec.ScrambledNumbers;
import bijnagte.recordbuf.fixture.all.rec.Shade;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.runtime.Bytes;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * The golden cases of the all-cases scalar theme: {@link Scalars} (every numeric scalar, a bool, a
 * string and a bytes field), {@link ScrambledNumbers} (field numbers out of order), {@link
 * Presence} (optional scalars, message and enum) and {@link Canonical} (the proto3 JSON rendering
 * aspects). They replace the families {@code int}, {@code fixed}, {@code string}, {@code bytes},
 * {@code order}, {@code optional}, {@code interopoptionalenum} and {@code canonicalformat}, with
 * the same values.
 */
public final class ScalarCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "all-scalars";

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "scalars-mixed-values", mixedValues())),
        build(jacksonLossless(FAMILY, "scalars-all-default", Scalars.builder().build())),
        build(jacksonLossless(FAMILY, "scalars-signed-extremes", signedExtremes())),
        build(
            jacksonLossless(FAMILY, "scalars-negative-zero", negativeZero())
                // protobuf-java's JsonFormat parses a double through BigDecimal, which has no
                // negative zero: the double reads back as +0.0 (the float keeps its sign).
                .expectedAfterTrip(proto3Json, Scalars.builder().dbl(0.0).flt(-0.0f).build())),
        build(
            jacksonLossless(
                FAMILY, "scalars-int32-min", Scalars.builder().i32(Integer.MIN_VALUE).build())),
        build(
            jacksonLossless(
                FAMILY, "scalars-int32-max", Scalars.builder().i32(Integer.MAX_VALUE).build())),
        build(
            jacksonLossless(FAMILY, "scalars-int32-minus-one", Scalars.builder().i32(-1).build())),
        build(jacksonLossless(FAMILY, "scalars-unsigned-max", unsignedMax())),
        build(
            jacksonLossless(
                FAMILY,
                "scalars-text-mixed",
                Scalars.builder().text("h\u00e9llo-\u4e16\u754c-\uD83C\uDF89").build())),
        build(
            jacksonLossless(
                FAMILY,
                "scalars-text-json-escapes",
                Scalars.builder()
                    .text("\"quoted\" back\\slash tab\tnewline\nnul\u0000 </script>")
                    .build())),
        build(
            jacksonLossless(
                FAMILY,
                "scalars-blob-mixed",
                Scalars.builder().blob(Bytes.of(new byte[] {1, -1, 0, 127, -128, 65})).build())),
        build(
            jacksonLossless(
                FAMILY,
                "scalars-blob-extreme-bytes",
                Scalars.builder()
                    .blob(Bytes.of(new byte[] {(byte) 0xff, (byte) 0x80, 0x7f, 0x00}))
                    .build())),
        build(
            jacksonLossless(
                FAMILY,
                "scalars-blob-single-zero",
                Scalars.builder().blob(Bytes.of(new byte[] {0})).build())),
        build(
            jacksonLossless(
                FAMILY,
                "scalars-blob-invalid-utf8",
                Scalars.builder().blob(Bytes.of(new byte[] {(byte) 0xc3, 0x28})).build())),
        build(
            jacksonLossless(
                FAMILY, "scrambled-numbers", ScrambledNumbers.builder().c(3).a(1).b(2).build())),
        build(
            withAvroAfterTrip(
                jacksonLossless(FAMILY, "presence-populated", presencePopulated()),
                presencePopulated())),
        build(
            withAvroAfterTrip(
                jacksonLossless(FAMILY, "presence-all-absent", Presence.builder().build()),
                Presence.builder().build())),
        build(
            withAvroAfterTrip(
                jacksonLossless(FAMILY, "presence-set-to-default", presenceSetToDefault()),
                presenceSetToDefault())),
        build(
            jacksonLossless(
                FAMILY,
                "presence-enum-present-zero",
                Presence.builder()
                    .optShade(Shade.SHADE_ZERO)
                    .plainShade(Shade.SHADE_BETA)
                    .n(5)
                    .build())),
        build(
            jacksonLossless(
                FAMILY,
                "presence-enum-absent",
                Presence.builder().plainShade(Shade.SHADE_ALPHA).n(5).build())),
        build(jacksonLossless(FAMILY, "canonical-probe", canonicalProbe())),
        build(
            jacksonLossless(FAMILY, "canonical-empty", Canonical.builder().build())
                .expectedAfterTrip(avroJson, canonicalEmptyAfterAvro())
                .expectedAfterTrip(avroBinary, canonicalEmptyAfterAvro())));
  }

  /** Every field non-default: negative signed fields, non-integer floating point. */
  public static Scalars mixedValues() {
    return Scalars.builder()
        .u32(2_000_000_000)
        .i32(-42)
        .i64(-1_234_567_890L)
        .u64(12_345L)
        .f32(7)
        .f64(7L)
        .sf32(-7)
        .sf64(-7L)
        .dbl(1.25)
        .flt(1.5f)
        .s32(-5)
        .s64(-9L)
        .flag(true)
        .text("hello")
        .blob(Bytes.of(new byte[] {1, 2, 3}))
        .build();
  }

  /**
   * The signed integer minimums, the unsigned values at their largest signed carrier, the
   * fixed-width all-ones patterns, and the largest double and smallest positive float.
   */
  public static Scalars signedExtremes() {
    return Scalars.builder()
        .u32(Integer.MAX_VALUE)
        .i32(Integer.MIN_VALUE)
        .i64(Long.MIN_VALUE)
        .u64(Long.MAX_VALUE)
        .f32(-1)
        .f64(-1L)
        .sf32(Integer.MIN_VALUE)
        .sf64(Long.MIN_VALUE)
        .dbl(Double.MAX_VALUE)
        .flt(Float.MIN_VALUE)
        .s32(Integer.MIN_VALUE)
        .s64(Long.MIN_VALUE)
        .build();
  }

  /** The two floating-point fields at {@code -0.0}, with every other field default. */
  public static Scalars negativeZero() {
    return Scalars.builder().dbl(-0.0).flt(-0.0f).build();
  }

  /** The unsigned fields at their maximum, which the signed carrier holds as -1. */
  public static Scalars unsignedMax() {
    return Scalars.builder().u32(-1).u64(-1L).build();
  }

  private static Presence presenceSetToDefault() {
    return Presence.builder().count(0).label("").flag(false).part(Part.builder().build()).build();
  }

  /** Avro always writes the plain enum, so an absent one reads back as the zero constant. */
  private GoldenCase.Builder withAvroAfterTrip(GoldenCase.Builder builder, Presence record) {
    Presence afterAvro =
        record.toBuilder()
            .plainShade(record.plainShade() == null ? Shade.SHADE_ZERO : record.plainShade())
            .build();
    return builder.expectedAfterTrip(avroJson, afterAvro).expectedAfterTrip(avroBinary, afterAvro);
  }

  private static Presence presencePopulated() {
    return Presence.builder()
        .count(42)
        .label("hello")
        .flag(true)
        .part(Part.builder().id(1).build())
        .build();
  }

  private static Canonical canonicalEmptyAfterAvro() {
    return Canonical.builder().shade(Shade.SHADE_ZERO).build();
  }

  /** One value per canonical proto3 JSON rendering aspect. */
  public static Canonical canonicalProbe() {
    LinkedHashMap<String, Integer> attrs = new LinkedHashMap<>();
    attrs.put("z", 1);
    attrs.put("a", 2);
    attrs.put("m", 3);
    return Canonical.builder()
        .i32(-42)
        .i64(9007199254740993L) // 2^53 + 1: beyond double precision, must survive as a string
        .u64(9223372036854775807L) // max uint64
        .s32(-1)
        .f64(7L)
        .flt(0.5F)
        .dbl(0.1D) // shortest round-trip decimal must be exactly "0.1"
        .flag(true)
        .text("say \"hi\" \\ é A") // quotes + backslash escaping, raw UTF-8
        .blob(Bytes.of(new byte[] {1, (byte) 0xFF})) // base64 "Af8="
        .shade(Shade.SHADE_ALPHA) // enum by NAME, not number
        .part(Part.builder().id(5).name("nested").build())
        .tags(List.of("a", "b")) // array element ORDER preserved, never sorted
        .attrs(attrs)
        .build();
  }
}
