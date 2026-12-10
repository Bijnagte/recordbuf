package io.github.bijnagte.petstore.domain;

import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderEvent;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Order operations shared by the REST, gRPC and GraphQL endpoints. */
@Service
public class OrderService {

  private static final Logger LOG = LoggerFactory.getLogger(OrderService.class);

  private final OrderRepository orders;
  private final PetRepository pets;
  private final EventLog eventLog;
  private final Clock clock;
  private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<Consumer<OrderStatusUpdate>>>
      listeners = new ConcurrentHashMap<>();

  /**
   * Serializes {@link #advance} and the first update of {@link #watch} for the orders that share a
   * lock (an order id picks one by its hash). Holding it across the save and the notification keeps
   * the updates of an order in the order they happened, delivered by one thread at a time, which is
   * what a stream observer that is not thread-safe needs.
   */
  private final ReentrantLock[] orderLocks = newOrderLocks();

  /**
   * Creates the service.
   *
   * @param orders where orders are stored
   * @param pets used to check that ordered pets exist
   * @param eventLog receives an event for every placed order
   * @param clock the source of "now"
   */
  public OrderService(OrderRepository orders, PetRepository pets, EventLog eventLog, Clock clock) {
    this.orders = orders;
    this.pets = pets;
    this.eventLog = eventLog;
    this.clock = clock;
  }

  /**
   * Places an order and records an event for it.
   *
   * @param request the pets to order
   * @return the stored order
   * @throws NotFoundException when a pet does not exist; nothing is stored or logged then
   */
  public Order place(PlaceOrderRequest request) {
    for (UUID petId : request.petIds()) {
      if (pets.findById(petId).isEmpty()) {
        throw new NotFoundException("pet", petId.toString());
      }
    }
    // The Avro event log keeps timestamps in microseconds. Truncating here keeps the order and the
    // event it produces equal after the event is decoded, whatever resolution the clock has.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    Order order =
        orders.save(
            Order.builder()
                .id(UUID.randomUUID())
                .petIds(request.petIds())
                .attributes(request.attributes())
                .status(OrderStatus.ORDER_STATUS_PLACED)
                .placedAt(now)
                .build());
    eventLog.append(
        OrderEvent.builder()
            .orderId(order.id().toString())
            .status(order.status())
            .occurredAt(now)
            .order(order)
            .build());
    return order;
  }

  /**
   * Finds an order.
   *
   * @param id the order id
   * @return the order
   * @throws NotFoundException when there is no such order
   */
  public Order get(UUID id) {
    return orders
        .findById(id)
        .orElseThrow(() -> new NotFoundException("order", String.valueOf(id)));
  }

  /**
   * Moves an order to a new status and tells everyone watching it. Advances of one order happen one
   * at a time, so the watchers see the statuses in the order the orders store them.
   *
   * @param id the order id
   * @param status the new status
   * @return the updated order
   * @throws NotFoundException when there is no such order
   */
  public Order advance(UUID id, OrderStatus status) {
    ReentrantLock lock = lockFor(id);
    lock.lock();
    try {
      Order updated = orders.save(get(id).toBuilder().status(status).build());
      OrderStatusUpdate update =
          OrderStatusUpdate.builder()
              .orderId(id.toString())
              .status(status)
              .at(clock.instant())
              .build();
      List<Consumer<OrderStatusUpdate>> watching =
          List.copyOf(listeners.getOrDefault(id, new CopyOnWriteArrayList<>()));
      for (Consumer<OrderStatusUpdate> listener : watching) {
        try {
          listener.accept(update);
        } catch (RuntimeException e) {
          // A broken watcher must not fail the advance for its caller or starve the others.
          unregister(id, listener);
          LOG.warn("Dropping the watcher of order {}: it threw", id, e);
        }
      }
      return updated;
    } finally {
      lock.unlock();
    }
  }

  /**
   * Watches an order's status. The listener first gets one update with the order's current status,
   * then one for every later change. The first update is delivered once the listener is registered
   * and before any {@link #advance} of the order can notify it, so a watcher sees every change
   * after the status it started with, in order, and never from two threads at once. A listener that
   * throws is dropped; the exception does not reach whoever advanced the order.
   *
   * @param id the order id
   * @param listener called with the current status, then for every later change
   * @return a handle that stops the watching
   * @throws NotFoundException when there is no such order
   */
  public Runnable watch(UUID id, Consumer<OrderStatusUpdate> listener) {
    get(id);
    ReentrantLock lock = lockFor(id);
    lock.lock();
    try {
      OrderStatusUpdate current =
          OrderStatusUpdate.builder()
              .orderId(id.toString())
              .status(get(id).status())
              .at(clock.instant())
              .build();
      listeners.compute(
          id,
          (key, forOrder) -> {
            CopyOnWriteArrayList<Consumer<OrderStatusUpdate>> list =
                forOrder == null ? new CopyOnWriteArrayList<>() : forOrder;
            list.add(listener);
            return list;
          });
      try {
        listener.accept(current);
      } catch (RuntimeException e) {
        unregister(id, listener);
        throw e;
      }
    } finally {
      lock.unlock();
    }
    return () -> unregister(id, listener);
  }

  /** Removes a listener, and the order's list once the last listener is gone. */
  private void unregister(UUID id, Consumer<OrderStatusUpdate> listener) {
    listeners.computeIfPresent(
        id,
        (key, forOrder) -> {
          forOrder.remove(listener);
          return forOrder.isEmpty() ? null : forOrder;
        });
  }

  private ReentrantLock lockFor(UUID id) {
    return orderLocks[Math.floorMod(id.hashCode(), orderLocks.length)];
  }

  private static ReentrantLock[] newOrderLocks() {
    ReentrantLock[] locks = new ReentrantLock[64];
    for (int i = 0; i < locks.length; i++) {
      locks[i] = new ReentrantLock();
    }
    return locks;
  }

  /**
   * Counts the watchers of an order.
   *
   * @param id the order id
   * @return how many listeners are still registered
   */
  public int watcherCount(UUID id) {
    CopyOnWriteArrayList<Consumer<OrderStatusUpdate>> forOrder = listeners.get(id);
    return forOrder == null ? 0 : forOrder.size();
  }

  /**
   * Reads the event log.
   *
   * @return every recorded order event, oldest first
   */
  public List<OrderEvent> events() {
    return eventLog.events();
  }
}
