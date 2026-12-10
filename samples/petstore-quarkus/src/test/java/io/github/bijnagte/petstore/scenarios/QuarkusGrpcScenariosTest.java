package io.github.bijnagte.petstore.scenarios;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import java.net.URL;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

@QuarkusTest
class QuarkusGrpcScenariosTest extends GrpcScenarios {

  @TestHTTPResource URL http;

  @Override
  protected PetStoreTarget target() {
    return QuarkusTarget.of(http);
  }

  @Disabled(QuarkusGaps.GRPC_DECODE_STATUS)
  @Test
  @Override
  void unparseableIdOnTheWireFailsTheCall() {}

  @Disabled(QuarkusGaps.GRPC_DECODE_STATUS)
  @Test
  @Override
  void unparseablePetIdInAnOrderFailsTheCall() {}
}
