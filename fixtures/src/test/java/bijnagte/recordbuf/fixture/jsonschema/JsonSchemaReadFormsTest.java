package bijnagte.recordbuf.fixture.jsonschema;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.all.rec.JsonKnobs;
import bijnagte.recordbuf.fixture.all.rec.Wkts;
import com.networknt.schema.Schema;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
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
