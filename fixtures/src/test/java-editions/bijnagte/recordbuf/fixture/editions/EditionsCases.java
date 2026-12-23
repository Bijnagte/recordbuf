package bijnagte.recordbuf.fixture.editions;

import bijnagte.recordbuf.fixture.editions.rec.Tone;
import bijnagte.recordbuf.fixture.editions.rec.Tracked;
import bijnagte.recordbuf.fixture.editions.rec.TrackedData;
import bijnagte.recordbuf.fixture.editions.rec.Viewed;
import bijnagte.recordbuf.fixture.editions24.rec.Extended;
import bijnagte.recordbuf.fixture.editions24.rec.InFileClass;
import bijnagte.recordbuf.fixture.editions24.rec.Plain;
import bijnagte.recordbuf.fixture.editions26.rec.Latest;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.fixture.unrecognized.rec.Levels;
import bijnagte.recordbuf.fixture.usesit.rec.UsesEditions;
import bijnagte.recordbuf.runtime.Bytes;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The golden cases of family {@code editions}: messages of edition 2023, 2024 and 2026 files, with
 * tracked fields absent, at their default and set, and messages of files with different syntaxes in
 * each other.
 */
public final class EditionsCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "editions";

  @Override
  public List<GoldenCase> cases() {
    Tracked absent = Tracked.builder().build();
    Tracked defaults =
        Tracked.builder()
            .count(0)
            .name("")
            .data(Bytes.of(new byte[0]))
            .ratio(0.0)
            .tone(Tone.TONE_UNSET)
            .child(absent)
            .choice(new Tracked.Choice.NumberValue(0))
            .build();
    Tracked set =
        Tracked.builder()
            .count(5)
            .name("n")
            .data(Bytes.of(new byte[] {1, 2}))
            .ratio(1.5)
            .tone(Tone.TONE_WARM)
            .child(defaults)
            .packed(List.of(1, 2, 3))
            .expanded(List.of(4, 5))
            .tones(List.of(Tone.TONE_WARM, Tone.TONE_UNSET))
            .byName(Map.of("k", Tone.TONE_WARM))
            .choice(Tone.TONE_WARM)
            .plain(7)
            .id(UUID.fromString("2d7eec83-fbc0-4d95-a5f6-fcdea0c49bca"))
            .build();
    Plain plain =
        Plain.builder()
            .count(1)
            .tracked(0)
            .other(set)
            .tone(Tone.TONE_WARM)
            .levels(Levels.builder().level(Level.LEVEL_LOW).build())
            .level(Level.LEVEL_HIGH)
            .nested(
                InFileClass.builder()
                    .inner(InFileClass.Inner.builder().text("t").build())
                    .build())
            .unchecked("u")
            .build();
    return List.of(
        build(jacksonLossless(FAMILY, "tracked-absent", absent)),
        build(jacksonLossless(FAMILY, "tracked-defaults", defaults)),
        build(jacksonLossless(FAMILY, "tracked-set", set)),
        build(
            jacksonLossless(
                FAMILY,
                "viewed",
                Viewed.builder().key("k").data(TrackedData.builder().size(0).build()).build())),
        build(jacksonLossless(FAMILY, "edition-2024", plain)),
        build(jacksonLossless(FAMILY, "extended", Extended.builder().known(1).build())),
        build(
            jacksonLossless(
                FAMILY,
                "edition-2026",
                Latest.builder().count(0).numbers(List.of(1L)).names(Map.of(1, "a")).build())),
        build(
            jacksonLossless(
                FAMILY,
                "proto3-uses-editions",
                UsesEditions.builder()
                    .count(1)
                    .tracked(defaults)
                    .tone(Tone.TONE_WARM)
                    .nested(InFileClass.builder().build())
                    .build())));
  }
}
