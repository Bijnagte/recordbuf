package bijnagte.recordbuf.fixture.reserved;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.reserved.rec.Plain;
import bijnagte.recordbuf.fixture.reserved.rec.ReservedCarriers;
import bijnagte.recordbuf.fixture.reserved.rec.ReservedNames;
import java.util.List;
import java.util.Map;

/**
 * The golden cases of family {@code reserved}: fields whose Java name a record component cannot
 * have. The component gets a trailing underscore, and the goldens show that no format does.
 *
 * <ul>
 *   <li>{@code names} and {@code names-message-member}: reserved words, record methods and decoder
 *       locals, with each member of the {@code switch} oneof set.
 *   <li>{@code carriers}: fields named like the carriers and like protobuf-java's own methods.
 * </ul>
 */
public final class ReservedNamesCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "reserved";

  @Override
  public List<GoldenCase> cases() {
    ReservedNames names = names();
    return List.of(
        build(jacksonLossless(FAMILY, "names", names)),
        build(
            jacksonLossless(
                FAMILY,
                "names-message-member",
                names.toBuilder().switch_(plain("member")).build())),
        build(jacksonLossless(FAMILY, "carriers", carriers())));
  }

  private static ReservedNames names() {
    return ReservedNames.builder()
        .default_("d")
        .class_(List.of(1, 2))
        .public_(plain("p"))
        .hashCode_(7L)
        .toString_("s")
        .import_(Map.of("k", plain("i")))
        .builder_("b")
        .toByteArray_(true)
        .tag(Map.of("t", 3))
        .in(Map.of("n", plain("in")))
        .switch_(new ReservedNames.Switch.CaseValue("c"))
        .build();
  }

  private static ReservedCarriers carriers() {
    return ReservedCarriers.builder()
        .unknownFields_("u")
        .jsonExtras_(List.of("x", "y"))
        .serializedSize(9)
        .allFields(Map.of("a", "b"))
        .build();
  }

  private static Plain plain(String value) {
    return Plain.builder().package_(value).build();
  }
}
