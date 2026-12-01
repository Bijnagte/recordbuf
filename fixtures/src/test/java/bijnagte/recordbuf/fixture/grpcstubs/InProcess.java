package bijnagte.recordbuf.fixture.grpcstubs;

import io.grpc.BindableService;
import io.grpc.ClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.ServerServiceDefinition;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import java.io.IOException;
import java.util.List;

/** An in-process server and a channel to it, closed together. */
final class InProcess implements AutoCloseable {

  final Server server;
  final ManagedChannel channel;

  private InProcess(Server server, ManagedChannel channel) {
    this.server = server;
    this.channel = channel;
  }

  /** Serves {@code service} through {@code serverInterceptors}; the channel uses {@code client}. */
  static InProcess serve(
      BindableService service,
      List<ServerInterceptor> serverInterceptors,
      List<ClientInterceptor> clientInterceptors)
      throws IOException {
    return serve(
        ServerInterceptors.intercept(service, serverInterceptors), List.of(), clientInterceptors);
  }

  /** Serves {@code definition} and {@code more}. */
  static InProcess serve(
      ServerServiceDefinition definition,
      List<BindableService> more,
      List<ClientInterceptor> clientInterceptors)
      throws IOException {
    String name = InProcessServerBuilder.generateName();
    InProcessServerBuilder builder = InProcessServerBuilder.forName(name).directExecutor();
    builder.addService(definition);
    more.forEach(builder::addService);
    Server server = builder.build().start();
    ManagedChannel channel =
        InProcessChannelBuilder.forName(name)
            .directExecutor()
            .intercept(clientInterceptors)
            .build();
    return new InProcess(server, channel);
  }

  @Override
  public void close() {
    channel.shutdownNow();
    server.shutdownNow();
  }
}
