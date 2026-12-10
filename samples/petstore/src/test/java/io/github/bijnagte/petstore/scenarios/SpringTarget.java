package io.github.bijnagte.petstore.scenarios;

import java.net.URI;
import org.springframework.grpc.server.lifecycle.GrpcServerLifecycle;

/** The {@link PetStoreTarget} of the Spring app started by {@link PetStoreSpringTest}. */
final class SpringTarget {

  private SpringTarget() {}

  /**
   * REST and GraphQL on {@code httpPort}, gRPC on the bound port, subscriptions as SSE, data
   * created through the GraphQL mutations.
   */
  static PetStoreTarget of(int httpPort, GrpcServerLifecycle grpc) {
    URI http = URI.create("http://localhost:" + httpPort);
    return new PetStoreTarget(
        http, "localhost", grpc.getPort(), new SseSubscriptions(), new GraphQlFixtures(http));
  }
}
