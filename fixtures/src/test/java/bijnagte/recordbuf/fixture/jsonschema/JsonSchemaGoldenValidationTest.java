package bijnagte.recordbuf.fixture.jsonschema;

import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenCase.NotApplicable;
import bijnagte.recordbuf.fixture.golden.GoldenCaseRegistry;
import bijnagte.recordbuf.fixture.golden.GoldenCaseSource;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import bijnagte.recordbuf.fixture.golden.format.JacksonFormat;
import com.networknt.schema.Schema;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The JSON the fixture records produce validates against their generated schemas: the frozen
 * Jackson goldens (R11) and the live output of the built records (R12). A case whose Jackson
 * outcome is not applicable (a record generated with the Jackson surface off) has no schema and is
 * skipped.
 *
 * <p>A failure here is a schema bug first: the goldens are frozen, so a golden that does not
 * validate means the schema does not describe what Jackson writes.
 */
class JsonSchemaGoldenValidationTest {

  private static final JsonSchemaRegistry SCHEMAS = JsonSchemaRegistry.instance();
  private static final GoldenStore STORE = GoldenStore.classpath();

  @TestFactory
  Stream<DynamicNode> jacksonOutputValidatesAgainstTheGeneratedSchema() {
    List<DynamicNode> nodes = new ArrayList<>();
    for (GoldenCaseSource source : GoldenCaseRegistry.sources()) {
      JacksonFormat jackson = jacksonFormatOf(source);
      if (jackson == null) {
        continue;
      }
      for (GoldenCase goldenCase : source.cases()) {
        if (goldenCase.outcomeFor(jackson) instanceof NotApplicable) {
          continue;
        }
        String label = goldenCase.family() + "/" + goldenCase.name();
        nodes.add(
            DynamicTest.dynamicTest(
                label + " golden",
                () -> {
                  String golden =
                      STORE.loadText(goldenCase.family(), goldenCase.name(), "jackson.json");
                  assertValid(SCHEMAS.forRecord(goldenCase.record().getClass()), golden, label);
                }));
        nodes.add(
            DynamicTest.dynamicTest(
                label + " live",
                () ->
                    assertValid(
                        SCHEMAS.forRecord(goldenCase.record().getClass()),
                        jackson.serialize(goldenCase.record()),
                        label)));
      }
    }
    assertTrue(nodes.size() > 100, "expected the whole corpus, got " + nodes.size() + " tests");
    return nodes.stream();
  }

  private static JacksonFormat jacksonFormatOf(GoldenCaseSource source) {
    for (GoldenFormat format : source.formats()) {
      if (format instanceof JacksonFormat jackson) {
        return jackson;
      }
    }
    return null;
  }

  private static void assertValid(Schema schema, String json, String label) {
    List<String> errors = JsonSchemaRegistry.errors(schema, json);
    assertTrue(errors.isEmpty(), label + " does not validate: " + errors + "\n" + json);
  }
}
