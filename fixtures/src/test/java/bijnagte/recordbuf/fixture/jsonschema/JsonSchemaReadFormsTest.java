package bijnagte.recordbuf.fixture.jsonschema;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import bijnagte.recordbuf.fixture.all.rec.JdkValues;
import bijnagte.recordbuf.fixture.all.rec.OneofWkt;
import bijnagte.recordbuf.fixture.all.rec.Wkts;
import bijnagte.recordbuf.fixture.inline.rec.Listing;
import bijnagte.recordbuf.fixture.inline.rec.MaybePet;
import bijnagte.recordbuf.fixture.inline.rec.Pet;
import bijnagte.recordbuf.fixture.inline.rec.PetData;
import bijnagte.recordbuf.fixture.inline.rec.PetRecord;
import bijnagte.recordbuf.fixture.inline.rec.Stable;
import bijnagte.recordbuf.fixture.sealed.rec.PlainPetRecord;
import com.networknt.schema.Schema;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The input definitions accept what the record reads, and nothing it does not: the schema and
 * Jackson agree on each of these payloads.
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
        "{\"i64\":\"seven\"}",
        "{\"u64\":18446744073709551615}",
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
        "{\"name\":\"Rex\",\"kind\":\"dog\",\"breed\":\"Lab\"}",
        "{\"kind\":\"dog\"}",
        "{\"kind\":\"dog\",\"breed\":\"Lab\",\"indoor\":\"yes\"}",
        "{\"kind\":\"dog\",\"breed\":[]}",
        "{\"kind\":\"cat\",\"size\":\"SIZE_BIG\"}",
        "{\"kind\":\"dog\",\"size\":\"huge\"}",
        "{\"name\":\"Rex\",\"breed\":\"Lab\"}",
        "{\"name\":\"Rex\",\"breed\":null}",
        "{\"kind\":null}",
        "{\"kind\":null,\"breed\":\"Lab\"}",
        "{\"sku\":\"A-1\"}",
        "{\"sku\":\"A-1\",\"breed\":\"Lab\"}",
        "{\"kind\":\"dog\",\"sku\":\"A-1\"}",
        "{\"kind\":\"dog\",\"sku\":null}",
        "{\"kind\":\"sku\"}",
        "{\"kind\":\"fish\",\"scales\":true}",
        "{\"x\":1}"
      })
  void inlineOneofMembers(String json) {
    assertAgrees(Pet.class, json);
    assertAgrees(PetData.class, json);
    assertAgrees(PetRecord.class, json);
    assertAgrees(MaybePet.class, json);
    assertAgrees(Listing.class, json);
    assertAgrees(bijnagte.recordbuf.fixture.sealed.rec.PetData.class, json);
    assertAgrees(bijnagte.recordbuf.fixture.sealed.rec.PetRecord.class, json);
    assertAgrees(bijnagte.recordbuf.fixture.sealed.rec.Listing.class, json);
    assertAgrees(PlainPetRecord.class, json);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"kind\":\"bird\"}",
        "{\"kind\":\"bird\",\"hatched\":\"2026-01-01T00:00:00Z\"}",
        "{\"kind\":\"text\",\"text\":\"hi\"}",
        "{\"kind\":\"text\",\"text\":{}}",
        "{\"kind\":\"ROCK\"}"
      })
  void inlineOneofMembersWithARequiredFieldOrTheirOwnName(String json) {
    assertAgrees(Pet.class, json);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"animal\":\"horse\",\"height\":1,\"coat\":\"curl\",\"radius\":3}",
        "{\"animal\":\"horse\",\"radius\":3}",
        "{\"animal\":\"horse\",\"metal\":[]}",
        "{\"height\":1}",
        "{\"coat\":\"curl\"}",
        "{\"animal\":\"dog\",\"radius\":3}"
      })
  void inlineOneofMembersThatHaveViewsAndOneofs(String json) {
    assertAgrees(Stable.class, json);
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
        "{\"v\":\"value\"}",
        "{\"v\":null}",
        "{\"v\":\"text\",\"text\":null}",
        "{\"v\":\"text\",\"text\":\"x\",\"value\":1}",
        "{\"text\":\"x\",\"value\":1}"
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

  /** Jackson takes more than the definition offers: one form per value is enough for a client. */
  @ParameterizedTest
  @ValueSource(strings = {"{\"i64\":\"7\"}", "{\"u64\":\"7\"}"})
  void aFormThatReadsButIsNotOffered(String json) {
    assertDoesNotThrow(() -> MAPPER.readValue(json, Wkts.class));
    Schema input = JsonSchemaRegistry.instance().inputOf(Wkts.class).orElseThrow();
    assertFalse(JsonSchemaRegistry.errors(input, json).isEmpty());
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
