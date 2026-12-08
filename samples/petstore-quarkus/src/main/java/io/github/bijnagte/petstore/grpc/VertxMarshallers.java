package io.github.bijnagte.petstore.grpc;

import io.grpc.MethodDescriptor;
import io.grpc.MethodDescriptor.Marshaller;
import io.grpc.MethodDescriptor.PrototypeMarshaller;
import io.grpc.ServerMethodDefinition;
import io.grpc.ServerServiceDefinition;
import io.grpc.ServiceDescriptor;
import java.io.InputStream;

/**
 * Makes recordbuf's gRPC marshallers acceptable to Quarkus's gRPC server.
 *
 * <p>Quarkus 4 serves gRPC with Vert.x's gRPC server, not grpc-java's. Vert.x's bridge casts every
 * marshaller to {@link PrototypeMarshaller} and reads a protobuf-java message prototype from it,
 * which it needs only to decode gRPC JSON. recordbuf's marshallers are plain {@link Marshaller}s
 * over records, which are not protobuf-java messages, so the server would not start ({@code
 * ClassCastException}). This wraps each marshaller in one that answers {@code null} for the
 * prototype: the binary wire format, the only one these services speak, never reads it.
 */
final class VertxMarshallers {

  private VertxMarshallers() {}

  /**
   * Rebuilds a service definition with every marshaller wrapped.
   *
   * @param definition the definition recordbuf's generated {@code bindService()} returns
   * @return the same service, methods and handlers, with marshallers Vert.x accepts
   */
  static ServerServiceDefinition adapt(ServerServiceDefinition definition) {
    ServiceDescriptor.Builder descriptor =
        ServiceDescriptor.newBuilder(definition.getServiceDescriptor().getName())
            .setSchemaDescriptor(definition.getServiceDescriptor().getSchemaDescriptor());
    for (MethodDescriptor<?, ?> method : definition.getServiceDescriptor().getMethods()) {
      descriptor.addMethod(wrap(method));
    }
    ServiceDescriptor wrapped = descriptor.build();
    ServerServiceDefinition.Builder adapted = ServerServiceDefinition.builder(wrapped);
    // The builder insists on the descriptor's own method instances, so look them up in it.
    for (MethodDescriptor<?, ?> method : wrapped.getMethods()) {
      adapted = add(adapted, method, definition);
    }
    return adapted.build();
  }

  private static <ReqT, RespT> ServerServiceDefinition.Builder add(
      ServerServiceDefinition.Builder builder,
      MethodDescriptor<ReqT, RespT> method,
      ServerServiceDefinition original) {
    @SuppressWarnings("unchecked")
    ServerMethodDefinition<ReqT, RespT> definition =
        (ServerMethodDefinition<ReqT, RespT>) original.getMethod(method.getFullMethodName());
    return builder.addMethod(method, definition.getServerCallHandler());
  }

  private static <ReqT, RespT> MethodDescriptor<ReqT, RespT> wrap(
      MethodDescriptor<ReqT, RespT> method) {
    return method.toBuilder(
            new Prototyped<>(method.getRequestMarshaller()),
            new Prototyped<>(method.getResponseMarshaller()))
        .build();
  }

  private record Prototyped<T>(Marshaller<T> delegate) implements PrototypeMarshaller<T> {

    @Override
    public InputStream stream(T value) {
      return delegate.stream(value);
    }

    @Override
    public T parse(InputStream stream) {
      return delegate.parse(stream);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Class<T> getMessageClass() {
      return (Class<T>) Object.class;
    }

    @Override
    public T getMessagePrototype() {
      return null;
    }
  }
}
