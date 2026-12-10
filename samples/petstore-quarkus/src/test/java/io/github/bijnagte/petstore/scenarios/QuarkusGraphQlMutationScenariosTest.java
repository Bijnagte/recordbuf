package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * The mutations that take a generated request record ({@code placeOrder}, {@code advanceOrder}) run
 * here: SmallRye reads each record's public {@code fromJson} creator. The scenarios that send a
 * {@code Pet} as the input (SmallRye cannot take it, because {@code @Key} sits on the same class
 * and the oneof is flat) or a {@code placeOrder} with {@code attributes} (SmallRye cannot bind a
 * {@code Map} field of a record) are disabled by name. {@code deletePet} takes only an id; its pet
 * is created over REST by the target's fixtures.
 */
@QuarkusTest
class QuarkusGraphQlMutationScenariosTest extends GraphQlMutationScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
  }

  @Disabled(QuarkusGaps.PET_INPUT)
  @Test
  @Override
  void createPetReadsTheInputIntoTheRecordTheServiceStores() {}

  @Disabled(QuarkusGaps.PET_INPUT)
  @Test
  @Override
  void updatePetChangesASeededPetAndALaterQuerySeesIt() {}

  @Disabled(QuarkusGaps.MAP_INPUT)
  @Test
  @Override
  void placeOrderTakesPetIdsAndAttributesAndResolvesThePetsEdge() {}

  @Disabled(QuarkusGaps.PET_INPUT)
  @Test
  @Override
  void createPetWithAMalformedIdNamesTheInputPath() {}

  @Disabled(QuarkusGaps.PET_INPUT)
  @Test
  @Override
  void createPetWithTwoKindsSetIsRejectedByOneOf() {}
}
