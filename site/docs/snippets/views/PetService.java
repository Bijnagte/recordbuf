package io.github.bijnagte.petstore.domain;

import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.PetIdView;
import io.github.bijnagte.petstore.model.PetMetadata;
import io.github.bijnagte.petstore.model.PetStatus;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Pet operations shared by the REST, gRPC and GraphQL endpoints. A client sends only a pet's {@link
 * PetData}; the service adds the {@link PetId} and the {@link PetMetadata}, so a stored pet always
 * has both.
 */
@Service
public class PetService {

  private final PetRepository pets;
  private final Clock clock;

  /**
   * Creates the service.
   *
   * @param pets where pets are stored
   * @param clock the source of "now"
   */
  public PetService(PetRepository pets, Clock clock) {
    this.pets = pets;
    this.clock = clock;
  }

  /**
   * Adds a pet, assigning an id and the added-at time. A pet with no status is available.
   *
   * @param data what the client says about the pet
   * @return the stored pet
   */
  public Pet create(PetData data) {
    Pet.Builder stored =
        withData(Pet.builder(), data)
            .petId(PetId.builder().id(UUID.randomUUID()).build())
            .metadata(PetMetadata.builder().addedAt(clock.instant()).build());
    if (data.status() == null || data.status() == PetStatus.PET_STATUS_UNSPECIFIED) {
      stored.status(PetStatus.PET_STATUS_AVAILABLE);
    }
    return pets.save(stored.build());
  }

  /**
   * Finds a pet.
   *
   * @param id the pet id
   * @return the pet
   * @throws NotFoundException when there is no such pet
   */
  public Pet get(PetIdView id) {
    return pets.findById(id).orElseThrow(() -> notFound(id));
  }

  /**
   * Lists every pet.
   *
   * @return the pets
   */
  public List<Pet> list() {
    return pets.findAll();
  }

  /**
   * Replaces a pet's data, keeping its id and added-at time and setting its updated-at time.
   *
   * @param id the pet id
   * @param data the new data
   * @return the stored pet
   * @throws NotFoundException when there is no such pet
   */
// --8<-- [start:update]
  public Pet update(PetIdView id, PetData data) {
    Pet existing = get(id);
    return pets.save(withData(existing.toBuilder(), data).updatedAt(clock.instant()).build()); // (1)
  }
// --8<-- [end:update]

  /**
   * Removes a pet.
   *
   * @param id the pet id
   * @throws NotFoundException when there is no such pet
   */
  public void delete(PetIdView id) {
    if (!pets.deleteById(id)) {
      throw notFound(id);
    }
  }

  /**
   * Sets a pet's data. The JSON properties the data arrived with and does not model move to the
   * pet, whose JSON they are written back into: a flat pet's JSON extras are its own, not its
   * views'.
   */
  private static Pet.Builder withData(Pet.Builder pet, PetData data) {
    return pet.data(data.toBuilder().jsonExtras(null).build()).jsonExtras(data.jsonExtras());
  }

  private static NotFoundException notFound(PetIdView id) {
    return new NotFoundException("pet", String.valueOf(id.id()));
  }
}
