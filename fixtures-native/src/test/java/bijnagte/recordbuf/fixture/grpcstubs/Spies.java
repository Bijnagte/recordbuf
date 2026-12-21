package bijnagte.recordbuf.fixture.grpcstubs;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.Context;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A client and a server interceptor that record what they see. */
final class Spies {

  /** A custom call option, to prove options set on a stub reach the interceptors. */
  static final CallOptions.Key<String> TAG = CallOptions.Key.create("tag");

  final List<String> seen = new CopyOnWriteArrayList<>();

  final ClientInterceptor client =
      new ClientInterceptor() {
        @Override
        public <Q, R> ClientCall<Q, R> interceptCall(
            MethodDescriptor<Q, R> method, CallOptions options, Channel next) {
          seen.add("client " + method.getBareMethodName());
          String tag = options.getOption(TAG);
          if (tag != null) {
            seen.add("tag " + tag);
          }
          if (options.getDeadline() != null) {
            seen.add("client deadline");
          }
          return next.newCall(method, options);
        }
      };

  final ServerInterceptor server =
      new ServerInterceptor() {
        @Override
        public <Q, R> ServerCall.Listener<Q> interceptCall(
            ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
          String name = call.getMethodDescriptor().getBareMethodName();
          if (Context.current().getDeadline() != null) {
            seen.add("server deadline " + name);
          }
          return new ForwardingServerCallListener.SimpleForwardingServerCallListener<Q>(
              next.startCall(call, headers)) {
            @Override
            public void onMessage(Q message) {
              seen.add("server " + name + " " + message.getClass().getName());
              super.onMessage(message);
            }
          };
        }
      };
}
