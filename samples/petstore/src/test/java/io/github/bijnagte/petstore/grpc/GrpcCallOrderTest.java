package io.github.bijnagte.petstore.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.bijnagte.petstore.model.GetPetRequest;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetServiceGrpc;
import io.grpc.CallOptions;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.ClientCalls;
import io.grpc.stub.StreamObserver;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The order of a unary call on the server, as the docs site's gRPC page draws it. */
class GrpcCallOrderTest {

  private final List<String> steps = new CopyOnWriteArrayList<>();
  private Server server;
  private ManagedChannel channel;

  @BeforeEach
  void start() throws IOException {
    server =
        InProcessServerBuilder.forName("call-order")
            .directExecutor()
            .intercept(new Recorder())
            .addService(
                new PetServiceGrpc.PetServiceImplBase() {
                  @Override
                  public void getPet(GetPetRequest request, StreamObserver<Pet> observer) {
                    steps.add("service");
                    observer.onError(Status.NOT_FOUND.asRuntimeException());
                  }
                })
            .build()
            .start();
    channel = InProcessChannelBuilder.forName("call-order").directExecutor().build();
  }

  @AfterEach
  void stop() {
    channel.shutdownNow();
    server.shutdownNow();
  }

  @Test
  void anInterceptorSeesTheTypedRequestBeforeTheService() throws IOException {
    byte[] valid = GetPetRequest.builder().id(UUID.randomUUID()).build().toByteArray();

    assertEquals(Status.Code.NOT_FOUND, call(valid));

    assertEquals(
        List.of("interceptCall", "onMessage GetPetRequest", "onHalfClose", "service"), steps);
  }

  @Test
  void aRequestThatDoesNotDecodeReachesNeitherOnMessageNorTheService() {
    byte[] withoutTheRequiredId = {};

    assertEquals(Status.Code.UNKNOWN, call(withoutTheRequiredId));

    assertEquals(List.of("interceptCall"), steps);
  }

  private Status.Code call(byte[] request) {
    var method =
        PetServiceGrpc.getGetPetMethod().toBuilder(
                new RawBytes(), PetServiceGrpc.getGetPetMethod().getResponseMarshaller())
            .build();
    return assertThrows(
            StatusRuntimeException.class,
            () -> ClientCalls.blockingUnaryCall(channel, method, CallOptions.DEFAULT, request))
        .getStatus()
        .getCode();
  }

  private final class Recorder implements ServerInterceptor {
    @Override
    public <Q, A> ServerCall.Listener<Q> interceptCall(
        ServerCall<Q, A> call, Metadata headers, ServerCallHandler<Q, A> next) {
      steps.add("interceptCall");
      return new SimpleForwardingServerCallListener<>(next.startCall(call, headers)) {
        @Override
        public void onMessage(Q message) {
          steps.add("onMessage " + message.getClass().getSimpleName());
          super.onMessage(message);
        }

        @Override
        public void onHalfClose() {
          steps.add("onHalfClose");
          super.onHalfClose();
        }
      };
    }
  }

  private static final class RawBytes implements MethodDescriptor.Marshaller<byte[]> {
    @Override
    public InputStream stream(byte[] value) {
      return new ByteArrayInputStream(value);
    }

    @Override
    public byte[] parse(InputStream stream) {
      throw new UnsupportedOperationException();
    }
  }
}
