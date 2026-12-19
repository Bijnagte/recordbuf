package io.github.bijnagte.petstore.evolution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.legacy.LegacyPet;
import io.github.bijnagte.petstore.legacy.LegacyPetData;
import io.github.bijnagte.petstore.legacy.LegacyPetId;
import io.github.bijnagte.petstore.model.Cat;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetStatus;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Schema evolution on the protobuf wire. A service built against an older schema reads a message
 * from a newer one, passes it on, and loses nothing.
 */
class UnknownFieldsTest {

  private final Pet newer =
      Pet.builder()
          .id(UUID.randomUUID())
          .name("Felix")
          .kind(Cat.builder().breed("Siamese").indoor(true).build())
          .status(PetStatus.PET_STATUS_RESERVED)
          .addedAt(Instant.parse("2026-11-27T10:15:30.123456789Z"))
          .updatedAt(Instant.parse("2026-11-28T08:00:00Z"))
          .tags(List.of("calm", "quiet"))
          .priceCents(19_900)
          .build();

  /** Covers AE3. */
  @Test
// --8<-- [start:test]
  void fieldsTheOlderSchemaLacksSurviveADecodeAndEncode() throws IOException {
    byte[] wire = newer.toByteArray();

    LegacyPet legacy = LegacyPet.fromBytes(wire); // (1)
    byte[] forwarded = legacy.toByteArray(); // (2)

    assertEquals("Felix", legacy.data().name());
    assertEquals(newer.id().toString(), legacy.petId().id());
    assertEquals(newer, Pet.fromBytes(forwarded)); // (3)
  }
// --8<-- [end:test]

  @Test
  void theCarrierHoldsWhatTheOlderSchemaDoesNotModel() throws IOException {
    LegacyPet legacy = LegacyPet.fromBytes(newer.toByteArray());

    // The metadata view is unknown to the older Pet, and the newer data fields to its data.
    assertFalse(legacy.unknownFields().isEmpty());
    assertFalse(legacy.data().unknownFields().isEmpty());
    assertTrue(legacy.petId().unknownFields().isEmpty());
    LegacyPet known =
        LegacyPet.builder()
            .petId(LegacyPetId.builder().id("1").build())
            .data(LegacyPetData.builder().name("Rex").build())
            .build();
    assertTrue(LegacyPet.fromBytes(known.toByteArray()).unknownFields().isEmpty());
  }

  @Test
  void forwardedBytesHoldEverythingTheOriginalDid() throws IOException {
    byte[] wire = newer.toByteArray();

    byte[] forwarded = LegacyPet.fromBytes(wire).toByteArray();

    assertEquals(wire.length, forwarded.length);
  }
}
