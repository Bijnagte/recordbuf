package io.github.bijnagte.petstore.scenarios;

import java.net.URI;
import java.net.URL;

/** The {@link PetStoreTarget} of the Quarkus app a {@code @QuarkusTest} starts. */
public final class QuarkusTarget {

  private QuarkusTarget() {}

  /**
   * Everything is on the HTTP server's port: Quarkus 4 serves gRPC on it too, and subscriptions go
   * over graphql-ws.
   *
   * @param http the test server's root URL, as {@code @TestHTTPResource} injects it
   */
  public static PetStoreTarget of(URL http) {
    return new PetStoreTarget(
        URI.create(http.toString()), "localhost", http.getPort(), new GraphQlWsSubscriptions());
  }
}
