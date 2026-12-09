package io.github.bijnagte.petstore.scenarios;

/**
 * {@link GraphQlFederationScenarios} against the native executable that {@code nativeScenarioTest}
 * launches.
 */
class ExternalGraphQlFederationScenariosIT extends GraphQlFederationScenarios {

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.external();
  }
}
