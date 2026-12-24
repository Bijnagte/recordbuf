package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.PetServiceGrpc;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.github.bijnagte.petstore.model.UpdatePetRequest;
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
import java.util.Arrays;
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
            PetData.builder()
                .name(name)
                .kind(Bird.builder().species("Parrot").canTalk(true).build())
                .build());
  }

  private Order newOrder(String petName) {
    Pet pet = newPet(petName);
    return orders().placeOrder(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());
  }

  private Order advance(Order order, OrderStatus status) {
    return orders()
        .advanceOrder(
            AdvanceOrderRequest.builder().orderId(order.toOrderId()).status(status).build());
  }

  @Test
  void unaryCrudOverGrpc() {
    Pet created = newPet("Polly");

    assertEquals(created, pets().getPet(GetPetRequest.builder().id(created.id()).build()));
    assertTrue(pets().listPets(ListPetsRequest.builder().build()).pets().contains(created));

    Pet updated =
        pets()
            .updatePet(
                UpdatePetRequest.builder()
                    .petId(created.toPetId())
                    .data(created.toPetData())
                    .name("Pretty Polly")
                    .build());
    assertEquals("Pretty Polly", updated.name());
    assertEquals(created.id(), updated.id());
    assertEquals(created.addedAt(), updated.addedAt());

    pets().deletePet(DeletePetRequest.builder().petId(created.toPetId()).build());
    StatusRuntimeException gone =
        assertThrows(
            StatusRuntimeException.class,
            () -> pets().getPet(GetPetRequest.builder().id(created.id()).build()));
    assertEquals(Status.Code.NOT_FOUND, gone.getStatus().getCode());
  }

  /**
   * CreatePet takes only a pet's data; the pet it returns has the id and the added-at time the
   * server assigned.
   */
  @Test
  void createPetFromDataReturnsAPetWithAServerIdAndAddedAtTime() {
    Pet created = newPet("Kiwi");

    assertNotNull(created.id());
    assertNotNull(created.addedAt());
    assertEquals("Kiwi", created.name());
  }

  /**
   * A {@code PetId} from a newer client may carry a field this schema does not know. It still names
   * the same pet: the store looks pets up by the id without its unknown fields.
   */
  @Test
  void aPetIdWithAnUnknownFieldStillFindsThePet() throws IOException {
    Pet created = newPet("Newer");
    byte[] id = created.toPetId().toByteArray();
    byte[] withExtra = Arrays.copyOf(id, id.length + 3);
    // field 99, varint, value 7
    withExtra[id.length] = (byte) 0x98;
    withExtra[id.length + 1] = 0x06;
    withExtra[id.length + 2] = 0x07;
    PetId fromNewerClient = PetId.fromBytes(withExtra);
    assertFalse(fromNewerClient.unknownFields().isEmpty());

    Pet found = pets().getPet(GetPetRequest.builder().petId(fromNewerClient).build());

    assertEquals(created, found);
  }

  /** Covers AE1: a pet created over REST is the same record over gRPC. */
  @Test
  void petCreatedOverRestIsReturnedByGrpc() {
    HttpCalls.Reply created =
        new HttpCalls(target())
            .post("/pets", ScenarioJson.write(PetData.builder().name("Rest").build()));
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
                            .id(UUID.randomUUID())
                            .status(OrderStatus.ORDER_STATUS_PACKED)
                            .build()));
    assertEquals(Status.Code.NOT_FOUND, e.getStatus().getCode());
  }

  @Test
  void aWatchOrderStreamOpenedBeforeAdvanceOrderReceivesTheUpdate() {
    Order order = newOrder("Followed");
    Iterator<OrderStatusUpdate> updates =
        orders().watchOrder(WatchOrderRequest.builder().orderId(order.toOrderId()).build());
    OrderStatusUpdate current = updates.next();
    assertEquals(order.id(), current.id());
    assertEquals(OrderStatus.ORDER_STATUS_PLACED, current.status());

    advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

    OrderStatusUpdate update = updates.next();
    assertEquals(order.id(), update.id());
    assertEquals(OrderStatus.ORDER_STATUS_DELIVERED, update.status());
    assertFalse(updates.hasNext());
  }

  @Test
  void watchOrderStreamsTheCurrentStatusThenEachChangeThenCompletes() {
    Order order = newOrder("Streamy");

    Iterator<OrderStatusUpdate> updates =
        orders().watchOrder(WatchOrderRequest.builder().orderId(order.toOrderId()).build());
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
        .watchOrder(WatchOrderRequest.builder().orderId(order.toOrderId()).build())
        .forEachRemaining(update -> seen.add(update.status()));

    assertEquals(List.of(OrderStatus.ORDER_STATUS_DELIVERED), seen);
  }

  @Test
  void blankNameIsInvalidArgumentNamingTheField() {
    StatusRuntimeException e = assertThrows(StatusRuntimeException.class, () -> newPet(" "));

    assertEquals(Status.Code.INVALID_ARGUMENT, e.getStatus().getCode());
    assertTrue(e.getStatus().getDescription().contains("name"), e.getStatus().getDescription());
  }

  /** UpdatePet's request validates the data view it flattens, so a blank name is rejected too. */
  @Test
  void blankNameOnUpdateIsInvalidArgumentNamingTheField() {
    Pet created = newPet("Valid");

    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () ->
                pets()
                    .updatePet(
                        UpdatePetRequest.builder()
                            .petId(created.toPetId())
                            .data(created.toPetData())
                            .name(" ")
                            .build()));

    assertEquals(Status.Code.INVALID_ARGUMENT, e.getStatus().getCode());
    assertTrue(
        e.getStatus().getDescription().contains("data.name"), e.getStatus().getDescription());
  }

  /**
   * The request marshaller decodes before the handler and an interceptor's onMessage, so a request
   * whose id is not a UUID never reaches the service. grpc-java answers a request it cannot parse
   * with {@code UNKNOWN}, as it does for protobuf-java services. On the wire the id is the {@code
   * id} field of the request's {@code PetId}, field 1.
   */
  @Test
  void unparseableIdOnTheWireFailsTheCall() {
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () ->
                callWithRawRequest(PetServiceGrpc.getGetPetMethod(), petIdField(1, "not-a-uuid")));

    assertEquals(Status.Code.UNKNOWN, e.getStatus().getCode());
  }

  /**
   * A pet id that is not a UUID is rejected the same way inside one {@code PetId} of the repeated
   * {@code petIds}.
   */
  @Test
  void unparseablePetIdInAnOrderFailsTheCall() {
    StatusRuntimeException e =
        assertThrows(
            StatusRuntimeException.class,
            () ->
                callWithRawRequest(OrderServiceGrpc.getPlaceOrderMethod(), petIdField(1, "nope")));

    assertEquals(Status.Code.UNKNOWN, e.getStatus().getCode());
  }

  /** Field {@code number} holding a {@code PetId} whose {@code id} (field 1) is {@code id}. */
  private static byte[] petIdField(int number, String id) {
    return lengthDelimited(number, lengthDelimited(1, id.getBytes(StandardCharsets.UTF_8)));
  }

  /** One short length-delimited field, which a typed record would not produce with a bad value. */
  private static byte[] lengthDelimited(int number, byte[] bytes) {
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
