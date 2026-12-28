package bijnagte.recordbuf.fixture.golden;

import bijnagte.recordbuf.fixture.all.CollectionCases;
import bijnagte.recordbuf.fixture.all.CombinedCases;
import bijnagte.recordbuf.fixture.all.EnumCases;
import bijnagte.recordbuf.fixture.all.FormatFieldCases;
import bijnagte.recordbuf.fixture.all.OneofCases;
import bijnagte.recordbuf.fixture.all.ScalarCases;
import bijnagte.recordbuf.fixture.all.SurfaceCases;
import bijnagte.recordbuf.fixture.all.WktCases;
import bijnagte.recordbuf.fixture.identity.IdentityCases;
import bijnagte.recordbuf.fixture.inline.InlineOneofCases;
import bijnagte.recordbuf.fixture.sealed.SealedCases;
import bijnagte.recordbuf.fixture.jackson.JacksonKnobsCases;
import bijnagte.recordbuf.fixture.jackson.JacksonRoundTripCases;
import bijnagte.recordbuf.fixture.jackson.JsonCompatCases;
import bijnagte.recordbuf.fixture.javatype.FormatCases;
import bijnagte.recordbuf.fixture.odd.OddNamesCases;
import bijnagte.recordbuf.fixture.proto2.Proto2Cases;
import bijnagte.recordbuf.fixture.reserved.ReservedNamesCases;
import bijnagte.recordbuf.fixture.unrecognized.UnrecognizedCases;
import bijnagte.recordbuf.fixture.view.ViewCases;
import bijnagte.recordbuf.fixture.viewcross.ViewCrossCases;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * The explicit list of {@link GoldenCaseSource}s the {@code seedGoldens} task walks. A new family
 * of golden cases is seedable once its source is added to {@link #sources()}.
 */
public final class GoldenCaseRegistry {

  private GoldenCaseRegistry() {}

  /** Returns every registered case source, in the order the seeder walks them. */
  public static List<GoldenCaseSource> sources() {
    List<GoldenCaseSource> sources =
        new ArrayList<>(
            List.of(
        new ScalarCases(),
        new CollectionCases(),
        new CombinedCases(),
        new EnumCases(),
        new OneofCases(),
        new WktCases(),
        new FormatFieldCases(),
        new SurfaceCases(),
        new AdapterGoldenCases(),
        new JacksonRoundTripCases(),
        new JacksonKnobsCases(),
        new JsonCompatCases(),
        new FormatCases(),
        new ViewCases(),
        new ViewCrossCases(),
        new IdentityCases(),
        new InlineOneofCases(),
        new SealedCases(),
        new ReservedNamesCases(),
        new OddNamesCases(),
        new UnrecognizedCases(),
                new Proto2Cases()));
    // The cases of the editions files, which are not compiled when their protos are left out.
    ServiceLoader.load(GoldenCaseSource.class).forEach(sources::add);
    return List.copyOf(sources);
  }
}
