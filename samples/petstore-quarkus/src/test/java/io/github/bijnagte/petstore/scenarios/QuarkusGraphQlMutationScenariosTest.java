package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * The mutations take generated records as input types: SmallRye reads each record's public {@code
 * fromJson} creator, so {@code createPet} takes a {@code PetDataInput}, {@code updatePet} the flat
 * {@code UpdatePetRequestInput} and {@code placeOrder} a {@code PlaceOrderRequestInput} whose pet
 * ids are {@code PetIdInput}s. The scenarios that send {@code kind} as a {@code @oneOf} object
 * (SmallRye derives the oneof flat, as a discriminator and one field per member) or a {@code
 * placeOrder} with {@code attributes} (SmallRye cannot bind a {@code Map} field of a record) are
 * disabled by name. The data the others need is created over REST by the target's fixtures.
 */
@QuarkusTest
class QuarkusGraphQlMutationScenariosTest extends GraphQlMutationScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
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
