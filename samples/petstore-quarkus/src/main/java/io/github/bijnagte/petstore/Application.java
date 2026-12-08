package io.github.bijnagte.petstore;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Clock;

/**
 * The pet store sample: one set of recordbuf records served over REST, gRPC and GraphQL. Quarkus
 * has no main class to write; this class only produces the shared {@link Clock} bean.
 */
public class Application {

  @Produces
  @Singleton
  Clock clock() {
    return Clock.systemUTC();
  }
}
