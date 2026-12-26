package io.github.bijnagte.petstore.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.breeds.CatPet;
import com.example.breeds.DogPet;
import com.example.breeds.LabDog;
import com.example.breeds.OtherDog;
import com.example.breeds.OtherPet;
import com.example.breeds.Pet;
import com.example.breeds.PoodleDog;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/** The docs site's example of a sealed message whose member is sealed too. */
class SealedMemberExamplesTest {

  // --8<-- [start:switch]
  static String describe(Pet pet) {
    return switch (pet) {
      case DogPet d ->
          switch (d.dog()) {
            case LabDog lab -> d.name() + " fetches " + lab.favoriteToy();
            case PoodleDog poodle -> d.name() + " has a " + poodle.haircut();
            case OtherDog other -> d.name() + " is " + other.age();
          };
      case CatPet c -> c.name();
      case OtherPet o -> o.name();
    };
  }

  // --8<-- [end:switch]

  @Test
  void aPetHoldsASealedDog() throws IOException {
    // --8<-- [start:build]
    LabDog lab = LabDog.builder().age(3).favoriteToy("ball").build();
    DogPet rex = DogPet.builder().name("Rex").dog(lab).build();
    DogPet older = rex.toBuilder().age(4).build(); // still a lab
    // --8<-- [end:build]

    assertEquals("Rex fetches ball", describe(rex));
    assertEquals("Rex fetches ball", describe(older));
    assertEquals(4, older.age());
    assertEquals("x is 2", describe(DogPet.builder().name("x").age(2).build()));
    assertEquals(DocsJson.shown("sealed/lab-pet.json"), DocsJson.pretty(rex));
    assertEquals(rex, DocsJson.MAPPER.readValue(DocsJson.pretty(rex), Pet.class));
  }
}
