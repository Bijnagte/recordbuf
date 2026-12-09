package io.github.bijnagte.petstore.scenarios;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * {@link GraphQlMutationScenarios} against the native executable that {@code nativeScenarioTest}
 * launches.
 */
class ExternalGraphQlMutationScenariosIT extends GraphQlMutationScenarios {

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.external();
  }

  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void createPetReadsTheInputIntoTheRecordTheServiceStores() {}

  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void updatePetChangesASeededPetAndALaterQuerySeesIt() {}

  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void placeOrderTakesPetIdsAndAttributesAndResolvesThePetsEdge() {}

  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void advanceOrderMutationReturnsTheNewStatus() {}

  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void placeOrderWithNoPetIdsFailsTheNotEmptyConstraint() {}

  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void createPetWithAMalformedIdNamesTheInputPath() {}

  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void createPetWithTwoKindsSetIsRejectedByOneOf() {}
}
