package io.github.bijnagte.petstore.scenarios;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * {@link EventScenarios} against the native executable that {@code nativeScenarioTest} launches.
 */
class ExternalEventScenariosIT extends EventScenarios {

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.external();
  }

  /** The scenario sends the rejected order as a GraphQL {@code placeOrder} mutation. */
  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void orderRejectedOverGraphQlIsNotLogged() {}
}
