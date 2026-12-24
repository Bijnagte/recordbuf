package bijnagte.recordbuf.fixture.jsonschema;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.fixture.all.rec.JdkValues;
import bijnagte.recordbuf.fixture.all.rec.JsonKnobs;
import bijnagte.recordbuf.fixture.all.rec.OneofWkt;
import bijnagte.recordbuf.fixture.all.rec.Wkts;
import com.networknt.schema.Schema;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The input definitions accept the forms of a well-known type that the record reads, and no other:
 * the schema and Jackson have to agree on every payload.
 */
class JsonSchemaReadFormsTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"at\":\"2026-01-01T00:00:00Z\"}",
        "{\"at\":\"2026-01-01T00:00:00+01:00\"}",
        "{\"at\":\"yesterday\"}",
        "{\"at\":1}",
        "{\"at\":1.5}",
        "{\"at\":true}",
        "{\"at\":null}",
        "{\"at\":{\"seconds\":\"1\",\"nanos\":2}}",
        "{\"at\":{\"seconds\":1}}",
        "{\"at\":{}}",
        "{\"whens\":[{\"seconds\":1},\"2026-01-01T00:00:00Z\",1]}",
        "{\"whens\":[1.5]}",
        "{\"span\":\"PT1.5S\"}",
        "{\"span\":\"1.5s\"}",
        "{\"span\":1}",
        "{\"span\":1.5}",
        "{\"span\":{\"seconds\":\"1\",\"nanos\":2}}",
        "{\"mask\":[\"a.b\"]}",
        "{\"mask\":\"a.b\"}",
        "{\"mask\":[1]}",
        "{\"i64\":7}",
        "{\"i64\":\"7\"}",
        "{\"i64\":\"seven\"}",
        "{\"u64\":18446744073709551615}",
        "{\"u64\":\"18446744073709551615\"}",
        "{\"u64\":-1}",
        "{\"u32\":4294967295}",
        "{\"u32\":4294967296}",
        "{\"empty\":{}}"
      })
  void wellKnownTypes(String json) {
    assertAgrees(Wkts.class, json);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"span\":{\"seconds\":\"1\",\"nanos\":2}}",
        "{\"span\":\"PT1S\"}",
        "{\"span\":1}",
        "{\"span\":1.5}"
      })
  void theCanonicalFormReadsTheOthersToo(String json) {
    assertAgrees(JsonKnobs.class, json);
  }

  /** An explicit null is a value of a {@code Value} or {@code Any} member, and no other's. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"v\":\"value\",\"value\":null}",
        "{\"value\":null}",
        "{\"value\":null,\"text\":\"x\"}",
        "{\"value\":1,\"text\":null}",
        "{\"v\":\"text\",\"text\":\"x\"}",
        "{\"v\":\"value\"}"
      })
  void oneofMembersThatHoldJsonNull(String json) {
    assertAgrees(OneofWkt.class, json);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"weekday\":null}",
        "{\"weekday\":\"MONDAY\"}",
        "{\"weekday\":\"SOMEDAY\"}",
        "{\"month\":null}"
      })
  void namesOfJdkEnums(String json) {
    assertAgrees(JdkValues.class, json);
  }

  /** A record puts no deserializer on a map value, so Jackson reads it as it reads any other. */
  @Test
  void jacksonReadsATemporalMapValueInItsOwnForms() {
    var times = new TypeReference<Map<String, Instant>>() {};
    var spans = new TypeReference<Map<String, Duration>>() {};
    for (String form : List.of("\"2026-01-01T00:00:00Z\"", "1", "1.5")) {
      assertDoesNotThrow(() -> MAPPER.readValue("{\"a\":" + form + "}", times), form);
    }
    for (String form : List.of("\"PT1.5S\"", "1", "1.5")) {
      assertDoesNotThrow(() -> MAPPER.readValue("{\"a\":" + form + "}", spans), form);
    }
    String object = "{\"a\":{\"seconds\":1,\"nanos\":2}}";
    assertThrows(JacksonException.class, () -> MAPPER.readValue(object, times));
    assertThrows(JacksonException.class, () -> MAPPER.readValue(object, spans));
  }

  private static void assertAgrees(Class<?> record, String json) {
    Schema input = JsonSchemaRegistry.instance().inputOf(record).orElseThrow();
    List<String> errors = JsonSchemaRegistry.errors(input, json);
    boolean reads;
    try {
      MAPPER.readValue(json, record);
      reads = true;
    } catch (JacksonException e) {
      reads = false;
    }
    assertEquals(reads, errors.isEmpty(), json + " reads: " + reads + ", schema: " + errors);
  }
}
