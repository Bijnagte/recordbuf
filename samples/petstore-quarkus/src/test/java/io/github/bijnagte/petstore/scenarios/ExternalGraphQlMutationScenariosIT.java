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

  @Disabled(QuarkusGaps.MAP_INPUT)
  @Test
  @Override
  void placeOrderTakesPetIdsAndAttributesAndResolvesThePetsEdge() {}

  @Disabled(QuarkusGaps.ONEOF_INPUT)
  @Test
  @Override
  void createPetReadsTheInputIntoTheRecordTheServiceStores() {}

  @Disabled(QuarkusGaps.ONEOF_INPUT)
  @Test
  @Override
  void updatePetChangesASeededPetAndALaterQuerySeesIt() {}

  @Disabled(QuarkusGaps.ONEOF_INPUT)
  @Test
  @Override
  void updatePetWithAMalformedIdNamesTheInputPath() {}

  @Disabled(QuarkusGaps.ONEOF_INPUT)
  @Test
  @Override
  void createPetWithTwoKindsSetIsRejectedByOneOf() {}
}
