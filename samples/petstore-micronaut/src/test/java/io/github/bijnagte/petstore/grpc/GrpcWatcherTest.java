package io.github.bijnagte.petstore.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderIdView;
import io.github.bijnagte.petstore.model.OrderServiceGrpc;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.github.bijnagte.petstore.model.WatchOrderRequest;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.micronaut.grpc.server.GrpcEmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * The gRPC {@code WatchOrder} test that needs the app's internals: the watcher count once the
 * stream has completed. The black-box stream scenarios live in {@code samples/scenarios/src/grpc}.
 */
@MicronautTest
class GrpcWatcherTest {

  @Inject GrpcEmbeddedServer server;

  @Inject PetService pets;

  @Inject OrderService orders;

  /**
   * The stream completes at DELIVERED, and the watcher goes with it: a later advance must neither
   * find a watcher that is gone from the wire nor fail because of it.
   */
  @Test
  void watchingToDeliveredReleasesTheWatcherAndALaterAdvanceSucceeds() throws Exception {
    Pet pet =
        pets.create(
            PetData.builder()
                .name("Finisher")
                .kind(Bird.builder().species("Parrot").canTalk(true).build())
                .build());
    Order order = orders.place(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());
    ManagedChannel channel =
        ManagedChannelBuilder.forAddress("localhost", server.getPort()).usePlaintext().build();
    try {
      Iterator<OrderStatusUpdate> updates =
          OrderServiceGrpc.newBlockingStub(channel)
              .watchOrder(WatchOrderRequest.builder().orderId(order.toOrderId()).build());
      assertEquals(OrderStatus.ORDER_STATUS_PLACED, updates.next().status());
      assertEquals(1, orders.watcherCount(order));

      orders.advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

      assertEquals(OrderStatus.ORDER_STATUS_DELIVERED, updates.next().status());
      assertFalse(updates.hasNext());
      awaitWatchers(order, 0);
      assertEquals(
          OrderStatus.ORDER_STATUS_SHIPPED,
          orders.advance(order, OrderStatus.ORDER_STATUS_SHIPPED).status());
    } finally {
      channel.shutdownNow();
    }
  }

  private void awaitWatchers(OrderIdView orderId, int expected) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (orders.watcherCount(orderId) != expected && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
    assertEquals(expected, orders.watcherCount(orderId));
  }
}
