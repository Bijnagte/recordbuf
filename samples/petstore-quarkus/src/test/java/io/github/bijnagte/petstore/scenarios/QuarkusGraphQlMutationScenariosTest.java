package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * Every mutation scenario takes a generated record as its input type (or seeds its data through
 * one), which SmallRye cannot build, so each one is disabled.
 */
@QuarkusTest
class QuarkusGraphQlMutationScenariosTest extends GraphQlMutationScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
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
  void deletePetRemovesThePet() {}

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

  @Disabled(QuarkusGaps.ONEOF)
  @Test
  @Override
  void createPetWithTwoKindsSetIsRejectedByOneOf() {}
}
