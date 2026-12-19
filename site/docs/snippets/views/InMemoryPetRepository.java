package io.github.bijnagte.petstore.domain;

import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.PetIdView;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;
import org.springframework.stereotype.Repository;

/**
 * A {@link PetRepository} backed by a sorted concurrent map. It is keyed by {@link PetId#toKey()},
 * the id without the unknown fields or JSON extras a decoded id may carry, so an id from any client
 * finds its pet.
 */
@Repository
public class InMemoryPetRepository implements PetRepository {

  private final ConcurrentSkipListMap<PetId, Pet> pets =
      new ConcurrentSkipListMap<>(Comparator.comparing(PetId::id));

  @Override
  public Pet save(Pet pet) {
    pets.put(key(pet), pet);
    return pet;
  }

  @Override
  public Optional<Pet> findById(PetIdView id) {
    return Optional.ofNullable(pets.get(key(id)));
  }

  @Override
  public List<Pet> findAll() {
    return List.copyOf(pets.values());
  }

  @Override
  public boolean deleteById(PetIdView id) {
    return pets.remove(key(id)) != null;
  }

// --8<-- [start:key]
  private static PetId key(PetIdView id) {
    return id.toPetId().toKey(); // (2)
  }
// --8<-- [end:key]
}
