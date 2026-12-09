package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExternalTargetTest {

  private static final Map<String, String> ALL =
      Map.of(
          "petstore.http.url", "http://localhost:8080",
          "petstore.grpc.host", "localhost",
          "petstore.grpc.port", "9090",
          "petstore.subscriptions", "graphql-ws");

  @Test
  void readsTheAddressFromTheProperties() {
    PetStoreTarget target = ExternalTarget.from(ALL::get, GraphQlFixtures::new);

    assertEquals(URI.create("http://localhost:8080"), target.httpBase());
    assertEquals("localhost", target.grpcHost());
    assertEquals(9090, target.grpcPort());
    assertInstanceOf(GraphQlWsSubscriptions.class, target.subscriptions());
    assertInstanceOf(GraphQlFixtures.class, target.fixtures());
    assertEquals(URI.create("http://localhost:8080/pets"), target.http("/pets"));
  }

  @Test
  void aMissingPropertyIsNamedInTheFailure() {
    for (String missing : ALL.keySet()) {
      Map<String, String> properties = new HashMap<>(ALL);
      properties.remove(missing);

      IllegalStateException e =
          assertThrows(
              IllegalStateException.class,
              () -> ExternalTarget.from(properties::get, GraphQlFixtures::new));

      assertTrue(e.getMessage().contains(missing), e.getMessage());
    }
  }

  @Test
  void anUnknownSubscriptionTransportIsNamedInTheFailure() {
    Map<String, String> properties = new HashMap<>(ALL);
    properties.put("petstore.subscriptions", "polling");

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> ExternalTarget.from(properties::get, GraphQlFixtures::new));

    assertTrue(e.getMessage().contains("petstore.subscriptions"), e.getMessage());
  }
}
