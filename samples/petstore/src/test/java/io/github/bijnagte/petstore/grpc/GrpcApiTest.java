package io.github.bijnagte.petstore.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.GetPetRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderIdView;
import io.github.bijnagte.petstore.model.OrderServiceGrpc;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetServiceGrpc;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.github.bijnagte.petstore.model.UpdatePetRequest;
import io.github.bijnagte.petstore.model.WatchOrderRequest;
import io.grpc.CallOptions;
import io.grpc.ClientCall;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.inprocess.InProcessChannelBuilder;
import java.io.IOException;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * The gRPC tests that need the app's internals: the watcher count after a cancel, and the unknown
 * fields a stored record keeps. The black-box gRPC scenarios live in {@code
 * samples/scenarios/src/grpc} and run through {@code SpringGrpcScenariosTest}.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"spring.grpc.server.port=0", "spring.grpc.server.inprocess.name=petstore-test"})
class GrpcApiTest {

  @Autowired OrderService orders;

  private ManagedChannel channel;

  @BeforeEach
  void connect() {
    channel = InProcessChannelBuilder.forName("petstore-test").build();
  }

  private PetServiceGrpc.PetServiceBlockingStub pets() {
    return PetServiceGrpc.newBlockingStub(channel);
  }

  private OrderServiceGrpc.OrderServiceBlockingStub orders() {
    return OrderServiceGrpc.newBlockingStub(channel);
  }

  @AfterEach
  void disconnect() {
    channel.shutdownNow();
  }

  private Pet newPet(String name) {
    return pets()
        .createPet(
            PetData.builder()
                .name(name)
                .kind(Bird.builder().species("Parrot").canTalk(true).build())
                .build());
  }

  /** The client code the docs site's gRPC page shows. */
  @Test
  void aClientSendsAndReceivesRecords() {
    // --8<-- [start:client]
    PetServiceGrpc.PetServiceBlockingStub pets = PetServiceGrpc.newBlockingStub(channel);

    Pet created = pets.createPet(PetData.builder().name("Rex").priceCents(12_000).build());
    Pet found = pets.getPet(GetPetRequest.builder().petId(created.toPetId()).build());
    // --8<-- [end:client]

    assertEquals(created, found);
  }

  @Test
  void cancellingTheStreamReleasesTheWatcher() throws Exception {
    Pet pet = newPet("Quitter");
    Order order =
        orders().placeOrder(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());

    ClientCall<WatchOrderRequest, OrderStatusUpdate> call =
        channel.newCall(OrderServiceGrpc.getWatchOrderMethod(), CallOptions.DEFAULT);
    CompletableFuture<OrderStatusUpdate> current = new CompletableFuture<>();
    call.start(
        new ClientCall.Listener<>() {
          @Override
          public void onMessage(OrderStatusUpdate update) {
            current.complete(update);
          }
        },
        new Metadata());
    call.sendMessage(WatchOrderRequest.builder().orderId(order.toOrderId()).build());
    call.halfClose();
    call.request(1);
    assertEquals(OrderStatus.ORDER_STATUS_PLACED, current.get(10, TimeUnit.SECONDS).status());
    assertEquals(1, orders.watcherCount(order));

    call.cancel("done", null);

    awaitWatchers(order, 0);
  }

  /**
   * The stream completes at DELIVERED, and the watcher goes with it: a later advance must neither
   * find a watcher that is gone from the wire nor fail because of it.
   */
  @Test
  void watchingToDeliveredReleasesTheWatcherAndALaterAdvanceSucceeds() throws Exception {
    Pet pet = newPet("Finisher");
    Order order =
        orders().placeOrder(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());

    Iterator<OrderStatusUpdate> updates =
        orders().watchOrder(WatchOrderRequest.builder().orderId(order.toOrderId()).build());
    assertEquals(OrderStatus.ORDER_STATUS_PLACED, updates.next().status());
    assertEquals(1, orders.watcherCount(order));

    orders.advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

    assertEquals(OrderStatus.ORDER_STATUS_DELIVERED, updates.next().status());
    assertFalse(updates.hasNext());
    awaitWatchers(order, 0);
    assertEquals(
        OrderStatus.ORDER_STATUS_SHIPPED,
        orders.advance(order, OrderStatus.ORDER_STATUS_SHIPPED).status());
  }

  private void awaitWatchers(OrderIdView orderId, int expected) throws InterruptedException {
    long deadline = System.nanoTime() + 5_000_000_000L;
    while (orders.watcherCount(orderId) != expected && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
    assertEquals(expected, orders.watcherCount(orderId));
  }

  /**
   * A newer client may send fields this schema does not know; they pass through untouched. The
   * unknown field here is in the pet's data, which the stored pet keeps as its own view.
   */
  @Test
  void unknownFieldsFromANewerClientSurviveTheRoundTrip() throws IOException {
    Pet pet = newPet("Evolving");
    byte[] newer = pet.toPetData().toByteArray();
    byte[] withExtra = Arrays.copyOf(newer, newer.length + 3);
    // field 99, varint, value 7
    withExtra[newer.length] = (byte) 0x98;
    withExtra[newer.length + 1] = 0x06;
    withExtra[newer.length + 2] = 0x07;
    PetData fromNewerClient = PetData.fromBytes(withExtra);
    assertFalse(fromNewerClient.unknownFields().isEmpty());

    pets().updatePet(UpdatePetRequest.builder().petId(pet.toPetId()).data(fromNewerClient).build());

    byte[] stored =
        pets()
            .getPet(GetPetRequest.builder().petId(pet.toPetId()).build())
            .toPetData()
            .toByteArray();
    assertEquals(0x07, stored[stored.length - 1]);
    assertEquals((byte) 0x98, stored[stored.length - 3]);
  }
}
