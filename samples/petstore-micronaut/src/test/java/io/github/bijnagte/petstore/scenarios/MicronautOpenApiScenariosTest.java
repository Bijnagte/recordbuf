package io.github.bijnagte.petstore.scenarios;

import io.micronaut.grpc.server.GrpcEmbeddedServer;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;

@MicronautTest
class MicronautOpenApiScenariosTest extends OpenApiScenarios {

  @Inject EmbeddedServer http;

  @Inject GrpcEmbeddedServer grpc;

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.of(http, grpc);
  }

  @Override
  protected String openApiPath() {
    return "/openapi.json";
  }

  @Override
  protected String swaggerUiPath() {
    return "/swagger-ui/index.html";
  }
}
