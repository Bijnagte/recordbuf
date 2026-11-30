package io.github.bijnagte.petstore.graphql;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;

/**
 * Runs the application's {@link Validator} on a record read from a GraphQL argument. recordbuf
 * never does this itself: reading an argument enforces only {@code not_null}, and the other
 * constraints on the record are enforced by whoever holds a {@code Validator}, as the gRPC services
 * do.
 */
final class GraphQlValidation {

  private GraphQlValidation() {}

  /**
   * Validates a record.
   *
   * @param validator the application's validator
   * @param value the record to check
   * @return {@code value}
   * @throws ConstraintViolationException when a constraint is violated
   */
  static <T> T validated(Validator validator, T value) {
    Set<ConstraintViolation<T>> violations = validator.validate(value);
    if (!violations.isEmpty()) {
      throw new ConstraintViolationException(violations);
    }
    return value;
  }
}
