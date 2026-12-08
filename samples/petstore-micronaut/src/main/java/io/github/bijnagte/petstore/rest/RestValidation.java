package io.github.bijnagte.petstore.rest;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;

/**
 * Runs the application's {@link Validator} on a request body. Micronaut validates controller
 * arguments with its own validation module, which needs introspection metadata that the generated
 * records do not carry, so the controllers call a plain Jakarta validator themselves: the same
 * Hibernate Validator the gRPC and GraphQL layers use.
 */
final class RestValidation {

  private RestValidation() {}

  /**
   * Validates a record.
   *
   * @param validator the application's validator
   * @param body the request body
   * @return {@code body}
   * @param <T> the body type
   * @throws ConstraintViolationException when a constraint is violated
   */
  static <T> T validated(Validator validator, T body) {
    Set<ConstraintViolation<T>> violations = validator.validate(body);
    if (!violations.isEmpty()) {
      throw new ConstraintViolationException(violations);
    }
    return body;
  }
}
