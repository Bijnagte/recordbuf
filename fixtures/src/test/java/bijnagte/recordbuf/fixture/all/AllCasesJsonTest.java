package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import bijnagte.recordbuf.fixture.all.rec.Dynamics;
import bijnagte.recordbuf.fixture.all.rec.JsonKnobs;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Jackson checks that are not goldens, over {@link JsonKnobs} and {@link Dynamics}: the
 * per-field JSON knobs, the temporal renderings and readers, and the dynamic well-known types
 * through the plain mapper. They replace {@code JacksonFormatTest}, {@code JacksonKnobsTest} and
 * the mapper checks of {@code JacksonDynamicWktTest}.
 */
class AllCasesJsonTest {

  private static final JsonMapper M = new JsonMapper();
  private static final String STRUCT_URL = "type.googleapis.com/google.protobuf.Struct";

  @Test
  void probeRoundTripsThroughJackson() throws Exception {
    JsonKnobs probe = SurfaceCases.probe();

    assertEquals(probe, M.readValue(M.writeValueAsString(probe), JsonKnobs.class));
  }

  @Test
  void readersAcceptTheOtherFormat() throws Exception {
    // `at` (an ISO writer by default) read as the canonical object; `span` (a canonical writer)
    // read as an ISO duration string: each reader accepts all renderings.
    JsonKnobs back =
        M.readValue(
            "{\"at\": {\"seconds\": \"1763614896\", \"nanos\": 789012345},"
                + "\"span\": \"PT3661.5S\","
                + "\"whens\": [\"1970-01-01T00:00:00Z\", \"1970-01-01T00:00:01.25Z\"]}",
            JsonKnobs.class);

    assertEquals(Instant.ofEpochSecond(1_763_614_896L, 789_012_345), back.at());
    assertEquals(Duration.ofSeconds(3661, 500_000_000), back.span());
    assertEquals(Instant.ofEpochSecond(1, 250_000_000), back.whens().get(1));
  }

  @Test
  void jsonName_replacesTheCamelCaseName() {
    JsonNode json = M.valueToTree(SurfaceCases.knobs());

    assertEquals("shown", json.get("shown_as").asString());
    assertFalse(json.has("displayText"), "the proto3 camelCase name is replaced, not added");
  }

  @Test
  void jsonName_isReadBack() {
    JsonKnobs back = M.readValue("{\"label\":\"l\",\"shown_as\":\"shown\"}", JsonKnobs.class);

    assertEquals("shown", back.displayText());
  }

  /**
   * The {@code json_name} override stays readable backwards: the previous proto3 camelCase name
   * remains an alias, so JSON written before the rename still parses.
   */
  @Test
  void jsonName_overrideKeepsTheCamelCaseNameReadable() {
    JsonKnobs back = M.readValue("{\"label\":\"l\",\"displayText\":\"shown\"}", JsonKnobs.class);

    assertEquals("shown", back.displayText());
  }

  /**
   * There is no way to keep a field off the JSON surface: {@code secret} is written to the JSON
   * just like every other field, and it stays on the wire.
   */
  @Test
  void everyFieldIsOnEverySurface() throws Exception {
    JsonKnobs knobs = SurfaceCases.knobs();

    assertEquals("hidden", M.valueToTree(knobs).get("secret").asString());
    assertEquals(knobs, JsonKnobs.fromBytes(knobs.toByteArray()));
  }

  @Test
  void anyKeepsItsTypeUrlAndPayloadThroughTheMapperAndTheCodec() throws Exception {
    assertEquals(STRUCT_URL, WktCases.structAny().get("typeUrl").asString());
    assertEquals("CJYB", WktCases.opaqueAny().get("value").asString(), "opaque payload: base64");
    for (JsonNode payload : List.of(WktCases.structAny(), WktCases.opaqueAny())) {
      Dynamics dynamics = WktCases.dynamics(payload);

      assertEquals(dynamics, M.readValue(M.writeValueAsString(dynamics), Dynamics.class));
      assertEquals(dynamics, Dynamics.fromBytes(dynamics.toByteArray()));
    }
  }

  @Test
  void everyDynamicKindRoundTripsAsNodesThroughTheMapperAndTheCodec() throws Exception {
    Dynamics populated = WktCases.dynamicsPopulated();

    assertEquals(populated, M.readValue(M.writeValueAsString(populated), Dynamics.class));
    // Value numbers are doubles on the wire; the fixture's nodes use decimals so they compare.
    assertEquals(populated, Dynamics.fromBytes(populated.toByteArray()));
  }
}
