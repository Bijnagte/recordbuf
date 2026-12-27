package io.github.bijnagte.petstore.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.inline.DefaultPet;
import com.example.inline.Dog;
import com.example.inline.Pet;
import java.io.IOException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

/** What the docs site's JSON page says and shows of oneofs with inline members. */
class InlineOneofExamplesTest {

  private static final Dog LAB = Dog.builder().breed("Lab").build();

  private static Pet read(String json) {
    return DocsJson.MAPPER.readValue(json, Pet.class);
  }

  @Test
  void theTwoStyles() throws IOException {
    assertEquals(
        DocsJson.shown("json/pet-default.json"),
        DocsJson.pretty(DefaultPet.builder().name("Rex").kind(LAB).build()));
    assertEquals(
        DocsJson.shown("json/pet-inline.json"),
        DocsJson.pretty(Pet.builder().name("Rex").kind(LAB).build()));
  }

  @Test
  void theTableOfReads() {
    assertEquals(Dog.builder().build(), read("{\"kind\": \"dog\"}").kind());

    Pet stray = read("{\"kind\": \"dog\", \"breed\": \"Lab\", \"indoor\": true}");
    assertEquals(LAB, stray.kind());
    assertEquals(Set.of("indoor"), stray.jsonExtras().keySet());

    assertFails(
        "{\"breed\": \"Lab\"}",
        "\"kind\" is missing, but \"breed\" is a property of its member \"dog\"");
    assertFails("{\"kind\": \"fish\", \"scales\": true}", "unknown member \"fish\"");
  }

  private static void assertFails(String json, String message) {
    JacksonException e = assertThrows(JacksonException.class, () -> read(json));
    assertTrue(e.getMessage().contains(message), e.getMessage());
  }
}
