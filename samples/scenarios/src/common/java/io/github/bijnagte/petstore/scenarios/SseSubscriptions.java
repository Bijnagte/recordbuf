package io.github.bijnagte.petstore.scenarios;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * GraphQL subscriptions as server-sent events: {@code POST /graphql} with {@code Accept:
 * text/event-stream}. Each {@code next} event carries one GraphQL response; the server ends the
 * response with a {@code complete} event.
 */
public final class SseSubscriptions implements SubscriptionTransport {

  @Override
  public Subscription open(URI httpBase, String query) {
    HttpClient client = HttpClient.newHttpClient();
    HttpRequest request =
        HttpRequest.newBuilder(PetStoreTarget.resolve(httpBase, "/graphql"))
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .POST(HttpRequest.BodyPublishers.ofString(ScenarioJson.write(Map.of("query", query))))
            .build();
    EventStream events = new EventStream();
    client
        .sendAsync(request, HttpResponse.BodyHandlers.ofLines())
        .thenAcceptAsync(response -> readEvents(response, events))
        .exceptionally(error -> {
          events.fail(error);
          return null;
        });
    return new SseSubscription(client, events);
  }

  private static void readEvents(
      HttpResponse<java.util.stream.Stream<String>> response, EventStream events) {
    String contentType = response.headers().firstValue("Content-Type").orElse("");
    if (response.statusCode() != 200 || !contentType.startsWith("text/event-stream")) {
      throw new IllegalStateException(
          "Expected a 200 text/event-stream response but got "
              + response.statusCode()
              + " "
              + contentType);
    }
    String event = "message";
    for (String line : (Iterable<String>) response.body()::iterator) {
      if (line.startsWith("event:")) {
        event = line.substring("event:".length()).trim();
      } else if (line.startsWith("data:")) {
        if (!"complete".equals(event)) {
          events.add(ScenarioJson.tree(line.substring("data:".length()).trim()));
        }
      } else if (line.isEmpty()) {
        event = "message";
      }
    }
    events.complete();
  }

  private record SseSubscription(HttpClient client, EventStream events) implements Subscription {

    @Override
    public JsonNode awaitFirst(Duration timeout) {
      return events.awaitFirst(timeout);
    }

    @Override
    public List<JsonNode> awaitCompletion(Duration timeout) {
      return events.awaitCompletion(timeout);
    }

    @Override
    public void close() {
      client.shutdownNow();
    }
  }
}
