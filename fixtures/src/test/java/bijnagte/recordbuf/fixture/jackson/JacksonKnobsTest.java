package bijnagte.recordbuf.fixture.jackson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import bijnagte.recordbuf.fixture.jackson.full.rec.Knobs;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code (recordbuf.json_name)} knob on {@link Knobs}: the golden case of family {@code
 * jackson-knobs} (see {@link JacksonKnobsCases}) pins the JSON, and the tests here pin what a
 * golden cannot say: the override is the only name WRITTEN, the previous camelCase name stays
 * readable as an alias, and every field is emitted to every JSON surface.
 */
class JacksonKnobsTest {

  private static final JsonMapper M = new JsonMapper();


  @Test
  void jsonName_replacesTheCamelCaseName() {
    JsonNode json = M.valueToTree(JacksonKnobsCases.knobs());

    assertEquals("shown", json.get("shown_as").asString());
    assertFalse(json.has("displayText"), "the proto3 camelCase name is replaced, not added");
  }

  @Test
  void jsonName_isReadBack() {
    Knobs back = M.readValue("{\"label\":\"l\",\"shown_as\":\"shown\"}", Knobs.class);

    assertEquals("shown", back.displayText());
    assertEquals("shown", back.displayText());
  }

  /**
   * The {@code json_name} override stays readable backwards: the previous proto3 camelCase name
   * remains an alias, so JSON written before the rename still parses (mirroring proto3 JSON, which
   * accepts the original field name alongside {@code json_name}).
   */
  @Test
  void jsonName_overrideKeepsTheCamelCaseNameReadable() {
    Knobs back = M.readValue("{\"label\":\"l\",\"displayText\":\"shown\"}", Knobs.class);

    assertEquals("shown", back.displayText());
  }

  /**
   * There is no way to keep a field off the JSON surface: {@code secret} is written to the JSON
   * just like every other field, and it stays on the wire.
   */
  @Test
  void everyFieldIsOnEverySurface() throws Exception {
    Knobs knobs = JacksonKnobsCases.knobs();

    assertEquals("hidden", M.valueToTree(knobs).get("secret").asString());
    assertEquals(knobs, Knobs.fromBytes(knobs.toByteArray()));
  }
}
