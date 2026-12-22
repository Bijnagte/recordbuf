package io.github.bijnagte.petstore.scenarios;

/**
 * {@link OpenApiScenarios} against the native executable that {@code nativeScenarioTest} launches.
 */
class ExternalOpenApiScenariosIT extends OpenApiScenarios {

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.external();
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
