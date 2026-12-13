package io.github.bijnagte.petstore.graphql;

import com.netflix.graphql.dgs.DgsDataLoader;
import io.github.bijnagte.petstore.domain.OrderRepository;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.dataloader.MappedBatchLoader;

/**
 * Order batch loader: serves {@code _entities} lookups of {@code Order}, keyed by the {@code
 * OrderId} id view. Named after the record class, like {@link PetLoader}.
 */
@DgsDataLoader(name = "io.github.bijnagte.petstore.model.Order")
class OrderLoader implements MappedBatchLoader<OrderId, Order> {

  private final OrderRepository orders;

  OrderLoader(OrderRepository orders) {
    this.orders = orders;
  }

  @Override
  public CompletionStage<Map<OrderId, Order>> load(Set<OrderId> ids) {
    Map<OrderId, Order> found = new HashMap<>();
    for (OrderId id : ids) {
      orders.findById(id).ifPresent(order -> found.put(id, order));
    }
    return CompletableFuture.completedFuture(found);
  }
}
