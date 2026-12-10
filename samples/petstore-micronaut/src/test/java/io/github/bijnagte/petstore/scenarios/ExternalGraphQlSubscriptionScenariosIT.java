package io.github.bijnagte.petstore.scenarios;

/**
 * {@link GraphQlSubscriptionScenarios} against the native executable that {@code
 * nativeScenarioTest} launches.
 */
class ExternalGraphQlSubscriptionScenariosIT extends GraphQlSubscriptionScenarios {

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.external();
  }
}
