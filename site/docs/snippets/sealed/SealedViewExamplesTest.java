package io.github.bijnagte.petstore.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.composed.DogPet;
import com.example.composed.DogPetData;
import org.junit.jupiter.api.Test;

/** The docs site's example of a sealed message that flattens a sealed view. */
class SealedViewExamplesTest {

  @Test
  void aDogPetHoldsADogPetData() {
    // --8<-- [start:build]
    DogPet rex = DogPet.builder().id("1").name("Rex").breed("Lab").build();
    DogPetData data = rex.data();
    // --8<-- [end:build]

    assertEquals("1", rex.id());
    assertEquals(DogPetData.builder().name("Rex").breed("Lab").build(), data);
  }
}
