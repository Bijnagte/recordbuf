package io.github.bijnagte.petstore.scenarios;

import java.net.URI;

/**
 * Where a running pet store can be reached. A scenario class talks to the app only through this:
 * the HTTP base address (REST and GraphQL), the gRPC address, and the transport the app serves
 * GraphQL subscriptions on, plus the {@link PetStoreFixtures} that create the data a scenario needs
 * before its subject runs.
 *
 * @param httpBase the base URI of the HTTP server, for example {@code http://localhost:8080}
 * @param grpcHost the host of the gRPC server
 * @param grpcPort the port of the gRPC server
 * @param subscriptions how the app serves GraphQL subscriptions
 * @param fixtures how scenarios create their data on this app
 */
public record PetStoreTarget(
    URI httpBase,
    String grpcHost,
    int grpcPort,
    SubscriptionTransport subscriptions,
    PetStoreFixtures fixtures) {

  /**
   * Resolves a path against the HTTP base.
   *
   * @param path an absolute path such as {@code /pets}
   * @return the full URI
   */
  public URI http(String path) {
    return resolve(httpBase, path);
  }

  /**
   * Resolves a path against an HTTP base URI.
   *
   * @param base the base URI, with or without a trailing slash
   * @param path an absolute path such as {@code /graphql}
   * @return the full URI
   */
  public static URI resolve(URI base, String path) {
    String text = base.toString();
    return URI.create((text.endsWith("/") ? text.substring(0, text.length() - 1) : text) + path);
  }
}
