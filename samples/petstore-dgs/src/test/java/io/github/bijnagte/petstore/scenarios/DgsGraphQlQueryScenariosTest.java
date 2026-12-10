package io.github.bijnagte.petstore.scenarios;

import org.springframework.boot.test.web.server.LocalServerPort;

@PetStoreDgsTest
class DgsGraphQlQueryScenariosTest extends GraphQlQueryScenarios {

  @LocalServerPort int port;

  @Override
  protected PetStoreTarget target() {
    return DgsTarget.of(port);
  }
}
