package io.github.bijnagte.petstore.graphql;

import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import io.micronaut.configuration.graphql.DefaultGraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.annotation.Primary;
import io.micronaut.context.event.ApplicationEventListener;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.websocket.WebSocketSession;
import io.micronaut.websocket.event.WebSocketSessionClosedEvent;
import jakarta.inject.Singleton;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Stops a graphql-ws subscription when its WebSocket closes. {@code micronaut-graphql} 5.1.0 does
 * not: its handler keeps the subscription running after the client disconnects (or sends {@code
 * complete}) until the next event arrives, so an app that holds a resource per subscription, here
 * the order watcher, leaks it for as long as the source stays quiet.
 *
 * <p>The handler passes the WebSocket's upgrade request to {@link GraphQLInvocation#invoke} and
 * keeps the same request on the session. This bean sits in front of the default invocation, ends
 * the stream of every subscription result when the session of its request closes, and so cancels
 * the app's publisher, which releases the watcher. Queries and mutations are untouched.
 */
@Singleton
@Primary
class CancellingGraphQlInvocation
    implements GraphQLInvocation, ApplicationEventListener<WebSocketSessionClosedEvent> {

  /** The session attribute under which the graphql-ws handler keeps the upgrade request. */
  private static final String HANDLER_REQUEST_ATTRIBUTE = "httpRequest";

  private final DefaultGraphQLInvocation delegate;
  private final Map<HttpRequest<?>, Sinks.One<Boolean>> closed = new ConcurrentHashMap<>();

  CancellingGraphQlInvocation(DefaultGraphQLInvocation delegate) {
    this.delegate = delegate;
  }

  @Override
  @SuppressWarnings("rawtypes")
  public Publisher<ExecutionResult> invoke(
      GraphQLInvocationData invocationData,
      HttpRequest httpRequest,
      MutableHttpResponse<String> httpResponse) {
    return Flux.from(delegate.invoke(invocationData, httpRequest, httpResponse))
        .map(result ->
            result.getData() instanceof Publisher<?> events
                ? until(result, events, httpRequest)
                : result);
  }

  /** The subscription result, with its event stream ending when the request's session closes. */
  private ExecutionResult until(
      ExecutionResult result, Publisher<?> events, HttpRequest<?> request) {
    Sinks.One<Boolean> sessionClosed = closed.computeIfAbsent(request, r -> Sinks.one());
    Publisher<?> bounded = Flux.from(events).takeUntilOther(sessionClosed.asMono());
    return ExecutionResultImpl.newExecutionResult().from(result).data(bounded).build();
  }

  @Override
  public void onApplicationEvent(WebSocketSessionClosedEvent event) {
    WebSocketSession session = event.getSource();
    session
        .get(HANDLER_REQUEST_ATTRIBUTE, HttpRequest.class)
        .ifPresent(request -> {
          Sinks.One<Boolean> sessionClosed = closed.remove(request);
          if (sessionClosed != null) {
            sessionClosed.tryEmitValue(true);
          }
        });
  }
}
