package bijnagte.recordbuf.fixture.golden.format;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.avro.wrapper.RecordWrapper;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenCaseRegistry;
import bijnagte.recordbuf.fixture.golden.GoldenCaseSource;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The wrapper's three Avro paths agree for the record of every registered golden case that has a
 * wrapper, whether or not its case checks an Avro golden: the custom coders and the indexed {@code
 * get} and {@code put} write the same bytes, and every path (custom, indexed, and a writer with
 * reversed field order) reads those bytes back to the same record the custom path does.
 *
 * <p>This is not a golden check: it needs no golden, so it also runs the wrappers of messages whose
 * cases leave Avro out.
 */
class AvroPathsAgreeTest {

  @TestFactory
  Stream<DynamicNode> everyCaseRecordWithAWrapper_agreesAcrossThePaths() {
    List<DynamicNode> tests = new ArrayList<>();
    for (GoldenCaseSource source : GoldenCaseRegistry.sources()) {
      for (GoldenCase goldenCase : source.cases()) {
        if (AvroTypes.bindingFor(MessageTypes.of(goldenCase.record()))
            .filter(AvroTypes.Binding::isWrapper)
            .isPresent()) {
          tests.add(
              DynamicTest.dynamicTest(
                  goldenCase.family() + "/" + goldenCase.name(),
                  () -> assertPathsAgree(goldenCase.record())));
        }
      }
    }
    assertTrue(tests.size() > 50, "wrapper cases found: " + tests.size());
    return tests.stream();
  }

  /**
   * The default record of every wrapper in the generated output (the record a wrapper nothing
   * populated holds), where the record's constraints allow one: a message with a required field has
   * no valid default and is left out.
   */
  @TestFactory
  Stream<DynamicNode> everyWrapperWithAValidDefaultRecord_agreesAcrossThePaths() {
    List<DynamicNode> tests = new ArrayList<>();
    AvroTypes.wrappersByRecord(AvroPathsAgreeTest.class.getClassLoader())
        .forEach((recordType, wrapperType) -> {
          Object record;
          try {
            record = ((RecordWrapper<?, ?>) wrapperType.getConstructor().newInstance()).record();
          } catch (RecordViolationException required) {
            return;
          } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(wrapperType.getName(), e);
          }
          tests.add(DynamicTest.dynamicTest(recordType.getName(), () -> assertPathsAgree(record)));
        });
    assertTrue(tests.size() > 50, "default records found: " + tests.size());
    return tests.stream();
  }

  private static void assertPathsAgree(Object record) throws Exception {
    AvroBinaryFormat custom = new AvroBinaryFormat();
    byte[] bytes = custom.serialize(record);
    Object expected = custom.deserialize(bytes, MessageTypes.of(record));
    for (GoldenFormat variant : custom.variants()) {
      GoldenFormat.Binary path = (GoldenFormat.Binary) variant;
      if (!path.reverseOnly()) {
        assertArrayEquals(bytes, path.serialize(record), path.label());
      }
      assertEquals(expected, path.deserialize(bytes, MessageTypes.of(record)), path.label());
    }
  }
}
