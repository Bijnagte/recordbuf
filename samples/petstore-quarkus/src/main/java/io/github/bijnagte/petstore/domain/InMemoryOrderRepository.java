package io.github.bijnagte.petstore.domain;

import io.github.bijnagte.petstore.model.Order;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** An {@link OrderRepository} backed by a concurrent map. */
@Singleton
public class InMemoryOrderRepository implements OrderRepository {

  private final ConcurrentHashMap<UUID, Order> orders = new ConcurrentHashMap<>();

  @Override
  public Order save(Order order) {
    orders.put(order.id(), order);
    return order;
  }

  @Override
  public Optional<Order> findById(UUID id) {
    return Optional.ofNullable(orders.get(id));
  }
}
