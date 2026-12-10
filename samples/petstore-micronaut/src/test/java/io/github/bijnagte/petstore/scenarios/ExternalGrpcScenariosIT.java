package io.github.bijnagte.petstore.scenarios;

/** {@link GrpcScenarios} against the native executable that {@code nativeScenarioTest} launches. */
class ExternalGrpcScenariosIT extends GrpcScenarios {

  @Override
  protected PetStoreTarget target() {
    return MicronautTarget.external();
  }
}
