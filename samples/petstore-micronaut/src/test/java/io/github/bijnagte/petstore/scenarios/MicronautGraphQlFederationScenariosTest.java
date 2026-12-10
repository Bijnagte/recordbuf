package io.github.bijnagte.petstore.scenarios;

import io.micronaut.grpc.server.GrpcEmbeddedServer;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;

@MicronautTest
class MicronautGraphQlFederationScenariosTest extends GraphQlFederationScenarios {

  @Inject EmbeddedServer http;

  @Inject GrpcEmbeddedServer grpc;

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.of(http, grpc);
  }
}
