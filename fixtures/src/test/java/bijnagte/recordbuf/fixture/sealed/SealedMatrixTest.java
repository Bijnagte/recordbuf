package bijnagte.recordbuf.fixture.sealed;

import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

/** The {@code sealed} golden family (see {@link SealedCases}) in every format, both ways. */
class SealedMatrixTest {

  private static final SealedCases SOURCE = new SealedCases();

  @TestFactory
  Stream<DynamicNode> sealedCases_matchTheirGoldensForwardAndReverse() {
    return GoldenMatrix.of(GoldenStore.classpath(), SOURCE.formats()).tests(SOURCE.cases());
  }
}
