package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.MethodDescriptor;
import io.grpc.MethodDescriptor.MethodType;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The gRPC surface over a real network channel, with the generated stubs: unary CRUD, status codes,
 * validation, requests the wire cannot carry, {@code AdvanceOrder} and the server-streaming {@code
 * WatchOrder}.
 */
public abstract class GrpcScenarios {

  private static final long DEADLINE_SECONDS = 30;

  private ManagedChannel channel;

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  @BeforeEach
  void connect() {
    PetStoreTarget target = target();
    channel =
        ManagedChannelBuilder.forAddress(target.grpcHost(), target.grpcPort())
            .usePlaintext()
            .build();
  }

  @AfterEach
  void disconnect() throws InterruptedException {
    channel.shutdownNow();
    channel.awaitTermination(5, TimeUnit.SECONDS);
  }

  private PetServiceGrpc.PetServiceBlockingStub pets() {
    return PetServiceGrpc.newBlockingStub(channel)
        .withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS);
  }

  private OrderServiceGrpc.OrderServiceBlockingStub orders() {
    return OrderServiceGrpc.newBlockingStub(channel)
        .withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS);
  }

  private Pet newPet(String name) {
    return pets()
        .createPet(
            Pet.builder()
                .name(name)
                .kind(Bird.builder().species("Parrot").canTalk(true).build())
                .build());
  }

  private Order newOrder(String petName) {
    Pet pet = newPet(petName);
    return orders().placeOrder(PlaceOrderRequest.builder().petIds(List.of(pet.id())).build());
  }

  private Order advance(Order order, OrderStatus status) {
    return orders()
        .advanceOrder(AdvanceOrderRequest.builder().orderId(order.id()).status(status).build());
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
    HttpCalls.Reply created =
        new HttpCalls(target())
            .post("/pets", ScenarioJson.write(Pet.builder().name("Rest").build()));
    assertTrue(created.isSuccess(), created.status() + " " + created.body());
    Pet viaRest = created.as(Pet.class);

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
    Order order = newOrder("Advanced");

    Order advanced = advance(order, OrderStatus.ORDER_STATUS_PACKED);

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
  void aWatchOrderStreamOpenedBeforeAdvanceOrderReceivesTheUpdate() {
    Order order = newOrder("Followed");
    Iterator<OrderStatusUpdate> updates =
        orders().watchOrder(WatchOrderRequest.builder().orderId(order.id().toString()).build());
    OrderStatusUpdate current = updates.next();
    assertEquals(order.id().toString(), current.orderId());
    assertEquals(OrderStatus.ORDER_STATUS_PLACED, current.status());

    advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

    OrderStatusUpdate update = updates.next();
    assertEquals(order.id().toString(), update.orderId());
    assertEquals(OrderStatus.ORDER_STATUS_DELIVERED, update.status());
    assertFalse(updates.hasNext());
  }

  @Test
  void watchOrderStreamsTheCurrentStatusThenEachChangeThenCompletes() {
    Order order = newOrder("Streamy");

    Iterator<OrderStatusUpdate> updates =
        orders().watchOrder(WatchOrderRequest.builder().orderId(order.id().toString()).build());
    assertEquals(OrderStatus.ORDER_STATUS_PLACED, updates.next().status());
    advance(order, OrderStatus.ORDER_STATUS_PACKED);
    advance(order, OrderStatus.ORDER_STATUS_SHIPPED);
    advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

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
  void watchingADeliveredOrderSendsItsStatusOnceAndCompletes() {
    Order order = newOrder("Done");
    advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

    List<OrderStatus> seen = new ArrayList<>();
    orders()
        .watchOrder(WatchOrderRequest.builder().orderId(order.id().toString()).build())
        .forEachRemaining(update -> seen.add(update.status()));

    assertEquals(List.of(OrderStatus.ORDER_STATUS_DELIVERED), seen);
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
    return ClientCalls.blockingUnaryCall(
        channel,
        raw,
        CallOptions.DEFAULT.withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS),
        request);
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
}
