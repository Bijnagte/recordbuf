package bijnagte.recordbuf.fixture.golden;

import bijnagte.recordbuf.fixture.all.CollectionCases;
import bijnagte.recordbuf.fixture.all.CombinedCases;
import bijnagte.recordbuf.fixture.all.EnumCases;
import bijnagte.recordbuf.fixture.all.FormatFieldCases;
import bijnagte.recordbuf.fixture.all.ScalarCases;
import bijnagte.recordbuf.fixture.all.SurfaceCases;
import bijnagte.recordbuf.fixture.annotations.AnnotationsCases;
import bijnagte.recordbuf.fixture.avrologicaltypes.AvroLogicalCases;
import bijnagte.recordbuf.fixture.avrooneof.AvroOneofCases;
import bijnagte.recordbuf.fixture.avrorecursive.AvroRecursiveCases;
import bijnagte.recordbuf.fixture.avrosingular.AvroSingularCases;
import bijnagte.recordbuf.fixture.avrostructured.AvroStructuredCases;
import bijnagte.recordbuf.fixture.avrowrappers.AvroWrappersCases;
import bijnagte.recordbuf.fixture.edgenames.EdgeNamesCases;
import bijnagte.recordbuf.fixture.identity.IdentityCases;
import bijnagte.recordbuf.fixture.jackson.JacksonDynamicWktCases;
import bijnagte.recordbuf.fixture.jackson.JacksonKnobsCases;
import bijnagte.recordbuf.fixture.jackson.JacksonOneofCases;
import bijnagte.recordbuf.fixture.jackson.JacksonRoundTripCases;
import bijnagte.recordbuf.fixture.jacksonformat.JacksonFormatCases;
import bijnagte.recordbuf.fixture.javatype.FormatCases;
import bijnagte.recordbuf.fixture.oneof.OneofCases;
import bijnagte.recordbuf.fixture.oneofnames.OneofNamesCases;
import bijnagte.recordbuf.fixture.oneoforder.OneofOrderCases;
import bijnagte.recordbuf.fixture.oneofwkt.OneofWktCases;
import bijnagte.recordbuf.fixture.view.ViewCases;
import bijnagte.recordbuf.fixture.viewcross.ViewCrossCases;
import bijnagte.recordbuf.fixture.wellknown.WktCases;
import java.util.List;

/**
 * The explicit list of {@link GoldenCaseSource}s the {@code seedGoldens} task walks. A new family
 * of golden cases is seedable once its source is added to {@link #sources()}.
 */
public final class GoldenCaseRegistry {

  private GoldenCaseRegistry() {}

  /** Returns every registered case source, in the order the seeder walks them. */
  public static List<GoldenCaseSource> sources() {
    return List.of(
        new ScalarCases(),
        new CollectionCases(),
        new CombinedCases(),
        new EnumCases(),
        new bijnagte.recordbuf.fixture.all.OneofCases(),
        new bijnagte.recordbuf.fixture.all.WktCases(),
        new FormatFieldCases(),
        new SurfaceCases(),
        new AdapterGoldenCases(),
        new JacksonRoundTripCases(),
        new JacksonDynamicWktCases(),
        new JacksonOneofCases(),
        new JacksonFormatCases(),
        new JacksonKnobsCases(),
        new WktCases(),
        new OneofCases(),
        new OneofOrderCases(),
        new OneofWktCases(),
        new EdgeNamesCases(),
        new OneofNamesCases(),
        new AnnotationsCases(),
        new AvroOneofCases(),
        new AvroWrappersCases(),
        new AvroStructuredCases(),
        new AvroSingularCases(),
        new AvroRecursiveCases(),
        new FormatCases(),
        new AvroLogicalCases(),
        new ViewCases(),
        new ViewCrossCases(),
        new IdentityCases());
  }
}
