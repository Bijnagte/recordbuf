package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;

@QuarkusTest
class QuarkusOpenApiScenariosTest extends OpenApiScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
  }

  @Override
  protected String openApiPath() {
    return "/q/openapi?format=json";
  }

  @Override
  protected String swaggerUiPath() {
    return "/q/swagger-ui/";
  }
}
