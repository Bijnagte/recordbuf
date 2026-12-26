package bijnagte.recordbuf.fixture.avronative;

import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenCaseRegistry;
import bijnagte.recordbuf.fixture.golden.GoldenCaseSource;
import bijnagte.recordbuf.fixture.golden.format.MessageTypes;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

/**
 * A guard against a vacuous Avro run: the golden matrix passes trivially for a case whose record
 * has no Avro binding, so this counts the cases whose record has a native converter and requires
 * most of the corpus to have one.
 */
class NativeAvroBindingsTest {

  private static final int MINIMUM_BOUND_CASES = 50;

  @Test
  void moreThanFiftyGoldenCaseRecordsHaveANativeConverter() {
    int bound = 0;
    for (GoldenCaseSource source : GoldenCaseRegistry.sources()) {
      for (GoldenCase goldenCase : source.cases()) {
        if (hasNativeConverter(MessageTypes.of(goldenCase.record()))) {
          bound++;
        }
      }
    }
    assertTrue(
        bound > MINIMUM_BOUND_CASES, "golden case records with a native converter: " + bound);
  }

  private static boolean hasNativeConverter(Class<?> recordType) {
    try {
      Class<?> converter =
          Class.forName(
              recordType.getPackageName() + "." + recordType.getSimpleName() + "AvroConverter",
              false,
              recordType.getClassLoader());
      for (Method method : converter.getMethods()) {
        if (method.getName().equals("fromRecord")
            && method.getParameterCount() == 1
            && method.getParameterTypes()[0] == recordType) {
          return true;
        }
      }
      return false;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }
}
