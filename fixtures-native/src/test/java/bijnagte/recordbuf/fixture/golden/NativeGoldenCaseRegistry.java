package bijnagte.recordbuf.fixture.golden;

import bijnagte.recordbuf.fixture.canonicalformat.CanonicalFormatCases;
import bijnagte.recordbuf.fixture.corpus.TestAllTypesCorpusCases;
import bijnagte.recordbuf.fixture.interopbytes.InteropBytesCases;
import bijnagte.recordbuf.fixture.interopdynamic.InteropDynamicCases;
import bijnagte.recordbuf.fixture.interopenum.InteropEnumCases;
import bijnagte.recordbuf.fixture.interopmapvalues.InteropMapValuesCases;
import bijnagte.recordbuf.fixture.interopnames.InteropNamesCases;
import bijnagte.recordbuf.fixture.interoponeof.InteropOneofCases;
import bijnagte.recordbuf.fixture.interopoptionalenum.InteropOptionalEnumCases;
import bijnagte.recordbuf.fixture.interopwkt.InteropWktCases;
import java.util.List;

/**
 * The native-only {@link GoldenCaseSource}s: families whose cases need generated protobuf-java
 * reference classes or {@code protobuf-java-util}, so they run only in the native fixture module.
 * The seeder walks these together with {@link GoldenCaseRegistry#sources()}.
 */
public final class NativeGoldenCaseRegistry {

  private NativeGoldenCaseRegistry() {}

  /** Returns every native-only case source, in the order the seeder walks them. */
  public static List<GoldenCaseSource> sources() {
    return List.of(
        new TestAllTypesCorpusCases(),
        new CanonicalFormatCases(),
        new InteropNamesCases(),
        new InteropEnumCases(),
        new InteropOptionalEnumCases(),
        new InteropBytesCases(),
        new InteropWktCases(),
        new InteropDynamicCases(),
        new InteropOneofCases(),
        new InteropMapValuesCases());
  }
}
