package io.github.bijnagte.petstore.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Cat;
import io.github.bijnagte.petstore.model.Dog;
import io.github.bijnagte.petstore.model.GetPetRequest;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.PetIdView;
import io.github.bijnagte.petstore.model.PetStatus;
import jakarta.validation.ConstraintViolationException;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SchemaShapeTest {

  private static final Instant ADDED = Instant.parse("2026-11-27T10:15:30Z");

  /**
   * A pet with its three required views (an id, a name and an added-at time), built through the
   * flat builder setters.
   */
  private static Pet.Builder pet() {
    return Pet.builder().id(UUID.randomUUID()).name("Pet").addedAt(ADDED);
  }

  @Test
  void everyOneofArmBuildsAndRoundTrips() throws IOException {
    for (Pet pet :
        List.of(
            pet().name("Rex").kind(Dog.builder().breed("lab").build()).build(),
            pet().name("Tom").kind(Cat.builder().indoor(true).build()).build(),
            pet().name("Tweety").kind(Bird.builder().canTalk(true).build()).build())) {
      assertEquals(pet, Pet.fromBytes(pet.toByteArray()));
    }
  }

  @Test
  void petIsPriced() {
    Priced priced = pet().priceCents(1250).build();

    assertEquals(1250, priced.priceCents());
  }

  /** A pet's flat accessors read through the views it holds, which it hands back whole. */
  @Test
  void petExposesItsViewsFlatAndWhole() {
    Pet pet = pet().name("Rex").build();

    assertEquals(pet.id(), pet.petId().id());
    assertEquals("Rex", pet.data().name());
    assertEquals(ADDED, pet.metadata().addedAt());
    assertSame(pet.petId(), pet.toPetId());
  }

  /** Anything that carries a pet's id is a {@link PetIdView}: the pet, its id, or a request. */
  @Test
  void aPetAndARequestForItAreBothPetIdViews() {
    Pet pet = pet().build();
    PetIdView request = GetPetRequest.builder().petId(pet.toPetId()).build();

    assertEquals(pet.toPetId(), request.toPetId());
    assertEquals(PetId.builder().id(pet.id()).build(), pet.toPetId());
  }

  /** The id and the added-at time are required, so a pet without either cannot be built. */
  @Test
  void aPetWithoutItsIdOrAddedAtTimeIsAViolation() {
    assertThrows(ConstraintViolationException.class, () -> Pet.builder().name("Rex").build());
    assertThrows(
        ConstraintViolationException.class,
        () -> Pet.builder().id(UUID.randomUUID()).name("Rex").build());
  }

  @Test
  void unsetOneofStaysUnsetAcrossTheWire() throws IOException {
    Pet pet = pet().status(PetStatus.PET_STATUS_AVAILABLE).build();
    Pet back = Pet.fromBytes(pet.toByteArray());

    assertNull(back.kind());
    assertEquals(pet, back);
    assertEquals(List.of(), assertInstanceOf(Pet.class, back).tags());
  }

  @Test
  void timestampsKeepNanosecondPrecision() throws IOException {
    Instant at = Instant.parse("2026-11-27T10:15:30.123456789Z");
    Pet pet = pet().addedAt(at).build();

    assertEquals(at, Pet.fromBytes(pet.toByteArray()).addedAt());
  }

  /** A client sends only the data: it has neither an id nor timestamps. */
  @Test
  void petDataRoundTripsWithoutAnId() throws IOException {
    PetData data = PetData.builder().name("Rex").kind(Dog.builder().breed("lab").build()).build();

    assertEquals(data, PetData.fromBytes(data.toByteArray()));
  }
}
