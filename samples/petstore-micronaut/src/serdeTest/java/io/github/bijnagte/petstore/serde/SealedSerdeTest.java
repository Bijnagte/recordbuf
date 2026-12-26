package io.github.bijnagte.petstore.serde;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.sealed.CatCritter;
import io.github.bijnagte.petstore.sealed.Critter;
import io.github.bijnagte.petstore.sealed.CritterRecord;
import io.github.bijnagte.petstore.sealed.DogCritter;
import io.github.bijnagte.petstore.sealed.DogCritterData;
import io.github.bijnagte.petstore.sealed.DogCritterRecord;
import io.github.bijnagte.petstore.sealed.OtherCritter;
import io.github.bijnagte.petstore.sealed.Pack;
import io.github.bijnagte.petstore.sealed.PlainCritterRecord;
import io.github.bijnagte.petstore.sealed.Resident;
import io.github.bijnagte.petstore.sealed.SkuCritter;
import io.micronaut.context.ApplicationContext;
import io.micronaut.json.JsonMapper;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The JSON of sealed messages, which Micronaut Serde reads by their discriminator. */
class SealedSerdeTest {

  private static final tools.jackson.databind.json.JsonMapper TREES =
      tools.jackson.databind.json.JsonMapper.builder().build();

  private static ApplicationContext context;
  private static JsonMapper serde;

  @BeforeAll
  static void start() {
    context = ApplicationContext.run("serde");
    serde = context.getBean(JsonMapper.class);
  }

  @AfterAll
  static void stop() {
    context.close();
  }

  private static JsonNode written(Object value) throws IOException {
    return TREES.readTree(serde.writeValueAsString(value));
  }

  @Test
  void theKindChoosesTheRecord() throws IOException {
    for (String json :
        List.of(
            "{\"name\":\"Rex\",\"kind\":\"dog\",\"breed\":\"Lab\",\"size\":3}",
            "{\"breed\":\"Lab\",\"size\":3,\"name\":\"Rex\",\"kind\":\"dog\"}")) {
      DogCritter dog = assertInstanceOf(DogCritter.class, serde.readValue(json, Critter.class));

      assertEquals("Rex", dog.name());
      assertEquals("Lab", dog.breed());
      assertEquals(3, dog.size());
      assertEquals(TREES.readTree(json), written(dog));
    }
  }

  @Test
  void everyKind() throws IOException {
    String cat = "{\"name\":\"Tom\",\"kind\":\"cat\",\"indoor\":true,\"size\":\"big\"}";
    assertEquals("big", ((CatCritter) serde.readValue(cat, Critter.class)).size());
    assertEquals(TREES.readTree(cat), written(serde.readValue(cat, Critter.class)));

    String sku = "{\"name\":\"\",\"kind\":\"sku\",\"sku\":\"A-1\"}";
    assertEquals("A-1", ((SkuCritter) serde.readValue(sku, Critter.class)).sku());
    assertEquals(TREES.readTree(sku), written(serde.readValue(sku, Critter.class)));

    String none = "{\"name\":\"x\"}";
    assertInstanceOf(OtherCritter.class, serde.readValue(none, Critter.class));
    assertInstanceOf(OtherCritter.class, serde.readValue("{\"kind\":null}", Critter.class));
    assertEquals(TREES.readTree(none), written(serde.readValue(none, Critter.class)));
  }

  @Test
  void aPropertyOfAnotherKindIsKept() throws IOException {
    String json = "{\"name\":\"\",\"kind\":\"dog\",\"breed\":\"Lab\",\"indoor\":\"yes\"}";
    Critter dog = serde.readValue(json, Critter.class);

    assertEquals(Map.of("indoor", TREES.readTree("\"yes\"")), dog.jsonExtras());
    assertEquals(TREES.readTree(json), written(dog));
  }

  @Test
  void jsonOfNoRecordFails() {
    assertFails(
        "{\"kind\":\"fish\",\"scales\":true}",
        "unknown member \"fish\"; expected one of [dog, cat, sku]");
    assertFails("{\"breed\":\"Lab\"}", "\"kind\" is missing, but \"breed\" is there");
    assertFails("{\"sku\":\"A-1\"}", "\"kind\" is missing, but \"sku\" is there");
    assertFails("{\"kind\":\"dog\",\"sku\":\"A-1\"}", "more than one member set");
  }

  @Test
  void aMemberThatIsSealedItselfHasNoJson() throws IOException {
    String cat = "{\"room\":\"1\",\"who\":\"cat\",\"indoor\":true}";
    assertEquals(TREES.readTree(cat), written(serde.readValue(cat, Resident.class)));

    String critter = "{\"room\":\"1\",\"who\":\"critter\",\"name\":\"x\"}";
    assertFails(critter, Resident.class, "There is no JSON for");
  }

  private static void assertFails(String json, String message) {
    assertFails(json, Critter.class, message);
  }

  private static void assertFails(String json, Class<?> type, String message) {
    Throwable e = assertThrows(Exception.class, () -> serde.readValue(json, type));

    StringBuilder all = new StringBuilder();
    for (Throwable c = e; c != null; c = c.getCause()) {
      all.append(c.getMessage()).append('\n');
    }
    assertTrue(all.toString().contains(message), all.toString());
  }

  @Test
  void insideAList() throws IOException {
    String json =
        "{\"critters\":[{\"name\":\"a\",\"kind\":\"cat\",\"indoor\":false},{\"name\":\"b\"}]}";
    Pack pack = serde.readValue(json, Pack.class);

    assertInstanceOf(CatCritter.class, pack.critters().getFirst());
    assertEquals(TREES.readTree(json), written(pack));
  }

  @Test
  void aCompositeThatIsSealedToo() throws IOException {
    String json = "{\"id\":\"1\",\"name\":\"Rex\",\"kind\":\"dog\",\"breed\":\"Lab\"}";
    DogCritterRecord dog =
        assertInstanceOf(DogCritterRecord.class, serde.readValue(json, CritterRecord.class));

    assertEquals("Lab", dog.data().breed());
    assertEquals(TREES.readTree(json), written(dog));
  }

  @Test
  void aCompositeThatIsNotSealedHasTheStyleOfTheOneof() throws IOException {
    String json = "{\"id\":\"1\",\"name\":\"Rex\",\"kind\":\"dog\",\"dog\":{\"breed\":\"Lab\"}}";
    PlainCritterRecord plain = serde.readValue(json, PlainCritterRecord.class);

    assertInstanceOf(DogCritterData.class, plain.data());
    assertEquals(TREES.readTree(json), written(plain));
  }
}
