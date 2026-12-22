package io.github.bijnagte.petstore.scenarios;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.grpc.server.lifecycle.GrpcServerLifecycle;

@PetStoreSpringTest
class SpringOpenApiScenariosTest extends OpenApiScenarios {

  @LocalServerPort int port;

  @Autowired GrpcServerLifecycle grpc;

  @Override
  protected PetStoreTarget target() {
    return SpringTarget.of(port, grpc);
  }

  @Override
  protected String openApiPath() {
    return "/v3/api-docs";
  }

  @Override
  protected String swaggerUiPath() {
    return "/swagger-ui/index.html";
  }
}
