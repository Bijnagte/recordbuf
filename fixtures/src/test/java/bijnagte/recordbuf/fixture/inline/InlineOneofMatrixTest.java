package bijnagte.recordbuf.fixture.inline;

import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

/**
 * The {@code inline} golden family (see {@link InlineOneofCases}): the members of a oneof beside
 * the discriminator in Jackson JSON, and nested in every other format, forward and reverse.
 */
class InlineOneofMatrixTest {

  private static final InlineOneofCases SOURCE = new InlineOneofCases();

  @TestFactory
  Stream<DynamicNode> inlineCases_matchTheirGoldensForwardAndReverse() {
    return GoldenMatrix.of(GoldenStore.classpath(), SOURCE.formats()).tests(SOURCE.cases());
  }
}
