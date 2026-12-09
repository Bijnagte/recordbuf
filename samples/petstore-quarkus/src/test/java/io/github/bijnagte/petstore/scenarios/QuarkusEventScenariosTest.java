package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

@QuarkusTest
class QuarkusEventScenariosTest extends EventScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
  }

  /** The scenario sends the rejected order as a GraphQL {@code placeOrder} mutation. */
  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void orderRejectedOverGraphQlIsNotLogged() {}
}
