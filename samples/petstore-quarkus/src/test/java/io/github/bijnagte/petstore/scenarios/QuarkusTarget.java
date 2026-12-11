package io.github.bijnagte.petstore.scenarios;

import java.net.URI;
import java.net.URL;

/** The {@link PetStoreTarget} of the Quarkus app a {@code @QuarkusTest} starts. */
public final class QuarkusTarget {

  private QuarkusTarget() {}

  /**
   * Everything is on the HTTP server's port: Quarkus 4 serves gRPC on it too, and subscriptions go
   * over graphql-ws. SmallRye's {@code createPet} takes the oneof flat, not as the {@code @oneOf}
   * {@code kind} that {@code GraphQlFixtures} sends, so the scenarios create their data over REST.
   *
   * @param http the test server's root URL, as {@code @TestHTTPResource} injects it
   */
  public static PetStoreTarget of(URL http) {
    URI base = URI.create(http.toString());
    return new PetStoreTarget(
        base, "localhost", http.getPort(), new GraphQlWsSubscriptions(), new RestFixtures(base));
  }

  /**
   * The same app, already running: its address comes from the {@code petstore.*} system properties
   * that {@code nativeScenarioTest} sets (the gRPC port is the HTTP one).
   */
  static PetStoreTarget external() {
    return ExternalTarget.fromSystemProperties(RestFixtures::new);
  }
}
