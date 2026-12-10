package io.github.bijnagte.petstore.scenarios;

import java.net.URI;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Builds a {@link PetStoreTarget} for an app that is already running, such as a native executable.
 * The address comes from system properties:
 *
 * <ul>
 *   <li>{@code petstore.http.url}: the HTTP base URI
 *   <li>{@code petstore.grpc.host} and {@code petstore.grpc.port}: the gRPC address
 *   <li>{@code petstore.subscriptions}: {@code sse} or {@code graphql-ws}
 * </ul>
 *
 * A missing property fails with a message that names it. The fixtures are not an address, so the
 * binding chooses them: {@code RestFixtures::new} or {@code GraphQlFixtures::new}, each built from
 * the HTTP base URI.
 */
public final class ExternalTarget {

  /** The property holding the HTTP base URI. */
  public static final String HTTP_URL = "petstore.http.url";

  /** The property holding the gRPC host. */
  public static final String GRPC_HOST = "petstore.grpc.host";

  /** The property holding the gRPC port. */
  public static final String GRPC_PORT = "petstore.grpc.port";

  /** The property naming the subscription transport. */
  public static final String SUBSCRIPTIONS = "petstore.subscriptions";

  private ExternalTarget() {}

  /**
   * Reads the target from the JVM's system properties.
   *
   * @param fixtures builds the fixtures from the HTTP base URI
   * @return the target
   * @throws IllegalStateException when a property is missing or a value is not valid
   */
  public static PetStoreTarget fromSystemProperties(Function<URI, PetStoreFixtures> fixtures) {
    return from(System::getProperty, fixtures);
  }

  /**
   * Reads the target from any property source.
   *
   * @param properties returns the value of a property, or {@code null} when it is not set
   * @param fixtures builds the fixtures from the HTTP base URI
   * @return the target
   * @throws IllegalStateException when a property is missing or a value is not valid
   */
  public static PetStoreTarget from(
      UnaryOperator<String> properties, Function<URI, PetStoreFixtures> fixtures) {
    URI httpBase = URI.create(required(properties, HTTP_URL));
    return new PetStoreTarget(
        httpBase,
        required(properties, GRPC_HOST),
        port(required(properties, GRPC_PORT)),
        SubscriptionTransport.named(required(properties, SUBSCRIPTIONS)),
        fixtures.apply(httpBase));
  }

  private static String required(UnaryOperator<String> properties, String name) {
    String value = properties.apply(name);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException("Missing system property " + name);
    }
    return value.trim();
  }

  private static int port(String value) {
    try {
      return Integer.parseInt(value);
    } catch (NumberFormatException e) {
      throw new IllegalStateException(
          "System property " + GRPC_PORT + " is not a port number: " + value, e);
    }
  }
}
