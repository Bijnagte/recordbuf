package io.github.bijnagte.petstore.graphql;

import com.netflix.graphql.dgs.DgsDataLoader;
import io.github.bijnagte.petstore.domain.PetRepository;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetId;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.dataloader.MappedBatchLoader;

/**
 * Pet batch loader: serves {@code Order.pets} and {@code _entities} lookups of {@code Pet}. The
 * generated wiring and the runtime's edge and entity helpers look a loader up by the record's class
 * name ({@code Class#getName()}), so the DGS name must be exactly that. Both load by {@code PetId},
 * the pet's id view, which the generated wiring has already passed through {@code toKey()}. An id
 * with no pet is simply left out of the result.
 */
@DgsDataLoader(name = "io.github.bijnagte.petstore.model.Pet")
class PetLoader implements MappedBatchLoader<PetId, Pet> {

  private final PetRepository pets;

  PetLoader(PetRepository pets) {
    this.pets = pets;
  }

  @Override
  public CompletionStage<Map<PetId, Pet>> load(Set<PetId> ids) {
    Map<PetId, Pet> found = new HashMap<>();
    for (PetId id : ids) {
      pets.findById(id).ifPresent(pet -> found.put(id, pet));
    }
    return CompletableFuture.completedFuture(found);
  }
}
