package io.github.bijnagte.petstore.scenarios;

/** {@link RestScenarios} against the native executable that {@code nativeScenarioTest} launches. */
class ExternalRestScenariosIT extends RestScenarios {

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.external();
  }
}
