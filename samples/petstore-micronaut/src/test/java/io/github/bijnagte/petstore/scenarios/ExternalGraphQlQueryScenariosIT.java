package io.github.bijnagte.petstore.scenarios;

/**
 * {@link GraphQlQueryScenarios} against the native executable that {@code nativeScenarioTest}
 * launches.
 */
class ExternalGraphQlQueryScenariosIT extends GraphQlQueryScenarios {

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.external();
  }
}
