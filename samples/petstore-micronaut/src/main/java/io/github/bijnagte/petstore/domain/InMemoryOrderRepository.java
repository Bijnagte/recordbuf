package io.github.bijnagte.petstore.domain;

import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import io.github.bijnagte.petstore.model.OrderIdView;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** An {@link OrderRepository} backed by a concurrent map keyed by {@link OrderId#toKey()}. */
@Singleton
public class InMemoryOrderRepository implements OrderRepository {

  private final ConcurrentHashMap<OrderId, Order> orders = new ConcurrentHashMap<>();

  @Override
  public Order save(Order order) {
    orders.put(order.toOrderId().toKey(), order);
    return order;
  }

  @Override
  public Optional<Order> findById(OrderIdView id) {
    return Optional.ofNullable(orders.get(id.toOrderId().toKey()));
  }
}
