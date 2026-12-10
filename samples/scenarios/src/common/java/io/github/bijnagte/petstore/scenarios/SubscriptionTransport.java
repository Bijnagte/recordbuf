package io.github.bijnagte.petstore.scenarios;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * A way to run a GraphQL subscription against the app. The suite ships two clients built on the JDK
 * only: {@link SseSubscriptions} (server-sent events over {@code POST /graphql}) and {@link
 * GraphQlWsSubscriptions} (the {@code graphql-transport-ws} protocol over a WebSocket). Which one
 * applies is part of the {@link PetStoreTarget}.
 */
public interface SubscriptionTransport {

  /** The {@link ExternalTarget#SUBSCRIPTIONS} value for {@link SseSubscriptions}. */
  String SSE = "sse";

  /** The {@link ExternalTarget#SUBSCRIPTIONS} value for {@link GraphQlWsSubscriptions}. */
  String GRAPHQL_WS = "graphql-ws";

  /**
   * Looks a transport up by the name used in {@link ExternalTarget#SUBSCRIPTIONS}.
   *
   * @param name {@code sse} or {@code graphql-ws}
   * @return the transport
   * @throws IllegalStateException when the name is neither
   */
  static SubscriptionTransport named(String name) {
    return switch (name) {
      case SSE -> new SseSubscriptions();
      case GRAPHQL_WS -> new GraphQlWsSubscriptions();
      default ->
          throw new IllegalStateException(
              "System property "
                  + ExternalTarget.SUBSCRIPTIONS
                  + " must be '"
                  + SSE
                  + "' or '"
                  + GRAPHQL_WS
                  + "', not '"
                  + name
                  + "'");
    };
  }

  /**
   * Starts a subscription. It returns once the request is on its way. A server may not have
   * registered the watcher yet, so wait for the first update with {@link Subscription#awaitFirst}
   * before changing anything: {@code watchOrder} sends the order's current status once the watcher
   * is registered.
   *
   * @param httpBase the app's HTTP base URI
   * @param query the subscription document
   * @return the running subscription
   */
  Subscription open(URI httpBase, String query);

  /** A running subscription; closing it drops the connection. */
  interface Subscription extends AutoCloseable {

    /**
     * Waits for the first update.
     *
     * @param timeout how long to wait
     * @return the GraphQL response of the first event: {@code {"data": ...}}
     */
    JsonNode awaitFirst(Duration timeout);

    /**
     * Waits for the server to complete the stream.
     *
     * @param timeout how long to wait
     * @return the GraphQL response of each event from the first on, in order: {@code {"data": ...}}
     */
    List<JsonNode> awaitCompletion(Duration timeout);

    @Override
    void close();
  }
}
