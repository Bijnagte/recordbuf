package bijnagte.recordbuf.fixture.viewcross;

import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

/**
 * The {@code viewcross} golden family (see {@link ViewCrossCases}): a composite flattening a view
 * declared in another proto package, checked forward and reverse in each format that applies, the
 * Avro formats through the wrapper.
 */
class ViewCrossMatrixTest {

  private static final ViewCrossCases SOURCE = new ViewCrossCases();

  @TestFactory
  Stream<DynamicNode> viewCrossCases_matchTheirGoldensForwardAndReverse() {
    return GoldenMatrix.of(GoldenStore.classpath(), SOURCE.formats()).tests(SOURCE.cases());
  }
}
