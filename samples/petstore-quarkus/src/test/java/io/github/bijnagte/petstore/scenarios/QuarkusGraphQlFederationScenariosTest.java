package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

@QuarkusTest
class QuarkusGraphQlFederationScenariosTest extends GraphQlFederationScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
  }

  @Disabled(QuarkusGaps.FEDERATION)
  @Test
  @Override
  void entityLookupsAndSubgraphSchemaAreServed() {}
}
