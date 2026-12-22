package io.github.bijnagte.petstore.scenarios;

/**
 * {@link OpenApiScenarios} against the native executable that {@code nativeScenarioTest} launches.
 */
class ExternalOpenApiScenariosIT extends OpenApiScenarios {

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.external();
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
