package io.github.bijnagte.petstore.scenarios;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/** {@link GrpcScenarios} against the native executable that {@code nativeScenarioTest} launches. */
class ExternalGrpcScenariosIT extends GrpcScenarios {

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.external();
  }

  @Disabled(QuarkusGaps.GRPC_DECODE_STATUS)
  @Test
  @Override
  void unparseableIdOnTheWireFailsTheCall() {}

  @Disabled(QuarkusGaps.GRPC_DECODE_STATUS)
  @Test
  @Override
  void unparseablePetIdInAnOrderFailsTheCall() {}
}
