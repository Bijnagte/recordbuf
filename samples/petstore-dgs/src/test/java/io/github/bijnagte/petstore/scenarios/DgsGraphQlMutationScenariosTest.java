package io.github.bijnagte.petstore.scenarios;

import org.springframework.boot.test.web.server.LocalServerPort;

@PetStoreDgsTest
class DgsGraphQlMutationScenariosTest extends GraphQlMutationScenarios {

  @LocalServerPort int port;

  @Override
  protected PetStoreTarget target() {
    return DgsTarget.of(port);
  }
}
