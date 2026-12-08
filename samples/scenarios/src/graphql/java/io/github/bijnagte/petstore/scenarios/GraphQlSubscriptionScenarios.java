package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The {@code watchOrder} subscription, run over the transport the target names (server-sent events
 * or graphql-ws). A framework without subscriptions can leave this class out.
 */
public abstract class GraphQlSubscriptionScenarios {

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  /**
   * The first update is the order's current status; three {@code advanceOrder} calls then reach the
   * watcher as three more, and the stream ends.
   */
  @Test
  void watchOrderEmitsTheCurrentStatusThenEachChangeAndCompletesWhenDelivered() {
    PetStoreTarget target = target();
    GraphQlClient graphQl = new GraphQlClient(target);
    String order = GraphQlData.newOrder(graphQl, "Watched");

    try (SubscriptionTransport.Subscription subscription =
        target
            .subscriptions()
            .open(
                target.httpBase(),
                "subscription { watchOrder(orderId: \"" + order + "\") { orderId status } }")) {
      JsonNode first = subscription.awaitFirst(Duration.ofSeconds(30));
      assertEquals("ORDER_STATUS_PLACED", first.at("/data/watchOrder/status").asString());
      for (String status :
          List.of("ORDER_STATUS_PACKED", "ORDER_STATUS_SHIPPED", "ORDER_STATUS_DELIVERED")) {
        GraphQlData.advanceOrder(graphQl, order, status).assertNoErrors();
      }

      List<JsonNode> updates = subscription.awaitCompletion(Duration.ofSeconds(30));

      assertEquals(
          List.of(
              "ORDER_STATUS_PLACED",
              "ORDER_STATUS_PACKED",
              "ORDER_STATUS_SHIPPED",
              "ORDER_STATUS_DELIVERED"),
          updates.stream().map(u -> u.at("/data/watchOrder/status").asString()).toList());
      assertEquals(order, updates.get(0).at("/data/watchOrder/orderId").asString());
    }
  }
}
