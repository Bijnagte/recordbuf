package bijnagte.recordbuf.grpc;

import bijnagte.recordbuf.runtime.UnknownChecks;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import jakarta.validation.ConstraintViolation;
import java.util.stream.Collectors;

/**
 * Rejects a request that holds something the schema does not know, in the request itself or in a
 * message in it: a protobuf field, or an enum value. The call ends with {@code INVALID_ARGUMENT}
 * and a description that lists them by path, before the service sees the request.
 *
 * <p>It is for the service that owns the schema. A service that passes requests on should leave it
 * out: what it does not know may be known to the next one.
 *
 * <pre>{@code
 * ServerBuilder.forPort(port).intercept(new RejectUnknowns()).addService(orders);
 * }</pre>
 */
public final class RejectUnknowns implements ServerInterceptor {

  @Override
  public <Q, A> ServerCall.Listener<Q> interceptCall(
      ServerCall<Q, A> call, Metadata headers, ServerCallHandler<Q, A> next) {
    return new SimpleForwardingServerCallListener<>(next.startCall(call, headers)) {
      private boolean rejected;

      @Override
      public void onMessage(Q message) {
        if (rejected) {
          return;
        }
        if (message instanceof UnknownChecks<?> record) {
          try {
            record.requireNoUnknowns();
          } catch (RecordViolationException e) {
            rejected = true;
            call.close(status(e), new Metadata());
            return;
          }
        }
        super.onMessage(message);
      }

      @Override
      public void onHalfClose() {
        // The service would answer a call that is closed.
        if (!rejected) {
          super.onHalfClose();
        }
      }
    };
  }

  private static Status status(RecordViolationException e) {
    return Status.INVALID_ARGUMENT
        .withDescription(
            e.getConstraintViolations().stream()
                .map(RejectUnknowns::describe)
                .collect(Collectors.joining("; ")))
        .withCause(e);
  }

  private static String describe(ConstraintViolation<?> violation) {
    return violation.getPropertyPath() + ": " + violation.getMessage();
  }
}
