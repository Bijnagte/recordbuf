package bijnagte.recordbuf.fixture.inline;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.format.ProtobufBinaryFormat;
import bijnagte.recordbuf.fixture.inline.rec.Bird;
import bijnagte.recordbuf.fixture.inline.rec.Cat;
import bijnagte.recordbuf.fixture.inline.rec.Curl;
import bijnagte.recordbuf.fixture.inline.rec.Horse;
import bijnagte.recordbuf.fixture.inline.rec.House;
import bijnagte.recordbuf.fixture.inline.rec.Stable;
import bijnagte.recordbuf.fixture.inline.rec.Dog;
import bijnagte.recordbuf.fixture.inline.rec.Faraway;
import bijnagte.recordbuf.fixture.inline.rec.Kennel;
import bijnagte.recordbuf.fixture.inline.rec.NestedPet;
import bijnagte.recordbuf.fixture.inline.rec.Owner;
import bijnagte.recordbuf.fixture.inline.rec.Pet;
import bijnagte.recordbuf.fixture.inline.rec.Size;
import bijnagte.recordbuf.fixture.inline.rec.Text;
import bijnagte.recordbuf.json.JsonViolations;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import com.fasterxml.jackson.annotation.Nulls;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What a plain mapper makes of JSON with inline oneof members, apart from the goldens. */
class InlineOneofTest {

  private static final JsonMapper M = JsonMapper.builder().build();

  private static Pet read(String json) {
    return M.readValue(json, Pet.class);
  }

  private static JsonNode tree(Object record) {
    return M.valueToTree(record);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"name\":\"Rex\",\"kind\":\"dog\",\"breed\":\"Lab\",\"size\":\"SIZE_BIG\",\"tag\":\"\"}",
        "{\"size\":\"SIZE_BIG\",\"tag\":\"\",\"kind\":\"dog\",\"breed\":\"Lab\",\"name\":\"Rex\"}",
        "{\"breed\":\"Lab\",\"tag\":\"\",\"size\":\"SIZE_BIG\",\"name\":\"Rex\",\"kind\":\"dog\"}"
      })
  void theOrderOfThePropertiesDoesNotMatter(String json) {
    Pet pet = read(json);

    assertEquals(Dog.builder().breed("Lab").size(Size.SIZE_BIG).build(), pet.kind());
    assertEquals(Map.of(), pet.jsonExtras());
    assertEquals(M.readTree(json), tree(pet));
  }

  @Test
  void theDiscriminatorAloneIsAMemberWithDefaults() {
    assertEquals(Dog.builder().build(), read("{\"kind\":\"dog\"}").kind());
  }

  @Test
  void aPropertyOfAnotherMemberIsKeptAsUnknown() {
    Pet pet = read("{\"kind\":\"dog\",\"breed\":\"Lab\",\"indoor\":\"yes\"}");

    assertEquals(Dog.builder().breed("Lab").build(), pet.kind());
    assertEquals(Map.of("indoor", M.readTree("\"yes\"")), pet.jsonExtras());
    assertEquals("yes", tree(pet).get("indoor").asString());
    assertThrows(RuntimeException.class, pet::requireNoUnknowns);
  }

  @Test
  void aFieldCanHaveTheNameOfItsMember() {
    assertEquals(Text.builder().text("hi").build(), read("{\"kind\":\"text\",\"text\":\"hi\"}").kind());
    assertEquals(
        Map.of("text", M.readTree("\"hi\"")),
        read("{\"kind\":\"dog\",\"text\":\"hi\"}").jsonExtras());
  }

  @Test
  void aRenamedFieldIsReadByItsAliasToo() {
    Dog expected = Dog.builder().tagNo("T-7").build();

    assertEquals(expected, read("{\"kind\":\"dog\",\"tag\":\"T-7\"}").kind());
    assertEquals(expected, read("{\"kind\":\"dog\",\"tagNo\":\"T-7\"}").kind());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"name\":\"Rex\",\"kind\":null}",
        "{\"name\":\"Rex\",\"breed\":null}",
        "{\"name\":\"Rex\",\"other\":1}"
      })
  void theseHaveNoMember(String json) {
    assertNull(read(json).kind());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          {"name":"Rex","breed":"Lab"}      | "kind" is missing, but "breed" is a property of its member "dog"
          {"kind":null,"indoor":true}       | "kind" is missing, but "indoor" is a property of its member "cat"
          {"kind":"dog","sku":"A-1"}        | more than one member set
          {"kind":"sku"}                    | no member is set
          {"kind":"fish","scales":true}     | unknown member "fish"
          {"kind":"dog","dog":1,"sku":"x"}  | more than one member set
          """)
  void theseFail(String json, String message) {
    JacksonException e = assertThrows(JacksonException.class, () -> read(json));

    assertTrue(String.valueOf(e.getMessage()).contains(message), e.getMessage());
  }

  @Test
  void membersWithTheirOwnPropertyReadAsInTheNestedStyle() {
    for (String json :
        List.of(
            "{\"sku\":\"A-1\"}",
            "{\"kind\":\"sku\",\"sku\":\"A-1\"}",
            "{\"onlySize\":\"SIZE_BIG\"}",
            "{\"kind\":\"dog\",\"sku\":null}")) {
      String nested = json.replace("\"sku\":null", "\"dog\":{}");
      assertArrayEquals(
          bytes(M.readValue(nested, NestedPet.class)), bytes(read(json)), json);
    }
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          {"kind":"dog","size":"HUGE"}   | size
          {"kind":"dog","chip":"x"}      | chip
          {"kind":"cat","indoor":"x"}    | indoor
          {"kind":"bird"}                | hatched
          """)
  void anErrorNamesThePropertyWhereTheClientSentIt(String json, String path) {
    JacksonException top = assertThrows(JacksonException.class, () -> read(json));
    assertPath(path, top);

    String kennel = "{\"pets\":[{}," + json + "],\"byName\":{}}";
    assertPath(
        "pets[1]." + path,
        assertThrows(JacksonException.class, () -> M.readValue(kennel, Kennel.class)));
    String byName = "{\"byName\":{\"k\":" + json + "}}";
    assertPath(
        "byName[k]." + path,
        assertThrows(JacksonException.class, () -> M.readValue(byName, Kennel.class)));
  }

  private static void assertPath(String path, JacksonException e) {
    String message = String.valueOf(JsonViolations.translate(e).getMessage());
    assertTrue(message.contains(" " + path + ": "), message);
  }

  @Test
  void twoInlineOneofsShareThePropertiesOut() {
    Owner owner =
        M.readValue(
            "{\"berths\":4,\"indoor\":true,\"kind\":\"cat\",\"homeType\":\"boat\",\"x\":1}",
            Owner.class);

    assertEquals(Cat.builder().indoor(true).build(), owner.kind());
    assertEquals(4, tree(owner).get("berths").asInt());
    assertEquals(Map.of("x", M.readTree("1")), owner.jsonExtras());
  }

  @Test
  void aMemberOfAnotherPackageKeepsItsWrapper() {
    Faraway faraway = M.readValue("{\"place\":\"far\",\"text\":\"x\"}", Faraway.class);

    assertEquals("x", assertInstanceOf(Faraway.Place.FarValue.class, faraway.place()).value().text());
    assertEquals("{\"place\":\"far\",\"text\":\"x\"}", M.writeValueAsString(faraway));
  }

  @Test
  void theWireIsThatOfTheNestedStyle() {
    Dog dog = InlineOneofCases.dog();

    assertArrayEquals(
        bytes(NestedPet.builder().name("Rex").kind(dog).build()), bytes(InlineOneofCases.pet(dog)));
  }

  @Test
  void theMembersHaveTheSameAccessorsInJava() {
    Pet pet = InlineOneofCases.pet(InlineOneofCases.dog());

    assertEquals(InlineOneofCases.dog(), pet.dog());
    assertNull(pet.cat());
  }

  @Test
  void settingTheOneofForgetsWhatTheJsonSaidOfItsMembers() {
    Pet dog = read("{\"kind\":\"dog\",\"indoor\":\"yes\",\"other\":1}");

    JsonNode cat = tree(dog.toBuilder().kind(Cat.builder().indoor(true).build()).build());
    assertEquals(M.readTree("{\"name\":\"\",\"kind\":\"cat\",\"indoor\":true,\"other\":1}"), cat);
    Pet none = dog.toBuilder().kind(null).build();
    assertEquals(M.readTree("{\"name\":\"\",\"other\":1}"), tree(none));
    assertEquals(none, read(tree(none).toString()));
  }

  /** As for a flattened view: beside the fields of the parent, they could mean something else. */
  @Test
  void theUnknownPropertiesOfAMemberReadOnItsOwnAreLeftOut() {
    Text text = M.readValue("{\"text\":\"hi\",\"name\":\"other\",\"x\":1}", Text.class);
    assertEquals(
        "{\"name\":\"Rex\",\"kind\":\"text\",\"text\":\"hi\"}",
        M.writeValueAsString(InlineOneofCases.pet(text)));

    Dog dog = M.readValue("{\"breed\":\"Lab\",\"street\":\"x\"}", Dog.class);
    Owner owner =
        Owner.builder().kind(dog).home(House.builder().street("Main").build()).build();
    assertEquals("Main", M.readTree(M.writeValueAsString(owner)).get("street").asString());

    Curl curl = M.readValue("{\"radius\":3,\"label\":\"c\"}", Curl.class);
    Stable stable =
        Stable.builder().label("s").animal(Horse.builder().height(1).coat(curl).build()).build();
    assertEquals("s", M.readTree(M.writeValueAsString(stable)).get("label").asString());
  }

  /** Strict about a name that is there twice, which a tree or a record would not show. */
  @Test
  void noPropertyIsWrittenTwice() {
    JsonMapper strict =
        JsonMapper.builder(
                JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .build();
    for (GoldenCase golden : new InlineOneofCases().cases()) {
      strict.readTree(M.writeValueAsString(golden.record()));
    }
  }

  @Test
  void aNullDiscriminatorWithAMapperThatSkipsNulls() {
    JsonMapper skipping =
        JsonMapper.builder()
            .changeDefaultNullHandling(n -> n.withValueNulls(Nulls.SKIP))
            .build();

    assertNull(skipping.readValue("{\"name\":\"Rex\",\"kind\":null}", Pet.class).kind());
    assertNull(skipping.readValue("{\"name\":\"Rex\"}", Pet.class).kind());
  }

  @Test
  void aRequiredFieldOfAMemberIsRead() {
    Instant hatched = Instant.parse("2026-01-01T00:00:00Z");

    assertEquals(
        Bird.builder().hatched(hatched).build(),
        read("{\"kind\":\"bird\",\"hatched\":\"2026-01-01T00:00:00Z\"}").kind());
  }

  /** The protobuf bytes, whichever way the module's proto mode writes them. */
  private static byte[] bytes(Object record) {
    try {
      return new ProtobufBinaryFormat().serialize(record);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }
}
