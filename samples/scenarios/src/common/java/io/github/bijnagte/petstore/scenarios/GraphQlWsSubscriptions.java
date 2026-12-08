package io.github.bijnagte.petstore.scenarios;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tools.jackson.databind.JsonNode;

/**
 * GraphQL subscriptions over a WebSocket, speaking the {@code graphql-transport-ws} protocol:
 * {@code connection_init} and {@code connection_ack}, then {@code subscribe}, a {@code next} per
 * result and {@code complete}. The socket is {@code /graphql} on the HTTP base address.
 */
public final class GraphQlWsSubscriptions implements SubscriptionTransport {

  private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(10);

  @Override
  public Subscription open(URI httpBase, String query) {
    URI http = PetStoreTarget.resolve(httpBase, "/graphql");
    URI socket = URI.create(http.toString().replaceFirst("^http", "ws"));
    HttpClient client = HttpClient.newHttpClient();
    Listener listener = new Listener();
    try {
      WebSocket webSocket =
          client
              .newWebSocketBuilder()
              .subprotocols("graphql-transport-ws")
              .buildAsync(socket, listener)
              .get(HANDSHAKE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
      webSocket.sendText("{\"type\":\"connection_init\"}", true);
      listener.acknowledged.get(HANDSHAKE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
      webSocket.sendText(
          ScenarioJson.write(
              Map.of("id", "1", "type", "subscribe", "payload", Map.of("query", query))),
          true);
      return new WsSubscription(client, webSocket, listener);
    } catch (InterruptedException e) {
      client.shutdownNow();
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while opening the WebSocket", e);
    } catch (ExecutionException | TimeoutException e) {
      client.shutdownNow();
      throw new IllegalStateException("Could not open the graphql-transport-ws subscription", e);
    }
  }

  private static final class Listener implements WebSocket.Listener {
    private final StringBuilder partial = new StringBuilder();
    private final CompletableFuture<Void> acknowledged = new CompletableFuture<>();
    private final EventStream events = new EventStream();

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
      partial.append(data);
      if (last) {
        String message = partial.toString();
        partial.setLength(0);
        handle(webSocket, ScenarioJson.tree(message));
      }
      webSocket.request(1);
      return null;
    }

    private void handle(WebSocket webSocket, JsonNode message) {
      switch (message.path("type").asString()) {
        case "connection_ack" -> acknowledged.complete(null);
        case "ping" -> webSocket.sendText("{\"type\":\"pong\"}", true);
        case "next" -> events.add(message.path("payload"));
        case "complete" -> events.complete();
        case "error" -> events.fail(new IllegalStateException("Subscription error: " + message));
        default -> {}
      }
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
      events.fail(new IllegalStateException("WebSocket closed: " + statusCode + " " + reason));
      return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      acknowledged.completeExceptionally(error);
      events.fail(error);
    }
  }

  private record WsSubscription(HttpClient client, WebSocket webSocket, Listener listener)
      implements Subscription {

    @Override
    public JsonNode awaitFirst(Duration timeout) {
      return listener.events.awaitFirst(timeout);
    }

    @Override
    public List<JsonNode> awaitCompletion(Duration timeout) {
      return listener.events.awaitCompletion(timeout);
    }

    @Override
    public void close() {
      webSocket.abort();
      client.shutdownNow();
    }
  }
}
