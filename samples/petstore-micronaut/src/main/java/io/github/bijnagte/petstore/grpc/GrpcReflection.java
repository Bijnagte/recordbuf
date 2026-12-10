package io.github.bijnagte.petstore.grpc;

import io.grpc.BindableService;
import io.grpc.protobuf.services.ProtoReflectionServiceV1;
import io.micronaut.context.annotation.Factory;
import jakarta.inject.Singleton;

/**
 * Serves gRPC server reflection. Micronaut binds every {@link BindableService} bean to the server,
 * so this one bean is all it takes. The service reads the descriptors the generated stubs embed,
 * which lets grpcurl list and call the pet store's services without the {@code .proto}.
 */
@Factory
class GrpcReflection {

  @Singleton
  BindableService reflection() {
    return ProtoReflectionServiceV1.newInstance();
  }
}
