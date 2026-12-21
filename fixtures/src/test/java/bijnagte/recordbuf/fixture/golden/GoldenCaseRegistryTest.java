package bijnagte.recordbuf.fixture.golden;

import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

/**
 * Every registered golden case, in every format it applies to, forward and reverse, against the
 * committed goldens. This is the registry-level runner: a source listed in {@link
 * GoldenCaseRegistry} is checked here in every fixture module, so retiring a per-family matrix
 * test never retires the family's cases.
 */
class GoldenCaseRegistryTest {

  @TestFactory
  Stream<DynamicNode> everyRegisteredCase_matchesItsGoldensForwardAndReverse() {
    return GoldenCaseRegistry.sources().stream().map(GoldenCaseRegistryTest::container);
  }

  private static DynamicNode container(GoldenCaseSource source) {
    return DynamicContainer.dynamicContainer(
        source.getClass().getSimpleName(),
        GoldenMatrix.of(GoldenStore.classpath(), source.formats()).tests(source.cases()));
  }
}
