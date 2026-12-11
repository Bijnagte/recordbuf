package io.github.bijnagte.petstore.graphql;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Runs the application's {@link Validator} on a mutation's input record. The JSON read enforces
 * only {@code not_null}, so the other constraints hold only when a validator runs. A {@code
 * ConstraintViolationException} thrown from a data fetcher is rendered by SmallRye as its own
 * {@code ValidationError}, where the other samples answer {@code BAD_REQUEST}, so the violations
 * leave as an {@link IllegalArgumentException}, which {@code ClassificationExtension} classifies as
 * {@code BAD_REQUEST}.
 */
final class GraphQlValidation {

  private GraphQlValidation() {}

  /**
   * Validates a mutation's {@code input} argument.
   *
   * @param validator the validator the GraphQL mutations use
   * @param input the record read from the argument
   * @return {@code input}
   * @throws IllegalArgumentException when the record violates a constraint, naming each input path
   */
  static <T> T validated(Validator validator, T input) {
    Set<ConstraintViolation<T>> violations = validator.validate(input);
    if (!violations.isEmpty()) {
      throw new IllegalArgumentException(
          violations.stream()
              .map(v -> "input." + v.getPropertyPath() + ": " + v.getMessage())
              .sorted()
              .collect(Collectors.joining("; ")));
    }
    return input;
  }
}
