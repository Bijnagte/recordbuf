package io.github.bijnagte.petstore.graphql;

import com.netflix.graphql.dgs.DgsDataLoader;
import io.github.bijnagte.petstore.domain.OrderRepository;
import io.github.bijnagte.petstore.model.Order;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.dataloader.MappedBatchLoader;

/**
 * Order batch loader: serves {@code _entities} lookups of {@code Order}. Named after the record
 * class, like {@link PetLoader}.
 */
@DgsDataLoader(name = "io.github.bijnagte.petstore.model.Order")
class OrderLoader implements MappedBatchLoader<UUID, Order> {

  private final OrderRepository orders;

  OrderLoader(OrderRepository orders) {
    this.orders = orders;
  }

  @Override
  public CompletionStage<Map<UUID, Order>> load(Set<UUID> ids) {
    Map<UUID, Order> found = new HashMap<>();
    for (UUID id : ids) {
      orders.findById(id).ifPresent(order -> found.put(id, order));
    }
    return CompletableFuture.completedFuture(found);
  }
}
