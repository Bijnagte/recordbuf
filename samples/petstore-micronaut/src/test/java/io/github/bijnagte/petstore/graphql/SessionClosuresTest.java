package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

class SessionClosuresTest {

  private final SessionClosures closures = new SessionClosures();

  @Test
  void aStreamBoundBeforeTheCloseEndsWhenTheSessionCloses() {
    Object session = new Object();
    Sinks.Many<String> source = Sinks.many().multicast().onBackpressureBuffer();
    AtomicBoolean cancelled = new AtomicBoolean();
    List<String> seen = new ArrayList<>();
    AtomicBoolean completed = new AtomicBoolean();
    closures
        .until(session, source.asFlux().doOnCancel(() -> cancelled.set(true)))
        .subscribe(seen::add, e -> {}, () -> completed.set(true));
    source.tryEmitNext("first");

    closures.closed(session);

    assertEquals(List.of("first"), seen);
    assertTrue(completed.get());
    assertTrue(cancelled.get(), "the source is cancelled, which is what releases the watcher");
    assertEquals(0, closures.tracked());
  }

  /** The leak: the close event arrives before the subscription result is bound to the session. */
  @Test
  void aStreamBoundAfterTheCloseEndsAtOnceAndIsNeverSubscribed() {
    Object session = new Object();
    AtomicBoolean subscribed = new AtomicBoolean();
    AtomicBoolean completed = new AtomicBoolean();

    closures.closed(session);
    closures
        .until(session, Flux.never().doOnSubscribe(s -> subscribed.set(true)))
        .subscribe(x -> {}, e -> {}, () -> completed.set(true));

    assertTrue(completed.get());
    assertFalse(subscribed.get(), "the app's publisher, which holds the watcher, never starts");
    assertEquals(0, closures.tracked(), "the entry is removed once a stream consumed it");
  }

  @Test
  void otherSessionsAreNotAffected() {
    Object open = new Object();
    AtomicBoolean completed = new AtomicBoolean();
    closures.until(open, Flux.never()).subscribe(x -> {}, e -> {}, () -> completed.set(true));

    closures.closed(new Object());

    assertFalse(completed.get());
  }

  @Test
  void closedSessionsThatNeverBindAStreamAreBounded() {
    for (int i = 0; i < SessionClosures.MAX_UNCLAIMED * 3; i++) {
      closures.closed(new Object());
    }

    assertEquals(SessionClosures.MAX_UNCLAIMED, closures.tracked());
  }
}
