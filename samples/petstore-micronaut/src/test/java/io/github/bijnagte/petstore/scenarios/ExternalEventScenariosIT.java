package io.github.bijnagte.petstore.scenarios;

/**
 * {@link EventScenarios} against the native executable that {@code nativeScenarioTest} launches.
 */
class ExternalEventScenariosIT extends EventScenarios {

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.external();
  }
}
