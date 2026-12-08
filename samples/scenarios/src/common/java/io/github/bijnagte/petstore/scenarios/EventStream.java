package io.github.bijnagte.petstore.scenarios;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tools.jackson.databind.JsonNode;

/**
 * The GraphQL responses a subscription has received so far, with a way to wait for the first one
 * and for the end of the stream. Both transports fill one and hand it to their {@link
 * SubscriptionTransport.Subscription}.
 */
final class EventStream {

  private final List<JsonNode> received = new CopyOnWriteArrayList<>();
  private final CompletableFuture<JsonNode> first = new CompletableFuture<>();
  private final CompletableFuture<Void> completed = new CompletableFuture<>();

  /** Records one GraphQL response. */
  void add(JsonNode response) {
    received.add(response);
    first.complete(response);
  }

  /** Marks the stream as ended by the server. */
  void complete() {
    completed.complete(null);
  }

  /** Marks the stream as broken, which fails every waiter that is not already served. */
  void fail(Throwable error) {
    first.completeExceptionally(error);
    completed.completeExceptionally(error);
  }

  JsonNode awaitFirst(Duration timeout) {
    return await(first, timeout, "The subscription sent no update");
  }

  List<JsonNode> awaitCompletion(Duration timeout) {
    await(completed, timeout, "The subscription did not complete");
    return List.copyOf(received);
  }

  private static <T> T await(CompletableFuture<T> future, Duration timeout, String failure) {
    try {
      return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting for the stream", e);
    } catch (ExecutionException | TimeoutException e) {
      throw new IllegalStateException(failure, e);
    }
  }
}
