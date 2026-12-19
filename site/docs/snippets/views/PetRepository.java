package io.github.bijnagte.petstore.domain;

import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetIdView;
import java.util.List;
import java.util.Optional;

/**
 * Storage for pets. The sample ships only an in-memory implementation; this interface is the seam
 * where a database would plug in. It stores and returns the generated records as they are. A lookup
 * takes any {@link PetIdView}: a {@code PetId}, a {@code Pet}, or a request that carries one.
 */
public interface PetRepository {

  /**
   * Stores a pet, replacing any pet with the same id.
   *
   * @param pet the pet to store
   * @return the stored pet
   */
  Pet save(Pet pet);

  /**
   * Looks a pet up.
   *
   * @param id the pet id
   * @return the pet, or empty when there is none
   */
// --8<-- [start:find]
  Optional<Pet> findById(PetIdView id); // (1)
// --8<-- [end:find]

  /**
   * Lists every pet.
   *
   * @return the pets, ordered by id
   */
  List<Pet> findAll();

  /**
   * Removes a pet.
   *
   * @param id the pet id
   * @return whether a pet was removed
   */
  boolean deleteById(PetIdView id);
}
