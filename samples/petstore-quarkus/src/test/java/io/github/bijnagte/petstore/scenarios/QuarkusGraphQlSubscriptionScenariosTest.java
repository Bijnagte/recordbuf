package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * The scenario seeds its order through the GraphQL mutations, which SmallRye cannot build. The same
 * subscription is run in {@code graphql/QuarkusGraphQlTest}, seeded over REST.
 */
@QuarkusTest
class QuarkusGraphQlSubscriptionScenariosTest extends GraphQlSubscriptionScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
  }

  @Disabled(QuarkusGaps.INPUT_TYPES)
  @Test
  @Override
  void watchOrderEmitsTheCurrentStatusThenEachChangeAndCompletesWhenDelivered() {}
}
