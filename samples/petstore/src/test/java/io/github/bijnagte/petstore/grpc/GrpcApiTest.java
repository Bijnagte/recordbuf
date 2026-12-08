package io.github.bijnagte.petstore.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.DeletePetRequest;
import io.github.bijnagte.petstore.model.GetOrderRequest;
import io.github.bijnagte.petstore.model.GetPetRequest;
import io.github.bijnagte.petstore.model.ListPetsRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderServiceGrpc;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetServiceGrpc;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.github.bijnagte.petstore.model.WatchOrderRequest;
import io.grpc.CallOptions;
import io.grpc.ClientCall;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.MethodDescriptor.MethodType;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.stub.ClientCalls;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"spring.grpc.server.port=0", "spring.grpc.server.inprocess.name=petstore-test"})
class GrpcApiTest {

  @LocalServerPort int port;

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
            Pet.builder()
                .name(name)
                .kind(Bird.builder().species("Parrot").canTalk(true).build())
                .build());
  }

  @Test
  void unaryCrudOverGrpc() {
    Pet created = newPet("Polly");

    assertEquals(created, pets().getPet(GetPetRequest.builder().id(created.id()).build()));
    assertTrue(pets().listPets(ListPetsRequest.builder().build()).pets().contains(created));

    Pet updated = pets().updatePet(created.toBuilder().name("Pretty Polly").build());
    assertEquals("Pretty Polly", updated.name());

    pets().deletePet(DeletePetRequest.builder().id(created.id()).build());
    StatusRuntimeException gone =
        assertThrows(
            StatusRuntimeException.class,
            () -> pets().getPet(GetPetRequest.builder().id(created.id()).build()));
    assertEquals(Status.Code.NOT_FOUND, gone.getStatus().getCode());
  }

  /** Covers AE1: a pet created over REST is the same record over gRPC. */
  @Test
  void petCreatedOverRestIsReturnedByGrpc() {
    Pet viaRest =
        RestClient.create("http://localhost:" + port)
            .post()
            .uri("/pets")
            .contentType(MediaType.APPLICATION_JSON)
            .body(Pet.builder().name("Rest").build())
            .retrieve()
            .body(Pet.class);

    Pet viaGrpc = pets().getPet(GetPetRequest.builder().id(viaRest.id()).build());

    assertEquals(viaRest, viaGrpc);
  }

  @Test
  void unknownOrderIsNotFound() {
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () -> orders().getOrder(GetOrderRequest.builder().id(UUID.randomUUID()).build()));
    assertEquals(Status.Code.NOT_FOUND, e.getStatus().getCode());
  }

  @Test
  void advanceOrderMovesAPlacedOrderAndALaterGetOrderSeesIt() {
    Pet pet = newPet("Advanced");
    Order order =
        orders().placeOrder(PlaceOrderRequest.builder().petIds(List.of(pet.id())).build());

    Order advanced =
        orders()
            .advanceOrder(
                AdvanceOrderRequest.builder()
                    .orderId(order.id())
                    .status(OrderStatus.ORDER_STATUS_PACKED)
                    .build());

    assertEquals(OrderStatus.ORDER_STATUS_PACKED, advanced.status());
    assertEquals(advanced, orders().getOrder(GetOrderRequest.builder().id(order.id()).build()));
  }

  @Test
  void advancingAnUnknownOrderIsNotFound() {
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () ->
                orders()
                    .advanceOrder(
                        AdvanceOrderRequest.builder()
                            .orderId(UUID.randomUUID())
                            .status(OrderStatus.ORDER_STATUS_PACKED)
                            .build()));
    assertEquals(Status.Code.NOT_FOUND, e.getStatus().getCode());
  }

  @Test
  void aWatchOrderStreamOpenedBeforeAdvanceOrderReceivesTheUpdate() throws InterruptedException {
    Pet pet = newPet("Followed");
    Order order =
        orders().placeOrder(PlaceOrderRequest.builder().petIds(List.of(pet.id())).build());
    Iterator<OrderStatusUpdate> updates =
        orders().watchOrder(WatchOrderRequest.builder().orderId(order.id().toString()).build());
    awaitWatchers(order.id(), 1);

    orders()
        .advanceOrder(
            AdvanceOrderRequest.builder()
                .orderId(order.id())
                .status(OrderStatus.ORDER_STATUS_DELIVERED)
                .build());

    OrderStatusUpdate update = updates.next();
    assertEquals(order.id().toString(), update.orderId());
    assertEquals(OrderStatus.ORDER_STATUS_DELIVERED, update.status());
    assertFalse(updates.hasNext());
  }

  @Test
  void watchOrderStreamsStatusChangesThenCompletes() throws InterruptedException {
    Pet pet = newPet("Streamy");
    Order order =
        orders().placeOrder(PlaceOrderRequest.builder().petIds(List.of(pet.id())).build());

    Iterator<OrderStatusUpdate> updates =
        orders().watchOrder(WatchOrderRequest.builder().orderId(order.id().toString()).build());
    // The watcher registers once the server handles the call; wait for that before advancing.
    awaitWatchers(order.id(), 1);
    orders.advance(order.id(), OrderStatus.ORDER_STATUS_PACKED);
    orders.advance(order.id(), OrderStatus.ORDER_STATUS_SHIPPED);
    orders.advance(order.id(), OrderStatus.ORDER_STATUS_DELIVERED);

    List<OrderStatus> seen = new ArrayList<>();
    updates.forEachRemaining(update -> seen.add(update.status()));
    assertEquals(
        List.of(
            OrderStatus.ORDER_STATUS_PACKED,
            OrderStatus.ORDER_STATUS_SHIPPED,
            OrderStatus.ORDER_STATUS_DELIVERED),
        seen);
  }

  @Test
  void cancellingTheStreamReleasesTheWatcher() throws InterruptedException {
    Pet pet = newPet("Quitter");
    Order order =
        orders().placeOrder(PlaceOrderRequest.builder().petIds(List.of(pet.id())).build());

    ClientCall<WatchOrderRequest, OrderStatusUpdate> call =
        channel.newCall(OrderServiceGrpc.getWatchOrderMethod(), CallOptions.DEFAULT);
    call.start(new ClientCall.Listener<>() {}, new Metadata());
    call.sendMessage(WatchOrderRequest.builder().orderId(order.id().toString()).build());
    call.halfClose();
    call.request(1);
    awaitWatchers(order.id(), 1);

    call.cancel("done", null);

    awaitWatchers(order.id(), 0);
  }

  private void awaitWatchers(UUID orderId, int expected) throws InterruptedException {
    long deadline = System.nanoTime() + 5_000_000_000L;
    while (orders.watcherCount(orderId) != expected && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
    assertEquals(expected, orders.watcherCount(orderId));
  }

  @Test
  void blankNameIsInvalidArgumentNamingTheField() {
    StatusRuntimeException e = assertThrows(StatusRuntimeException.class, () -> newPet(" "));

    assertEquals(Status.Code.INVALID_ARGUMENT, e.getStatus().getCode());
    assertTrue(e.getStatus().getDescription().contains("name"), e.getStatus().getDescription());
  }

  /**
   * The request marshaller decodes before the handler and the interceptors run, so a request whose
   * id is not a UUID never reaches the service. grpc-java answers a request it cannot parse with
   * {@code UNKNOWN}, as it does for protobuf-java services.
   */
  @Test
  void unparseableIdOnTheWireFailsTheCall() {
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () ->
                callWithRawRequest(PetServiceGrpc.getGetPetMethod(), stringField(1, "not-a-uuid")));

    assertEquals(Status.Code.UNKNOWN, e.getStatus().getCode());
  }

  /** A pet id that is not a UUID is rejected the same way inside the repeated {@code petIds}. */
  @Test
  void unparseablePetIdInAnOrderFailsTheCall() {
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () ->
                callWithRawRequest(OrderServiceGrpc.getPlaceOrderMethod(), stringField(1, "nope")));

    assertEquals(Status.Code.UNKNOWN, e.getStatus().getCode());
  }

  /** One length-delimited field, which a typed record would not produce with a bad value. */
  private static byte[] stringField(int number, String value) {
    byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
    byte[] field = new byte[bytes.length + 2];
    field[0] = (byte) (number << 3 | 2);
    field[1] = (byte) bytes.length;
    System.arraycopy(bytes, 0, field, 2, bytes.length);
    return field;
  }

  private byte[] callWithRawRequest(MethodDescriptor<?, ?> method, byte[] request) {
    MethodDescriptor<byte[], byte[]> raw =
        MethodDescriptor.<byte[], byte[]>newBuilder()
            .setType(MethodType.UNARY)
            .setFullMethodName(method.getFullMethodName())
            .setRequestMarshaller(new RawBytes())
            .setResponseMarshaller(new RawBytes())
            .build();
    return ClientCalls.blockingUnaryCall(channel, raw, CallOptions.DEFAULT, request);
  }

  /** Passes the bytes through, so a test can send what a typed record would not produce. */
  private static final class RawBytes implements MethodDescriptor.Marshaller<byte[]> {
    @Override
    public InputStream stream(byte[] value) {
      return new ByteArrayInputStream(value);
    }

    @Override
    public byte[] parse(InputStream stream) {
      try {
        return stream.readAllBytes();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  /** A newer client may send fields this schema does not know; they pass through untouched. */
  @Test
  void unknownFieldsFromANewerClientSurviveTheRoundTrip() throws IOException {
    Pet pet = newPet("Evolving");
    byte[] newer = pet.toByteArray();
    byte[] withExtra = java.util.Arrays.copyOf(newer, newer.length + 3);
    // field 99, varint, value 7
    withExtra[newer.length] = (byte) 0x98;
    withExtra[newer.length + 1] = 0x06;
    withExtra[newer.length + 2] = 0x07;
    Pet fromNewerClient = Pet.fromBytes(withExtra);
    assertFalse(fromNewerClient.unknownFields().isEmpty());

    pets().updatePet(fromNewerClient);

    byte[] stored = pets().getPet(GetPetRequest.builder().id(pet.id()).build()).toByteArray();
    assertEquals(0x07, stored[stored.length - 1]);
    assertEquals((byte) 0x98, stored[stored.length - 3]);
  }
}
