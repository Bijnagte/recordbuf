package io.github.bijnagte.petstore;

import io.micronaut.context.annotation.Factory;
import io.micronaut.runtime.Micronaut;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import jakarta.inject.Singleton;
import java.time.Clock;

/** The pet store sample: one set of recordbuf records served over REST, gRPC and GraphQL. */
@Factory
@OpenAPIDefinition(info = @Info(title = "Pet store", version = "0.0.1"))
public class Application {

  /**
   * Starts the application.
   *
   * @param args command line arguments
   */
  public static void main(String[] args) {
    Micronaut.run(Application.class, args);
  }

  @Singleton
  Clock clock() {
    return Clock.systemUTC();
  }
}
