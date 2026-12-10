package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;

@QuarkusTest
class QuarkusEventScenariosTest extends EventScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
  }
}
