package bijnagte.recordbuf.grpc;

import bijnagte.recordbuf.runtime.RecognizesEnums;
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
 * Rejects a request that has an enum value the schema has no constant for, in the request itself or
 * in a message in it. The call ends with {@code INVALID_ARGUMENT} and a description that lists the
 * values by path, before the service sees the request.
 *
 * <p>It is for the service that owns the schema. A service that passes requests on should leave it
 * out: a value it does not know may be known to the next one.
 *
 * <pre>{@code
 * ServerBuilder.forPort(port).intercept(new RequireRecognizedEnums()).addService(orders);
 * }</pre>
 */
public final class RequireRecognizedEnums implements ServerInterceptor {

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
        if (message instanceof RecognizesEnums<?> record) {
          try {
            record.requireRecognizedEnums();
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
                .map(RequireRecognizedEnums::describe)
                .collect(Collectors.joining("; ")))
        .withCause(e);
  }

  private static String describe(ConstraintViolation<?> violation) {
    return violation.getPropertyPath() + ": " + violation.getMessage();
  }
}
