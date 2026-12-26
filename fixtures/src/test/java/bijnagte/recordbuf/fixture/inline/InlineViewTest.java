package bijnagte.recordbuf.fixture.inline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.inline.rec.Cat;
import bijnagte.recordbuf.fixture.inline.rec.Curl;
import bijnagte.recordbuf.fixture.inline.rec.Dog;
import bijnagte.recordbuf.fixture.inline.rec.Horse;
import bijnagte.recordbuf.fixture.inline.rec.Listing;
import bijnagte.recordbuf.fixture.inline.rec.MaybePet;
import bijnagte.recordbuf.fixture.inline.rec.PetData;
import bijnagte.recordbuf.fixture.inline.rec.PetRecord;
import bijnagte.recordbuf.fixture.inline.rec.Stable;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Inline oneofs in flattened views, and inline members that flatten views and have oneofs. */
class InlineViewTest {

  private static final JsonMapper M = JsonMapper.builder().build();

  private static final String STRAY =
      "{\"id\":\"1\",\"kind\":\"dog\",\"breed\":\"Lab\",\"indoor\":\"yes\",\"x\":1}";

  @Test
  void theCompositeKeepsWhatNoMemberHas() {
    PetRecord required = M.readValue(STRAY, PetRecord.class);
    MaybePet nullable = M.readValue(STRAY, MaybePet.class);
    Listing deeper = M.readValue(STRAY, Listing.class);

    Dog dog = Dog.builder().breed("Lab").build();
    assertEquals(dog, required.kind());
    assertEquals(dog, nullable.kind());
    assertEquals(dog, deeper.kind());
    Map<String, JsonNode> extras =
        Map.of("indoor", M.readTree("\"yes\""), "x", M.readTree("1"));
    assertEquals(extras, required.jsonExtras());
    assertEquals(extras, nullable.jsonExtras());
    assertEquals(extras, deeper.jsonExtras());
    assertEquals(Map.of(), required.data().jsonExtras());
  }

  @ParameterizedTest
  @ValueSource(classes = {PetRecord.class, MaybePet.class, Listing.class})
  void aMissingDiscriminatorFails(Class<?> type) {
    JacksonException e =
        assertThrows(
            JacksonException.class, () -> M.readValue("{\"id\":\"1\",\"breed\":\"Lab\"}", type));

    assertTrue(String.valueOf(e.getMessage()).contains("\"kind\" is missing"), e.getMessage());
  }

  @Test
  void aNullableViewIsThereWhenItsDiscriminatorIs() {
    assertNull(M.readValue("{\"id\":\"1\",\"breed\":null}", MaybePet.class).data());
    assertEquals(
        PetData.builder().kind(Cat.builder().build()).build(),
        M.readValue("{\"kind\":\"cat\"}", MaybePet.class).data());
  }

  @Test
  void theBuilderOfACompositeForgetsWhatTheJsonSaid() {
    Cat cat = Cat.builder().indoor(true).build();
    JsonNode expected =
        M.readTree("{\"id\":\"1\",\"name\":\"\",\"kind\":\"cat\",\"indoor\":true,\"x\":1}");

    PetRecord record = M.readValue(STRAY, PetRecord.class);
    assertEquals(expected, M.valueToTree(record.toBuilder().kind(cat).build()));
    assertEquals(
        expected,
        M.valueToTree(record.toBuilder().data(PetData.builder().kind(cat).build()).build()));
    JsonNode none = M.valueToTree(record.toBuilder().kind(null).build());
    assertEquals(M.readTree("{\"id\":\"1\",\"name\":\"\",\"x\":1}"), none);

    Listing listing = M.readValue(STRAY, Listing.class).toBuilder().kind(cat).build();
    assertEquals(Map.of("x", M.readTree("1")), listing.jsonExtras());
  }

  @Test
  void aMemberFlattensItsViewsAndHasAnInlineOneofItself() {
    Stable stable =
        M.readValue(
            "{\"animal\":\"horse\",\"height\":170,\"coat\":\"curl\",\"radius\":3,\"x\":1}",
            Stable.class);

    Horse horse = assertInstanceOf(Horse.class, stable.animal());
    assertEquals(170, horse.height());
    assertNull(horse.shoes());
    assertEquals(Curl.builder().radius(3).build(), horse.coat());
    assertEquals(Map.of("x", M.readTree("1")), stable.jsonExtras());

    Horse shod =
        assertInstanceOf(
            Horse.class,
            M.readValue("{\"animal\":\"horse\",\"metal\":\"iron\"}", Stable.class).animal());
    assertNotNull(shod.shoes());
    assertNull(shod.coat());
  }

  @Test
  void theInnerDiscriminatorIsNeededToo() {
    JacksonException e =
        assertThrows(
            JacksonException.class,
            () -> M.readValue("{\"animal\":\"horse\",\"radius\":3}", Stable.class));

    assertTrue(String.valueOf(e.getMessage()).contains("\"coat\" is missing"), e.getMessage());
    assertTrue(
        String.valueOf(
                assertThrows(
                        JacksonException.class,
                        () -> M.readValue("{\"coat\":\"curl\"}", Stable.class))
                    .getMessage())
            .contains("\"animal\" is missing"));
  }

  @Test
  void aStrayPropertyOfTheInnerOneofIsKept() {
    Stable stable =
        M.readValue(
            "{\"animal\":\"horse\",\"coat\":\"curl\",\"shiny\":true}", Stable.class);

    JsonNode json = M.valueToTree(stable);
    assertEquals(true, json.get("shiny").asBoolean());
    assertEquals(stable, M.readValue(json.toString(), Stable.class));
    assertNotNull(Objects.requireNonNull(stable.animal()));
  }
}
