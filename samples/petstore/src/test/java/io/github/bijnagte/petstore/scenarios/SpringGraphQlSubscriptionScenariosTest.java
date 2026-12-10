package io.github.bijnagte.petstore.scenarios;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.grpc.server.lifecycle.GrpcServerLifecycle;

@PetStoreSpringTest
class SpringGraphQlSubscriptionScenariosTest extends GraphQlSubscriptionScenarios {

  @LocalServerPort int port;

  @Autowired GrpcServerLifecycle grpc;

  @Override
  protected PetStoreTarget target() {
    return SpringTarget.of(port, grpc);
  }
}
