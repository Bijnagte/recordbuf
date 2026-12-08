package io.github.bijnagte.petstore.graphql;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.GraphqlErrorException;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.NotFoundException;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Component;

/**
 * Maps a missing pet or order to a GraphQL {@code NOT_FOUND} error, and a violated constraint to a
 * {@code BAD_REQUEST} one, instead of an internal error. A value {@code Inputs.argument} cannot
 * read is a {@code BAD_REQUEST} too.
 *
 * <p>DGS runs every {@code DataFetcherExceptionResolver} bean ahead of its own default handler, so
 * this is the same policy the Spring sample expresses with {@code @GraphQlExceptionHandler}
 * methods.
 */
@Component
class GraphQlErrors extends DataFetcherExceptionResolverAdapter {

  @Override
  protected @Nullable GraphQLError resolveToSingleError(
      Throwable exception, DataFetchingEnvironment environment) {
    return switch (exception) {
      case NotFoundException e -> error(ErrorType.NOT_FOUND, e.getMessage(), environment);
      case ConstraintViolationException e ->
          error(ErrorType.BAD_REQUEST, "Invalid input: " + violations(e), environment);
      case GraphqlErrorException e ->
          // Inputs.argument throws this with a message that names the input path (such as
          // input.id) and the inputPaths extension, which the error keeps.
          GraphqlErrorBuilder.newError(environment)
              .errorType(ErrorType.BAD_REQUEST)
              .message(e.getMessage())
              .extensions(e.getExtensions())
              .build();
      default -> null;
    };
  }

  /** The violations of a mutation's input, each as {@code path: message}. */
  private static String violations(ConstraintViolationException e) {
    List<String> violations =
        e.getConstraintViolations().stream()
            .map(v -> v.getPropertyPath() + ": " + v.getMessage())
            .sorted()
            .toList();
    return String.join("; ", violations);
  }

  private static GraphQLError error(
      ErrorType type, String message, DataFetchingEnvironment environment) {
    return GraphqlErrorBuilder.newError(environment).errorType(type).message(message).build();
  }
}
