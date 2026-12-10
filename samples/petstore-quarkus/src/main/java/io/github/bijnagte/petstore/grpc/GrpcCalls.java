package io.github.bijnagte.petstore.grpc;

import io.github.bijnagte.petstore.domain.NotFoundException;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The application's gRPC error policy, shared by the services. recordbuf generates the stubs and
 * leaves policy to the app: here a {@link NotFoundException} becomes {@code NOT_FOUND} and a
 * constraint violation becomes {@code INVALID_ARGUMENT}, the same mapping REST and GraphQL use.
 */
final class GrpcCalls {

  private GrpcCalls() {}

  /**
   * Answers a unary call with the value {@code handler} computes, or fails it with the status the
   * handler's exception maps to.
   *
   * @param observer the call's response observer
   * @param handler computes the response
   * @param <T> the response type
   */
  static <T> void respond(StreamObserver<T> observer, Supplier<T> handler) {
    T response;
    try {
      response = handler.get();
    } catch (RuntimeException e) {
      observer.onError(statusOf(e).asRuntimeException());
      return;
    }
    observer.onNext(response);
    observer.onCompleted();
  }

  /**
   * The status a handler exception maps to.
   *
   * @param e the exception
   * @return {@code NOT_FOUND}, {@code INVALID_ARGUMENT}, or the exception's own status
   */
  static Status statusOf(RuntimeException e) {
    if (e instanceof NotFoundException) {
      return Status.NOT_FOUND.withDescription(e.getMessage());
    }
    if (e instanceof ConstraintViolationException violation) {
      String description =
          violation.getConstraintViolations().stream()
              .map(v -> v.getPropertyPath() + ": " + v.getMessage())
              .collect(Collectors.joining("; "));
      return Status.INVALID_ARGUMENT.withDescription(description).withCause(e);
    }
    return Status.fromThrowable(e);
  }

  /**
   * Runs the application's {@link Validator} on a request. recordbuf never does this itself: decode
   * reports what the wire could not carry, and the constraints on the record are enforced by
   * whoever holds a {@code Validator}. Every gRPC service calls it itself: the methods are
   * overrides of the generated base class, and Bean Validation does not allow an override to add
   * parameter constraints, so {@code @Valid} cannot go on them.
   *
   * @param validator the application's validator
   * @param request the request record
   * @return the request, when it is valid
   * @param <T> the request type
   * @throws ConstraintViolationException when it is not
   */
  static <T> T validated(Validator validator, T request) {
    Set<ConstraintViolation<T>> violations = validator.validate(request);
    if (!violations.isEmpty()) {
      throw new ConstraintViolationException(violations);
    }
    return request;
  }
}
