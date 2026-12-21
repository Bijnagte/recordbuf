package bijnagte.recordbuf.fixture.avronative;

import bijnagte.recordbuf.fixture.golden.GoldenCaseRegistry;
import bijnagte.recordbuf.fixture.golden.GoldenCaseSource;
import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

/**
 * Every registered golden case, in the Avro binary and Avro JSON formats, forward and reverse,
 * against the native Avro classes and converters. The goldens are the ones the fixtures check the
 * wrappers with, so native mode and wrapper mode are held to the same bytes and text. The build
 * limits the matrix to the Avro formats ({@value GoldenMatrix#FORMATS_PROPERTY}); the golden
 * adapters take the converter path because the converter class exists.
 */
class NativeAvroGoldenMatrixTest {

  @TestFactory
  Stream<DynamicNode> everyAvroGolden_matchesForwardAndReverse() {
    return GoldenCaseRegistry.sources().stream().map(NativeAvroGoldenMatrixTest::container);
  }

  private static DynamicNode container(GoldenCaseSource source) {
    return DynamicContainer.dynamicContainer(
        source.getClass().getSimpleName(),
        GoldenMatrix.of(GoldenStore.classpath(), source.formats()).tests(source.cases()));
  }
}
