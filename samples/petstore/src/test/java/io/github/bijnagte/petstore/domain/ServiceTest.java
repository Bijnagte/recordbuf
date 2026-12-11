package io.github.bijnagte.petstore.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderEvent;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.PetStatus;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ServiceTest {

  private static final Instant NOW = Instant.parse("2026-11-27T10:00:00.123456789Z");

  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final InMemoryPetRepository petRepository = new InMemoryPetRepository();
  private final AvroEventLog eventLog = new AvroEventLog();
  private final PetService petService = new PetService(petRepository, clock);
  private final OrderService orderService =
      new OrderService(new InMemoryOrderRepository(), petRepository, eventLog, clock);

  @Test
  void petCrudLifecycle() {
    Pet created = petService.create(PetData.builder().name("Rex").build());

    assertEquals(NOW, created.addedAt());
    assertEquals(PetStatus.PET_STATUS_AVAILABLE, created.status());
    assertEquals(created, petService.get(created));
    assertEquals(created, petService.get(PetId.builder().id(created.id()).build()));
    assertEquals(List.of(created), petService.list());

    Pet updated = petService.update(created, PetData.builder().name("Max").build());
    assertEquals("Max", updated.name());
    assertEquals(created.id(), updated.id());
    assertEquals(NOW, updated.addedAt());
    assertEquals(NOW, updated.updatedAt());

    petService.delete(created);
    assertEquals(List.of(), petService.list());
  }

  @Test
  void missingPetsAreReportedAsNotFound() {
    PetId unknown = PetId.builder().id(UUID.randomUUID()).build();
    assertThrows(NotFoundException.class, () -> petService.get(unknown));
    assertThrows(
        NotFoundException.class, () -> petService.update(unknown, PetData.builder().build()));
    assertThrows(NotFoundException.class, () -> petService.delete(unknown));
  }

  /** Covers AE2 at the service level: the stored Avro bytes decode to the placed order. */
  @Test
  void placingAnOrderAppendsOneDecodableAvroEvent() {
    Pet pet = petService.create(PetData.builder().name("Rex").build());

    Order order =
        orderService.place(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());

    List<OrderEvent> events = orderService.events();
    assertEquals(1, events.size());
    assertEquals(order.id(), events.get(0).id());
    assertEquals(order, events.get(0).order());
  }

  @Test
  void orderForAnUnknownPetStoresAndLogsNothing() {
    assertThrows(
        NotFoundException.class,
        () ->
            orderService.place(
                PlaceOrderRequest.builder()
                    .petIds(List.of(PetId.builder().id(UUID.randomUUID()).build()))
                    .build()));

    assertTrue(orderService.events().isEmpty());
  }

  @Test
  void watchersSeeTheCurrentStatusThenChangesUntilTheyStop() {
    Pet pet = petService.create(PetData.builder().name("Rex").build());
    Order order =
        orderService.place(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());
    List<OrderStatusUpdate> seen = new ArrayList<>();

    Runnable stop = orderService.watch(order, seen::add);
    orderService.advance(order, OrderStatus.ORDER_STATUS_PACKED);
    stop.run();
    orderService.advance(order, OrderStatus.ORDER_STATUS_SHIPPED);

    assertEquals(
        List.of(OrderStatus.ORDER_STATUS_PLACED, OrderStatus.ORDER_STATUS_PACKED),
        seen.stream().map(OrderStatusUpdate::status).toList());
  }

  @Test
  void aWatcherOfADeliveredOrderStillGetsItsCurrentStatus() {
    Pet pet = petService.create(PetData.builder().name("Rex").build());
    Order order =
        orderService.place(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());
    orderService.advance(order, OrderStatus.ORDER_STATUS_DELIVERED);
    List<OrderStatusUpdate> seen = new ArrayList<>();

    orderService.watch(order, seen::add);

    assertEquals(1, seen.size());
    assertEquals(order.id(), seen.get(0).id());
    assertEquals(OrderStatus.ORDER_STATUS_DELIVERED, seen.get(0).status());
  }

  @Test
  void aWatcherThatThrowsIsDroppedAndNeverFailsTheAdvance() {
    Pet pet = petService.create(PetData.builder().name("Rex").build());
    Order order =
        orderService.place(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());
    List<OrderStatusUpdate> healthy = new ArrayList<>();
    AtomicInteger broken = new AtomicInteger();
    orderService.watch(
        order,
        update -> {
          if (broken.incrementAndGet() > 1) {
            throw new IllegalStateException("call already closed");
          }
        });
    orderService.watch(order, healthy::add);

    Order packed = orderService.advance(order, OrderStatus.ORDER_STATUS_PACKED);
    Order shipped = orderService.advance(order, OrderStatus.ORDER_STATUS_SHIPPED);

    assertEquals(OrderStatus.ORDER_STATUS_PACKED, packed.status());
    assertEquals(OrderStatus.ORDER_STATUS_SHIPPED, shipped.status());
    assertEquals(2, broken.get(), "the throwing watcher is not called again once dropped");
    assertEquals(1, orderService.watcherCount(order));
    assertEquals(
        List.of(
            OrderStatus.ORDER_STATUS_PLACED,
            OrderStatus.ORDER_STATUS_PACKED,
            OrderStatus.ORDER_STATUS_SHIPPED),
        healthy.stream().map(OrderStatusUpdate::status).toList());
  }

  @Test
  void stoppingTheLastWatcherLeavesNoWatchersAndAStopIsRepeatable() {
    Pet pet = petService.create(PetData.builder().name("Rex").build());
    Order order =
        orderService.place(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());

    Runnable stop = orderService.watch(order, update -> {});
    assertEquals(1, orderService.watcherCount(order));
    stop.run();
    stop.run();

    assertEquals(0, orderService.watcherCount(order));
  }

  /**
   * Advances and watches race. Whatever the interleaving, a watcher is never called from two
   * threads at once, and the last update it sees is the status the order ended with (an update
   * delivered out of order would leave it behind).
   */
  @Test
  void concurrentAdvancesAndWatchesDeliverInOrderFromOneThreadAtATime() throws Exception {
    Pet pet = petService.create(PetData.builder().name("Rex").build());
    Order order =
        orderService.place(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());
    OrderStatus[] statuses = {
      OrderStatus.ORDER_STATUS_PACKED,
      OrderStatus.ORDER_STATUS_SHIPPED,
      OrderStatus.ORDER_STATUS_DELIVERED
    };
    int watchers = 40;
    int advances = 300;
    AtomicInteger inFlight = new AtomicInteger();
    AtomicInteger overlaps = new AtomicInteger();
    List<List<OrderStatus>> seen = new ArrayList<>();
    CountDownLatch go = new CountDownLatch(1);

    try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
      List<Future<?>> work = new ArrayList<>();
      for (int w = 0; w < watchers; w++) {
        List<OrderStatus> forWatcher = new ArrayList<>();
        seen.add(forWatcher);
        work.add(
            pool.submit(() -> {
              go.await();
              orderService.watch(
                  order,
                  update -> {
                    if (inFlight.incrementAndGet() > 1) {
                      overlaps.incrementAndGet();
                    }
                    forWatcher.add(update.status());
                    inFlight.decrementAndGet();
                  });
              return null;
            }));
      }
      for (int a = 0; a < advances; a++) {
        OrderStatus status = statuses[a % statuses.length];
        work.add(
            pool.submit(() -> {
              go.await();
              return orderService.advance(order, status);
            }));
      }
      go.countDown();
      for (Future<?> future : work) {
        future.get(30, TimeUnit.SECONDS);
      }
    }

    // The listeners of one order share the lock, so none is called while another is.
    assertEquals(0, overlaps.get());
    OrderStatus last = orderService.get(order).status();
    for (List<OrderStatus> forWatcher : seen) {
      assertEquals(last, forWatcher.get(forWatcher.size() - 1));
    }
  }

  @Test
  void concurrentOrdersAreAllLogged() throws InterruptedException {
    Pet pet = petService.create(PetData.builder().name("Rex").build());
    PlaceOrderRequest request = PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build();
    int orders = 50;

    try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
      for (int i = 0; i < orders; i++) {
        pool.submit(() -> orderService.place(request));
      }
      pool.shutdown();
      assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
    }

    assertEquals(orders, orderService.events().size());
  }

  @Test
  void seedPetsAreAvailableAndTheLogStartsEmpty() {
    SeedData.pets().forEach(petService::create);

    assertEquals(3, petService.list().size());
    assertTrue(orderService.events().isEmpty());
  }
}
