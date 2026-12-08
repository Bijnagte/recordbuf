package io.github.bijnagte.petstore.scenarios;

import org.springframework.boot.test.web.server.LocalServerPort;

@PetStoreDgsTest
class DgsGraphQlSubscriptionScenariosTest extends GraphQlSubscriptionScenarios {

  @LocalServerPort int port;

  @Override
  protected PetStoreTarget target() {
    return DgsTarget.of(port);
  }
}
