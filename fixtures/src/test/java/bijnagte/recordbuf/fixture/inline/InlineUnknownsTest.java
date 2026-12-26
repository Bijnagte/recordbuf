package bijnagte.recordbuf.fixture.inline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.inline.rec.Cat;
import bijnagte.recordbuf.fixture.inline.rec.Dog;
import bijnagte.recordbuf.fixture.inline.rec.Kennel;
import bijnagte.recordbuf.fixture.inline.rec.Listing;
import bijnagte.recordbuf.fixture.inline.rec.MaybePet;
import bijnagte.recordbuf.fixture.inline.rec.Pet;
import bijnagte.recordbuf.fixture.inline.rec.PetRecord;
import bijnagte.recordbuf.fixture.inline.rec.Sale;
import bijnagte.recordbuf.fixture.inline.rec.Stable;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import bijnagte.recordbuf.runtime.Unknown;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Inline oneof members in a service that passes JSON on with {@code keepUnknowns}. */
class InlineUnknownsTest {

  private static final JsonMapper STRICT = JsonMapper.builder().build();

  private final List<Unknown> reported = new ArrayList<>();
  private final JsonMapper mapper =
      JsonMapper.builder().addModule(RecordbufJsonModule.keepUnknowns(reported::add)).build();

  /** What is written has all of {@code json}, and nothing else but defaults of known fields. */
  private <T> T roundTrip(String json, Class<T> type) {
    T record = mapper.readValue(json, type);
    JsonNode written = mapper.readTree(mapper.writeValueAsString(record));
    JsonNode sent = mapper.readTree(json);
    sent.propertyNames().forEach(name -> {
      if (!sent.get(name).isNull()) {
        assertEquals(sent.get(name), written.get(name), () -> name + " of " + written);
      }
    });
    assertEquals(record, mapper.readValue(written.toString(), type), written::toString);
    return record;
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"name\":\"Rex\",\"kind\":\"dog\",\"breed\":\"Lab\"}",
        "{\"kind\":\"dog\"}",
        "{\"kind\":\"dog\",\"breed\":\"Lab\",\"indoor\":\"yes\"}",
        "{\"name\":\"Rex\",\"breed\":\"Lab\"}",
        "{\"name\":\"Rex\",\"breed\":null}",
        "{\"kind\":\"sku\",\"sku\":\"A-1\"}",
        "{\"kind\":\"fish\",\"scales\":true}",
        "{\"kind\":\"fish\",\"breed\":\"Koi\",\"scales\":true}",
        "{\"kind\":\"fish\",\"fish\":{\"fins\":2}}",
        "{\"kind\":\"dog\",\"size\":\"HUGE\",\"breed\":\"Lab\",\"x\":1}",
        "{\"kind\":\"dog\",\"size\":7,\"indoor\":true}"
      })
  void nothingIsLost(String json) {
    roundTrip(json, Pet.class);
    roundTrip(json, PetRecord.class);
    roundTrip(json, MaybePet.class);
    roundTrip(json, Listing.class);
  }

  @Test
  void anUnknownKindIsKeptByNameWithItsPropertiesBeside() {
    Pet pet = roundTrip("{\"kind\":\"fish\",\"scales\":true}", Pet.class);

    assertNull(pet.kind());
    assertEquals("fish", Objects.requireNonNull(pet.kindUnrecognized()).value());
    assertEquals(Map.of("scales", mapper.readTree("true")), pet.jsonExtras());
    assertEquals("kind = fish", String.valueOf(reported.getFirst()));
  }

  @Test
  void aMissingDiscriminatorLeavesTheOneofUnset() {
    Pet pet = roundTrip("{\"breed\":\"Lab\"}", Pet.class);

    assertNull(pet.kind());
    assertEquals(Map.of("breed", mapper.readTree("\"Lab\"")), pet.jsonExtras());
    assertNull(roundTrip("{\"breed\":\"Lab\"}", MaybePet.class).data());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"{\"kind\":\"fish\",\"sku\":\"A-1\"}", "{\"kind\":\"dog\",\"sku\":\"A-1\"}"})
  void aMemberWithItsOwnPropertyStillContradictsAnotherDiscriminator(String json) {
    assertThrows(JacksonException.class, () -> mapper.readValue(json, Pet.class));
  }

  @Test
  void anUnknownEnumOfAMemberIsReportedWhereItWasSent() {
    Kennel kennel =
        mapper.readValue(
            "{\"pets\":[{\"name\":\"a\"},{\"kind\":\"dog\",\"size\":\"HUGE\"}],"
                + "\"byName\":{\"k\":{\"kind\":\"dog\",\"size\":9}}}",
            Kennel.class);

    assertEquals(
        List.of("pets[1].size = HUGE", "byName[k].size = 9"),
        reported.stream().map(String::valueOf).toList());
    assertEquals(kennel, mapper.readValue(mapper.writeValueAsString(kennel), Kennel.class));
    assertEquals(2, kennel.unknowns().size());
    Dog dog = (Dog) Objects.requireNonNull(kennel.pets().get(1).kind());
    assertEquals("HUGE", Objects.requireNonNull(dog.sizeUnrecognized()).value());
  }

  @Test
  void anInlineMemberOfAnInlineMemberKeepsItsOwnUnknowns() {
    Stable stable =
        roundTrip(
            "{\"label\":\"n\",\"animal\":\"horse\",\"coat\":\"wool\",\"height\":3,\"x\":1}",
            Stable.class);

    assertEquals(List.of("coat = wool"), reported.stream().map(String::valueOf).limit(1).toList());
    assertEquals(Map.of("x", mapper.readTree("1")), stable.jsonExtras());
  }

  @Test
  void aViewWithANestedOneofBesideOneWithAnInlineOneof() {
    Sale sale =
        roundTrip(
            "{\"kind\":\"fish\",\"scales\":true,\"method\":\"cash\",\"cash\":{\"coins\":3}}",
            Sale.class);

    assertEquals("fish", Objects.requireNonNull(sale.data().kindUnrecognized()).value());
    assertEquals("cash", Objects.requireNonNull(sale.payment().methodUnrecognized()).value());
  }

  @Test
  void settingTheOneofDropsAnUnknownKind() {
    Pet pet = mapper.readValue("{\"kind\":\"fish\",\"indoor\":1,\"scales\":true}", Pet.class);

    Pet cat = pet.toBuilder().kind(Cat.builder().indoor(true).build()).build();

    assertEquals(
        mapper.readTree("{\"name\":\"\",\"kind\":\"cat\",\"indoor\":true,\"scales\":true}"),
        mapper.readTree(mapper.writeValueAsString(cat)));
  }

  @Test
  void aPlainMapperWritesWithoutTheUnknownValues() {
    Pet pet = mapper.readValue("{\"kind\":\"dog\",\"size\":\"HUGE\"}", Pet.class);

    assertEquals("SIZE_UNSET", STRICT.valueToTree(pet).get("size").asString());
  }

  /** An app's class that unwraps a record says itself where unknown values go: nowhere. */
  public record Wrapped(@JsonUnwrapped Dog dog, int id) {}

  @Test
  void aRecordThatAnAppUnwrapsIsAsBefore() {
    Dog dog = mapper.readValue("{\"size\":\"HUGE\"}", Dog.class);

    String json = mapper.writeValueAsString(new Wrapped(dog, 1));

    assertTrue(json.contains("\"size\":\"SIZE_UNSET\""), json);
  }
}
