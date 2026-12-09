package io.github.bijnagte.petstore.graphql;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Ends event streams when the session they belong to closes, whichever happens first: the stream
 * being bound to the session, or the session closing.
 *
 * <p>A stream bound before the close is ended by it. A session that closes before any stream is
 * bound is remembered, so a stream bound to it afterwards ends at once and is never subscribed to;
 * that entry is removed as soon as a stream consumes it. Sessions that close without ever binding a
 * stream cannot be told from ones that are about to, so those entries are kept in a bounded table
 * that drops the oldest.
 */
final class SessionClosures {

  /** How many closed sessions with no bound stream are remembered at most. */
  static final int MAX_UNCLAIMED = 1024;

  private final Object lock = new Object();
  private final Map<Object, Sinks.One<Boolean>> open = new ConcurrentHashMap<>();
  private final Map<Object, Boolean> closedUnclaimed =
      new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Object, Boolean> eldest) {
          return size() > MAX_UNCLAIMED;
        }
      };

  /**
   * Binds a stream to a session.
   *
   * @param session the session the stream belongs to, compared by identity
   * @param events the stream
   * @param <T> the stream's element type
   * @return the stream, ending when the session closes; empty and never subscribed to when it has
   *     already closed
   */
  <T> Flux<T> until(Object session, Publisher<T> events) {
    Sinks.One<Boolean> sessionClosed;
    synchronized (lock) {
      if (closedUnclaimed.remove(session) != null) {
        return Flux.empty();
      }
      sessionClosed = open.computeIfAbsent(session, s -> Sinks.one());
    }
    return Flux.from(events).takeUntilOther(sessionClosed.asMono());
  }

  /**
   * Records that a session closed.
   *
   * @param session the session, compared by identity
   */
  void closed(Object session) {
    Sinks.One<Boolean> sessionClosed;
    synchronized (lock) {
      sessionClosed = open.remove(session);
      if (sessionClosed == null) {
        closedUnclaimed.put(session, Boolean.TRUE);
        return;
      }
    }
    sessionClosed.tryEmitValue(true);
  }

  /**
   * Counts the sessions this holds on to.
   *
   * @return the sessions with a bound stream plus the closed ones no stream has claimed
   */
  int tracked() {
    synchronized (lock) {
      return open.size() + closedUnclaimed.size();
    }
  }
}
