package bijnagte.recordbuf.fixture.sealed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.sealed.rec.Cat;
import bijnagte.recordbuf.fixture.sealed.rec.DogPet;
import bijnagte.recordbuf.fixture.sealed.rec.DogPetData;
import bijnagte.recordbuf.fixture.sealed.rec.DogPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.Kennel;
import bijnagte.recordbuf.fixture.sealed.rec.OnlySizePet;
import bijnagte.recordbuf.fixture.sealed.rec.OtherPet;
import bijnagte.recordbuf.fixture.sealed.rec.Pet;
import bijnagte.recordbuf.fixture.sealed.rec.PetData;
import bijnagte.recordbuf.fixture.sealed.rec.PetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.SkuPet;
import bijnagte.recordbuf.fixture.sealed.rec.TextPet;
import bijnagte.recordbuf.json.JsonViolations;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import bijnagte.recordbuf.runtime.Unknown;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The JSON of the sealed messages, with a plain mapper and one that keeps unknown values. */
class SealedJsonTest {

  private static final JsonMapper M = JsonMapper.builder().build();

  private final List<Unknown> reported = new ArrayList<>();
  private final JsonMapper keeping =
      JsonMapper.builder().addModule(RecordbufJsonModule.keepUnknowns(reported::add)).build();

  private static Pet read(String json) {
    return M.readValue(json, Pet.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"name\":\"Rex\",\"kind\":\"dog\",\"breed\":\"Lab\"}",
        "{\"breed\":\"Lab\",\"name\":\"Rex\",\"kind\":\"dog\"}"
      })
  void theKindChoosesTheRecord(String json) {
    DogPet pet = assertInstanceOf(DogPet.class, read(json));

    assertEquals("Rex", pet.name());
    assertEquals("Lab", pet.breed());
    assertEquals(pet, M.readValue(json, DogPet.class));
  }

  @Test
  void noKindIsTheOtherRecord() {
    assertInstanceOf(OtherPet.class, read("{\"name\":\"x\"}"));
    assertInstanceOf(OtherPet.class, read("{\"kind\":null}"));
    assertInstanceOf(SkuPet.class, read("{\"sku\":\"A-1\"}"));
  }

  @Test
  void aFieldWithTheNameOfItsMember() {
    TextPet pet = assertInstanceOf(TextPet.class, read("{\"kind\":\"text\",\"text\":\"hi\"}"));

    assertEquals("hi", pet.text());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          {"breed":"Lab"}               | "kind" is missing, but "breed" is a property of its member "dog"
          {"kind":"fish"}               | unknown member "fish"
          {"kind":"dog","sku":"A-1"}    | more than one member set
          """)
  void theseFail(String json, String message) {
    JacksonException e = assertThrows(JacksonException.class, () -> read(json));

    assertTrue(String.valueOf(e.getMessage()).contains(message), e.getMessage());
  }

  @Test
  void aRecordReadsOnlyItsOwnKind() {
    JacksonException e =
        assertThrows(
            JacksonException.class, () -> M.readValue("{\"kind\":\"cat\"}", DogPet.class));

    assertTrue(String.valueOf(e.getMessage()).contains("of a CatPet, not of a DogPet"));
  }

  @Test
  void theDeclaredTypeMakesNoDifference() {
    Pet pet = SealedCases.dogPet();
    JsonNode expected = M.readTree(M.writeValueAsString(pet));

    assertEquals(expected, M.readTree(M.writerFor(Pet.class).writeValueAsString(pet)));
    assertEquals(expected, M.readTree(M.writerFor(DogPet.class).writeValueAsString(pet)));
    assertEquals(expected, M.valueToTree(Map.of("k", pet)).get("k"));
  }

  @Test
  void anErrorInAMemberHasThePathTheClientSent() {
    JacksonException e =
        assertThrows(
            JacksonException.class,
            () ->
                M.readValue("{\"pets\":[{},{\"kind\":\"dog\",\"size\":\"HUGE\"}]}", Kennel.class));

    String message = String.valueOf(JsonViolations.translate(e).getMessage());
    assertTrue(message.contains(" pets[1].size: "), message);
  }

  @Test
  void aPropertyOfAnotherMemberIsKeptUntilTheKindChanges() {
    Pet dog = read("{\"kind\":\"dog\",\"indoor\":\"yes\",\"x\":1}");
    assertEquals(
        Map.of("indoor", M.readTree("\"yes\""), "x", M.readTree("1")), dog.jsonExtras());

    Pet cat = dog.toBuilder().kind(Cat.builder().indoor(true).build()).build();
    assertEquals(Map.of("x", M.readTree("1")), cat.jsonExtras());
    assertEquals(cat, read(M.writeValueAsString(cat)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"name\":\"Rex\",\"kind\":\"dog\",\"breed\":\"Lab\"}",
        "{\"kind\":\"dog\",\"breed\":\"Lab\",\"indoor\":\"yes\",\"x\":1}",
        "{\"name\":\"Rex\",\"breed\":\"Lab\"}",
        "{\"kind\":\"fish\",\"scales\":true}",
        "{\"kind\":\"fish\",\"breed\":\"Koi\",\"scales\":true}",
        "{\"kind\":\"dog\",\"size\":\"HUGE\",\"breed\":\"Lab\"}",
        "{\"kind\":\"dog\",\"size\":7}",
        "{\"kind\":\"sku\",\"sku\":\"A-1\"}"
      })
  void aServiceThatPassesJsonOnLosesNothing(String json) {
    for (Class<?> type : List.of(PetData.class, PetRecord.class, Pet.class)) {
      Object record = keeping.readValue(json, type);
      JsonNode written = keeping.readTree(keeping.writeValueAsString(record));
      JsonNode sent = keeping.readTree(json);
      sent.propertyNames()
          .forEach(name -> assertEquals(sent.get(name), written.get(name), written::toString));
      assertEquals(record, keeping.readValue(written.toString(), type));
    }
  }

  @Test
  void anUnknownKindIsTheOtherRecordWithItsName() {
    Pet pet = keeping.readValue("{\"kind\":\"fish\",\"scales\":true}", Pet.class);

    OtherPet other = assertInstanceOf(OtherPet.class, pet);
    assertEquals("fish", Objects.requireNonNull(other.kindUnrecognized()).value());
    assertEquals(List.of("kind = fish"), reported.stream().map(String::valueOf).toList());
    assertThrows(RuntimeException.class, pet::requireNoUnknowns);
    assertNull(
        pet.toBuilder().kind(Cat.builder().build()).build().kindUnrecognized());
  }

  @Test
  void anUnknownNameOfAnEnumMemberIsTheOtherRecord() {
    String json = "{\"kind\":\"onlySize\",\"onlySize\":\"HUGE\"}";

    Pet pet = keeping.readValue(json, Pet.class);

    assertInstanceOf(OtherPet.class, pet);
    assertThrows(JacksonException.class, () -> keeping.readValue(json, OnlySizePet.class));
    JsonNode written = keeping.readTree(keeping.writeValueAsString(pet));
    assertEquals("HUGE", written.get("onlySize").asString());
    assertEquals("onlySize", written.get("kind").asString());
  }

  @Test
  void anUnknownValueInAListIsReportedWhereItWasSent() {
    Kennel kennel =
        keeping.readValue(
            "{\"pets\":[{},{\"kind\":\"dog\",\"size\":\"HUGE\"}]}", Kennel.class);

    assertEquals(
        List.of("pets[1].size = HUGE"), reported.stream().map(String::valueOf).toList());
    assertEquals(1, kennel.unknowns().size());
    assertEquals(
        kennel, keeping.readValue(keeping.writeValueAsString(kennel), Kennel.class));
  }

  @Test
  void aSealedCompositeReadsItsViewsRecord() {
    PetRecord record =
        M.readValue("{\"id\":\"1\",\"kind\":\"dog\",\"breed\":\"Lab\"}", PetRecord.class);

    DogPetData data = assertInstanceOf(DogPetRecord.class, record).data();
    assertEquals("Lab", data.breed());
  }
}
