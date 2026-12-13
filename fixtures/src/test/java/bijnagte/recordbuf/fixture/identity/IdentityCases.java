package bijnagte.recordbuf.fixture.identity;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.identity.rec.Holder;
import bijnagte.recordbuf.fixture.identityfar.rec.Far;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import java.util.List;

/**
 * The golden cases of family {@code identity}: {@link Holder}, whose {@code item} oneof has a
 * member from another proto package. {@link Far} is declared in {@code identity_far.proto}, so the
 * Avro schema of a holder crosses a package boundary and the case covers it in every format that
 * applies.
 *
 * <ul>
 *   <li>{@code holder-far}: the oneof set to its cross-package {@code far} member, which keeps its
 *       {@code FarValue} wrapper because a case of another package cannot be the sealed interface's
 *       subtype.
 * </ul>
 */
public final class IdentityCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "identity";

  @Override
  public List<GoldenCase> cases() {
    return List.of(build(jacksonLossless(FAMILY, "holder-far", holderFar())));
  }

  /** A holder whose {@code item} oneof holds a {@link Far} of another package. */
  public static Holder holderFar() {
    return Holder.builder()
        .item(new Holder.Item.FarValue(Far.builder().text("far").build()))
        .build();
  }
}
