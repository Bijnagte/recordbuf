package bijnagte.recordbuf.fixture.jackson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.jsoncompat.rec.Dog;
import bijnagte.recordbuf.fixture.jsoncompat.rec.Cat;
import bijnagte.recordbuf.fixture.jsoncompat.rec.ListedPet;
import bijnagte.recordbuf.fixture.jsoncompat.rec.Listing;
import bijnagte.recordbuf.fixture.jsoncompat.rec.Pet;
import bijnagte.recordbuf.fixture.jsoncompat.rec.MaybeListedPet;
import bijnagte.recordbuf.fixture.jsoncompat.rec.NestedPet;
import bijnagte.recordbuf.fixture.jsoncompat.rec.Status;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import bijnagte.recordbuf.runtime.Unknown;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.json.JsonMapper;

/** What the goldens of {@link JsonCompatCases} cannot say: the other names, and views. */
class JsonCompatTest {

  private static final JsonMapper M = new JsonMapper();

  private final List<Unknown> unknown = new ArrayList<>();
  private final JsonMapper keeping =
      JsonMapper.builder().addModule(RecordbufJsonModule.keepUnknowns(unknown::add)).build();

  @ParameterizedTest
  @ValueSource(strings = {"name", "displayName", "title", "petName"})
  void aFieldIsReadByEachOfItsNamesAndWrittenByItsOwn(String name) {
    Pet read = M.readValue("{\"" + name + "\":\"Rex\"}", Pet.class);

    assertEquals("Rex", read.displayName());
    assertEquals("{\"id\":\"\",\"name\":\"Rex\"}", M.writeValueAsString(read));
  }

  @Test
  void theDiscriminatorIsReadByTheAliasesOfTheMembers() {
    Pet hound = M.readValue("{\"kind\":\"hound\",\"race\":\"Lab\"}", Pet.class);
    Pet cat = M.readValue("{\"kind\":\"CAT\",\"color\":\"black\"}", Pet.class);
    Pet sku = M.readValue("{\"kind\":\"code\",\"code\":\"u\"}", Pet.class);

    assertEquals(Dog.builder().breed("Lab").build(), hound.species());
    assertEquals(Cat.builder().color("black").build(), cat.species());
    assertEquals(new Pet.Species.SkuValue("u"), sku.species());
    assertEquals(
        "{\"id\":\"\",\"kind\":\"dog\",\"breed\":\"Lab\"}", M.writeValueAsString(hound));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"kind\":\"hound\",\"hound\":{}}",
        "{\"kind\":\"hound\",\"dog\":{}}",
        "{\"hound\":{}}"
      })
  void aNestedMemberIsReadByItsAlias(String json) {
    NestedPet read = M.readValue(json, NestedPet.class);

    assertEquals(Dog.builder().build(), read.animal());
    assertEquals("{\"kind\":\"dog\",\"dog\":{}}", M.writeValueAsString(read));
  }

  @Test
  void anAliasIsNotAnUnknownName() {
    Pet read = keeping.readValue("{\"kind\":\"hound\",\"race\":\"Lab\"}", Pet.class);

    assertEquals(Dog.builder().breed("Lab").build(), read.species());
    assertEquals(List.of(), unknown);
    DatabindException e =
        assertThrows(
            DatabindException.class, () -> M.readValue("{\"kind\":\"fish\"}", Pet.class));
    assertTrue(String.valueOf(e.getMessage()).contains("[dog, cat, sku]"), e.getMessage());
  }

  /** The record has the default for it, which would be left out. */
  @Test
  void anUnknownEnumValueIsWritten() {
    String json = "{\"id\":\"\",\"status\":\"RESERVED\"}";

    assertEquals(json, keeping.writeValueAsString(keeping.readValue(json, Pet.class)));
  }

  @Test
  void aViewLeavesOutItsDefaultsAndIsReadByItsAliases() {
    Listing defaults = Listing.builder().build();
    ListedPet listed = ListedPet.builder().id("a").listing(defaults).build();

    assertEquals("{\"id\":\"a\"}", M.writeValueAsString(listed));
    assertEquals(listed, M.readValue("{\"id\":\"a\"}", ListedPet.class));
    assertEquals(
        Status.ADOPTED, M.readValue("{\"state\":\"ADOPTED\"}", ListedPet.class).listing().status());
  }

  @Test
  void aViewThatCanBeNullKeepsItsDefaults() {
    Listing defaults = Listing.builder().build();
    MaybeListedPet with = MaybeListedPet.builder().id("a").listing(defaults).build();
    MaybeListedPet without = MaybeListedPet.builder().id("a").build();

    assertEquals("{\"id\":\"a\",\"status\":\"AVAILABLE\"}", M.writeValueAsString(with));
    assertEquals(with, M.readValue(M.writeValueAsString(with), MaybeListedPet.class));
    assertEquals(without, M.readValue(M.writeValueAsString(without), MaybeListedPet.class));
  }
}
