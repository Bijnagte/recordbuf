package bijnagte.recordbuf.fixture.jsonschema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON the fixture records produce, frozen in the Jackson goldens and live, validates against
 * their output definitions, and against their input definitions, because a record reads what it
 * writes. A case whose Jackson
 * outcome is not applicable (a record generated with the Jackson surface off) has no schema and is
 * skipped.
 *
 * <p>A failure here is a schema bug first: the goldens are frozen, so a golden that does not
 * validate means the schema does not describe what Jackson writes.
 */
class JsonSchemaGoldenValidationTest {

  private static final JsonSchemaRegistry SCHEMAS = JsonSchemaRegistry.instance();
  private static final GoldenStore STORE = GoldenStore.classpath();
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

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
                  assertValid(goldenCase.record().getClass(), golden, label);
                  assertRequiredIsStrict(goldenCase.record().getClass(), golden, label);
                }));
        nodes.add(
            DynamicTest.dynamicTest(
                label + " live",
                () ->
                    assertValid(
                        goldenCase.record().getClass(),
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

  /**
   * The schemas of runs that schema_inputs.proto cannot reach: the test protos and the editions
   * protos.
   */
  private static final List<String> OTHER_RUNS = List.of("/delimited.schema.json", "/editions_2023.schema.json", "/editions_2024.schema.json", "/editions_2026.schema.json", "/graphql_edges.schema.json", "/graphql_edges_parts.schema.json", "/graphql_inputs.schema.json", "/graphql_inputs_parts.schema.json", "/graphql_views.schema.json", "/graphql_views_parts.schema.json", "/iface_marker.schema.json", "/jackson_full.schema.json", "/java_annotations.schema.json", "/json_compat.schema.json", "/legacy_settings.schema.json", "/proto3_uses_editions.schema.json");

  /** A new top-level message of the main fixtures belongs in {@code schema_inputs.proto}. */
  @Test
  void everyMainFixtureMessageIsAnInput() {
    List<String> missing = new ArrayList<>();
    for (String path : SCHEMAS.paths()) {
      if (OTHER_RUNS.stream().anyMatch(path::endsWith)) {
        continue;
      }
      JsonNode definitions = SCHEMAS.document(path).path("$defs");
      for (String name : definitions.propertyNames()) {
        if (!name.contains(".")
            && !name.endsWith("Input")
            && definitions.path(name).path("type").asString().equals("object")
            && !definitions.has(name + "Input")) {
          missing.add(path + " " + name);
        }
      }
    }
    assertEquals(List.of(), missing);
  }

  private static void assertValid(Class<?> record, String json, String label) {
    assertValid(SCHEMAS.outputOf(record), json, label + " output");
    SCHEMAS.inputOf(record).ifPresent(input -> assertValid(input, json, label + " input"));
  }

  private static void assertValid(Schema schema, String json, String label) {
    List<String> errors = JsonSchemaRegistry.errors(schema, json);
    assertTrue(errors.isEmpty(), label + " does not validate: " + errors + "\n" + json);
  }

  /** The output definition misses each required property when it is gone. */
  private static void assertRequiredIsStrict(Class<?> record, String json, String label) {
    for (String name : SCHEMAS.requiredOutput(record)) {
      ObjectNode without = (ObjectNode) MAPPER.readTree(json);
      assertNotNull(without.remove(name), label + " has no " + name);
      assertFalse(
          JsonSchemaRegistry.errors(SCHEMAS.outputOf(record), without.toString()).isEmpty(),
          label + " validates without " + name);
    }
  }
}
