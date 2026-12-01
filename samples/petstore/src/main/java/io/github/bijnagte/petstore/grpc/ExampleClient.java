package io.github.bijnagte.petstore.grpc;

import io.github.bijnagte.petstore.model.ListPetsRequest;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.netty.NettyChannelBuilder;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lists the pets of a running pet store over gRPC with the blocking stub recordbuf generates. Start
 * the app, then {@code ./gradlew runGrpcClient}. The server also serves gRPC reflection, so generic
 * tools such as grpcurl work too.
 */
public final class ExampleClient {

  private static final Logger LOG = LoggerFactory.getLogger(ExampleClient.class);

  private ExampleClient() {}

  /**
   * Prints every pet.
   *
   * @param args an optional {@code host:port}, default {@code localhost:9090}
   * @throws InterruptedException if interrupted while shutting down
   */
  public static void main(String[] args) throws InterruptedException {
    String target = args.length > 0 ? args[0] : "localhost:9090";
    ManagedChannel channel = NettyChannelBuilder.forTarget(target).usePlaintext().build();
    try {
      for (Pet pet :
          PetServiceGrpc.newBlockingStub(channel)
              .listPets(ListPetsRequest.builder().build())
              .pets()) {
        LOG.info("{}", pet);
      }
    } finally {
      channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }
  }
}
