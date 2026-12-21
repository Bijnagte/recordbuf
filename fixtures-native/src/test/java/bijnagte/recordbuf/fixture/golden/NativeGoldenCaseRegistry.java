package bijnagte.recordbuf.fixture.golden;

import bijnagte.recordbuf.fixture.corpus.TestAllTypesCorpusCases;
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
    return List.of(new TestAllTypesCorpusCases());
  }
}
