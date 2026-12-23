package bijnagte.recordbuf.fixture.editions;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.legacy.rec.Closed;
import bijnagte.recordbuf.fixture.legacy.rec.ClosedEnums;
import bijnagte.recordbuf.fixture.legacy.rec.Defaults;
import bijnagte.recordbuf.fixture.legacy.rec.FromOne;
import bijnagte.recordbuf.fixture.legacy.rec.HoldsRequired;
import bijnagte.recordbuf.fixture.legacy.rec.LimitData;
import bijnagte.recordbuf.fixture.legacy.rec.Limited;
import bijnagte.recordbuf.fixture.legacy.rec.MoreData;
import bijnagte.recordbuf.fixture.legacy.rec.Open;
import bijnagte.recordbuf.fixture.legacy.rec.Required;
import bijnagte.recordbuf.runtime.Bytes;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The golden cases of family {@code legacy}: required fields at their zero value, declared defaults
 * unset and set, and closed enums, one of them without a zero constant.
 */
public final class LegacyCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "legacy";

  @Override
  public List<GoldenCase> cases() {
    Required.Inner inner = Required.Inner.builder().name("").build();
    Required zero =
        Required.builder()
            .id("")
            .count(0)
            .kind(Closed.CLOSED_ZERO)
            .inner(inner)
            .data(Bytes.of(new byte[0]))
            .flag(false)
            .build();
    Defaults set =
        Defaults.builder()
            .retries(3)
            .low(0L)
            .high(-1L)
            .bits(1)
            .ratio(0f)
            .notANumber(2f)
            .endless(1.0)
            .below(2.0)
            .tiny(3.0)
            .on(false)
            .text("")
            .raw(Bytes.of(new byte[] {1}))
            .closed(Closed.CLOSED_ZERO)
            .open(Open.OPEN_ZERO)
            .fromOne(FromOne.FROM_ONE)
            .id(UUID.fromString("00000000-0000-0000-0000-000000000001"))
            .choice(Closed.CLOSED_TWO)
            .undeclared(4)
            .retriesOrDefault("r")
            .build();
    ClosedEnums enums =
        ClosedEnums.builder()
            .one(Closed.CLOSED_ZERO)
            .many(List.of(Closed.CLOSED_TWO, Closed.CLOSED_ZERO))
            .byName(Map.of("k", Closed.CLOSED_ZERO))
            .choice(Closed.CLOSED_ONE)
            .fromOne(FromOne.FROM_THREE)
            .fromOnes(List.of(FromOne.FROM_ONE, FromOne.FROM_THREE))
            .open(Open.OPEN_FIVE)
            .build();
    return List.of(
        build(jacksonLossless(FAMILY, "required-at-zero", zero)),
        build(
            jacksonLossless(
                FAMILY,
                "holds-required",
                HoldsRequired.builder().one(inner).many(List.of(inner)).build())),
        build(jacksonLossless(FAMILY, "defaults-unset", Defaults.builder().build())),
        build(jacksonLossless(FAMILY, "defaults-set", set)),
        build(jacksonLossless(FAMILY, "closed-enums", enums)),
        build(
            jacksonLossless(
                FAMILY,
                "limited",
                Limited.builder()
                    .key("k")
                    .data(LimitData.builder().limit(10).build())
                    .more(MoreData.builder().label("l").build())
                    .build())),
        build(jacksonLossless(FAMILY, "closed-enums-unset", ClosedEnums.builder().build())));
  }
}
