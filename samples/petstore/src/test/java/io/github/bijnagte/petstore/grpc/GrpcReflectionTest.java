package io.github.bijnagte.petstore.grpc;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.grpc.ManagedChannel;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.reflection.v1.ServerReflectionGrpc;
import io.grpc.reflection.v1.ServerReflectionRequest;
import io.grpc.reflection.v1.ServerReflectionResponse;
import io.grpc.reflection.v1.ServiceResponse;
import io.grpc.stub.StreamObserver;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * gRPC server reflection, which Spring serves because grpc-services is on the classpath, lists the
 * pet store's services from the descriptors the generated stubs embed. This is what grpcurl uses.
 */
@SpringBootTest(
    properties = {
      "spring.grpc.server.port=0",
      "spring.grpc.server.inprocess.name=petstore-reflect"
    })
class GrpcReflectionTest {

  @Test
  void reflectionListsThePetStoreServices() throws Exception {
    ManagedChannel channel = InProcessChannelBuilder.forName("petstore-reflect").build();
    try {
      CompletableFuture<List<String>> services = new CompletableFuture<>();
      StreamObserver<ServerReflectionRequest> call =
          ServerReflectionGrpc.newStub(channel)
              .serverReflectionInfo(
                  new StreamObserver<>() {
                    @Override
                    public void onNext(ServerReflectionResponse value) {
                      services.complete(
                          value.getListServicesResponse().getServiceList().stream()
                              .map(ServiceResponse::getName)
                              .toList());
                    }

                    @Override
                    public void onError(Throwable t) {
                      services.completeExceptionally(t);
                    }

                    @Override
                    public void onCompleted() {}
                  });
      call.onNext(ServerReflectionRequest.newBuilder().setListServices("").build());
      call.onCompleted();
      List<String> names = services.get(5, TimeUnit.SECONDS);
      assertTrue(names.contains("petstore.v1.PetService"), names.toString());
      assertTrue(names.contains("petstore.v1.OrderService"), names.toString());
    } finally {
      channel.shutdownNow();
    }
  }
}
