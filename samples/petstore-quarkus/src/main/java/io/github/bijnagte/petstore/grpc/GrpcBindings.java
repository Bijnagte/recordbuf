package io.github.bijnagte.petstore.grpc;

import io.github.bijnagte.petstore.config.ValidationConfig.GrpcValidator;
import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetService;
import io.grpc.BindableService;
import io.grpc.ServerServiceDefinition;
import io.quarkus.grpc.GrpcService;
import jakarta.validation.Validator;

/**
 * What Quarkus's gRPC server is given to serve. Quarkus serves the beans that carry {@link
 * GrpcService} and implement {@link BindableService}, and it rejects any other bean that is a
 * {@code BindableService}. The services extend recordbuf's generated base classes, whose {@code
 * bindService()} is final, so they are plain objects (not beans) that these bindings create and
 * hand to Quarkus after {@link VertxMarshallers#adapt}.
 */
final class GrpcBindings {

  private GrpcBindings() {}

  /** Binds {@link PetGrpcService}. */
  @GrpcService
  static class Pets implements BindableService {

    private final PetGrpcService service;

    Pets(PetService pets, @GrpcValidator Validator validator) {
      this.service = new PetGrpcService(pets, validator);
    }

    @Override
    public ServerServiceDefinition bindService() {
      return VertxMarshallers.adapt(service.bindService());
    }
  }

  /** Binds {@link OrderGrpcService}. */
  @GrpcService
  static class Orders implements BindableService {

    private final OrderGrpcService service;

    Orders(OrderService orders) {
      this.service = new OrderGrpcService(orders);
    }

    @Override
    public ServerServiceDefinition bindService() {
      return VertxMarshallers.adapt(service.bindService());
    }
  }
}
