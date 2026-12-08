package io.github.bijnagte.petstore.scenarios;

import io.micronaut.grpc.server.GrpcEmbeddedServer;
import io.micronaut.runtime.server.EmbeddedServer;

/** The {@link PetStoreTarget} of the Micronaut app a {@code @MicronautTest} starts. */
final class MicronautTarget {

  private MicronautTarget() {}

  /** REST and GraphQL on the HTTP server's port, gRPC on its own, subscriptions over graphql-ws. */
  static PetStoreTarget of(EmbeddedServer http, GrpcEmbeddedServer grpc) {
    return new PetStoreTarget(
        http.getURI(), "localhost", grpc.getPort(), new GraphQlWsSubscriptions());
  }
}
