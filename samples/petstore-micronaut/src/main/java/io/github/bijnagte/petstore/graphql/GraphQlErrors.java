package io.github.bijnagte.petstore.graphql;

import graphql.ErrorClassification;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.GraphqlErrorException;
import graphql.execution.DataFetcherExceptionHandler;
import graphql.execution.DataFetcherExceptionHandlerParameters;
import graphql.execution.DataFetcherExceptionHandlerResult;
import graphql.execution.SimpleDataFetcherExceptionHandler;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.NotFoundException;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Maps a missing pet or order to a GraphQL {@code NOT_FOUND} error, and a violated constraint to a
 * {@code BAD_REQUEST} one, instead of an internal error. A value {@code Inputs.argument} cannot
 * read is a {@code BAD_REQUEST} too, keeping the {@code inputPaths} extension. The classification
 * reaches the client as {@code extensions.classification}, as in the other samples.
 */
final class GraphQlErrors implements DataFetcherExceptionHandler {

  /** The classifications this app reports, besides graphql-java's own. */
  enum Type implements ErrorClassification {
    NOT_FOUND,
    BAD_REQUEST
  }

  private final DataFetcherExceptionHandler fallback = new SimpleDataFetcherExceptionHandler();

  @Override
  public CompletableFuture<DataFetcherExceptionHandlerResult> handleException(
      DataFetcherExceptionHandlerParameters parameters) {
    DataFetchingEnvironment environment = parameters.getDataFetchingEnvironment();
    GraphQLError error =
        switch (parameters.getException()) {
          case NotFoundException e -> error(Type.NOT_FOUND, e.getMessage(), environment);
          case ConstraintViolationException e ->
              error(Type.BAD_REQUEST, "Invalid input: " + violations(e), environment);
          case GraphqlErrorException e ->
              // Inputs.argument throws this with a message that names the input path (such as
              // input.id) and the inputPaths extension, which the error keeps.
              GraphqlErrorBuilder.newError(environment)
                  .errorType(Type.BAD_REQUEST)
                  .message(e.getMessage())
                  .extensions(e.getExtensions())
                  .build();
          default -> null;
        };
    if (error == null) {
      return fallback.handleException(parameters);
    }
    return CompletableFuture.completedFuture(
        DataFetcherExceptionHandlerResult.newResult(error).build());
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
      Type type, String message, DataFetchingEnvironment environment) {
    return GraphqlErrorBuilder.newError(environment).errorType(type).message(message).build();
  }
}
