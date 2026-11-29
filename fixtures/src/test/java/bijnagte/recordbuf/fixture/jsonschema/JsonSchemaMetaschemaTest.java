package bijnagte.recordbuf.fixture.jsonschema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.Error;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;

/**
 * Every generated schema is itself a valid schema of the version it names (R14). Also pins which
 * fixture files get a schema: all of them, except the file that opted out.
 */
class JsonSchemaMetaschemaTest {

  private static final JsonSchemaRegistry SCHEMAS = JsonSchemaRegistry.instance();

  @TestFactory
  Stream<DynamicTest> everyGeneratedSchemaValidatesAgainstTheMetaschema() {
    return SCHEMAS.paths().stream()
        .map(path ->
            DynamicTest.dynamicTest(
                path,
                () -> {
                  JsonNode document = SCHEMAS.document(path);
                  assertEquals(JsonSchemaRegistry.METASCHEMA, document.path("$schema").asString());
                  List<Error> errors = SCHEMAS.metaschema().validate(document);
                  assertTrue(errors.isEmpty(), path + ": " + errors);
                }));
  }

  @Test
  void fixtureFilesGetASchemaAndTheJacksonOffFileDoesNot() {
    List<String> paths = SCHEMAS.paths();

    assertTrue(paths.size() > 20, paths.toString());
    assertTrue(
        paths.contains(
            "jsonschema/bijnagte/recordbuf/fixture/validation/rec/validation.schema.json"),
        paths.toString());
    assertFalse(paths.stream().anyMatch(p -> p.contains("/jackson/off/")), paths.toString());
  }
}
