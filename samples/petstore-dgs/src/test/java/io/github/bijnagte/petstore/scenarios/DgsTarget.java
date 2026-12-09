package io.github.bijnagte.petstore.scenarios;

import java.net.URI;

/** The {@link PetStoreTarget} of the DGS app started by {@link PetStoreDgsTest}. */
final class DgsTarget {

  private DgsTarget() {}

  /**
   * GraphQL on {@code httpPort}, subscriptions as server-sent events: DGS runs on Spring for
   * GraphQL, which answers a subscription on {@code /graphql} when the request accepts {@code
   * text/event-stream}. The app serves no gRPC, so the target's gRPC address is a placeholder that
   * the GraphQL scenarios never read.
   */
  static PetStoreTarget of(int httpPort) {
    URI http = URI.create("http://localhost:" + httpPort);
    return new PetStoreTarget(
        http, "localhost", 0, new SseSubscriptions(), new GraphQlFixtures(http));
  }
}
