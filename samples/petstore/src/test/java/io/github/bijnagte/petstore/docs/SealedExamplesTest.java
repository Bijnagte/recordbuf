package io.github.bijnagte.petstore.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.example.pets.Cat;
import com.example.pets.CatPet;
import com.example.pets.DogPet;
import com.example.pets.OtherPet;
import com.example.pets.Pet;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/** The code on the docs site's page on sealed messages, which embeds the marked ranges. */
class SealedExamplesTest {

  // --8<-- [start:switch]
  static String describe(Pet pet) {
    return switch (pet) {
      case DogPet d -> d.name() + ", a " + d.breed();
      case CatPet c -> c.name() + (c.indoor() ? ", indoors" : ", outdoors");
      case OtherPet o -> o.name();
    };
  }

  static String groom(DogPet dog) { // no other pet gets here
    return "a trim for " + dog.name();
  }

  // --8<-- [end:switch]

  @Test
  void aRecordIsBuiltWithTheFieldsOfItsMember() throws IOException {
    // --8<-- [start:build]
    DogPet rex = DogPet.builder().name("Rex").breed("Lab").build();
    DogPet poodle = rex.toBuilder().breed("Poodle").build();
    // --8<-- [end:build]

    assertEquals("Rex, a Lab", describe(rex));
    assertEquals("Rex, a Poodle", describe(poodle));
    assertEquals("a trim for Rex", groom(rex));
    assertEquals(DocsJson.shown("sealed/dog-pet.json"), DocsJson.pretty(rex));
    assertEquals(rex, DocsJson.MAPPER.readValue(DocsJson.pretty(rex), Pet.class));
  }

  @Test
  void aPetOfAnyKindIsChanged() {
    Pet pet = DogPet.builder().name("Rex").breed("Lab").build();
    Cat someCat = Cat.builder().indoor(true).build();

    // --8<-- [start:change]
    Pet renamed = pet.toBuilder().name("Max").build(); // the same kind
    Pet cat = pet.toBuilder().kind(someCat).build(); // a CatPet
    Pet any = Pet.builder().name("Tom").kind(someCat).build();
    // --8<-- [end:change]

    assertEquals("Max, a Lab", describe(renamed));
    assertInstanceOf(CatPet.class, cat);
    assertEquals("Tom, indoors", describe(any));
    assertEquals("x", describe(Pet.builder().name("x").build()));
  }
}
