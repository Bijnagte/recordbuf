package io.github.bijnagte.petstore.scenarios;

/**
 * {@link GraphQlMutationScenarios} against the native executable that {@code nativeScenarioTest}
 * launches.
 */
class ExternalGraphQlMutationScenariosIT extends GraphQlMutationScenarios {

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.external();
  }
}
