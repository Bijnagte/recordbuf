package bijnagte.recordbuf.fixture.identity;

import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

/**
 * The {@code identity} golden family (see {@link IdentityCases}): a record whose Avro graph crosses
 * a proto package, checked forward and reverse in each format that applies, the Avro formats
 * through the wrapper.
 */
class IdentityMatrixTest {

  private static final IdentityCases SOURCE = new IdentityCases();

  @TestFactory
  Stream<DynamicNode> identityCases_matchTheirGoldensForwardAndReverse() {
    return GoldenMatrix.of(GoldenStore.classpath(), SOURCE.formats()).tests(SOURCE.cases());
  }
}
