package io.github.bijnagte.petstore.grpc;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.GetOrderRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderServiceGrpc;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.github.bijnagte.petstore.model.WatchOrderRequest;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * The gRPC order endpoints, on the server base class recordbuf generates from {@code service
 * OrderService}, including the server-streaming {@code WatchOrder}.
 */
@Component
public class OrderGrpcService extends OrderServiceGrpc.OrderServiceImplBase {

  private final OrderService orders;

  OrderGrpcService(OrderService orders) {
    this.orders = orders;
  }

  @Override
  public void placeOrder(PlaceOrderRequest request, StreamObserver<Order> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> orders.place(request));
  }

  @Override
  public void getOrder(GetOrderRequest request, StreamObserver<Order> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> orders.get(request.id()));
  }

  @Override
  public void advanceOrder(AdvanceOrderRequest request, StreamObserver<Order> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> orders.advance(request.orderId(), request.status()));
  }

  /**
   * Streams the order's current status, then each change, and completes once it is delivered, and
   * stops watching then. An order that is already delivered gets that one update and completes.
   */
  @Override
  public void watchOrder(
      WatchOrderRequest request, StreamObserver<OrderStatusUpdate> responseObserver) {
    AtomicReference<Runnable> stop = new AtomicReference<>();
    AtomicBoolean completed = new AtomicBoolean();
    Runnable handle;
    try {
      handle =
          orders.watch(
              UUID.fromString(request.orderId()),
              update -> {
                responseObserver.onNext(update);
                if (update.status() == OrderStatus.ORDER_STATUS_DELIVERED) {
                  responseObserver.onCompleted();
                  completed.set(true);
                  Runnable unregister = stop.get();
                  if (unregister != null) {
                    unregister.run();
                  }
                }
              });
    } catch (RuntimeException e) {
      responseObserver.onError(GrpcCalls.statusOf(e).asRuntimeException());
      return;
    }
    stop.set(handle);
    if (completed.get()) {
      // The stream completed before the handle existed (the first update, or an advance racing
      // this return): nothing may call onNext on it again.
      handle.run();
    }
    ((ServerCallStreamObserver<?>) responseObserver).setOnCancelHandler(handle::run);
  }
}
