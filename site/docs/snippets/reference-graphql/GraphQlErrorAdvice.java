package io.github.bijnagte.petstore.graphql;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.GraphqlErrorException;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.NotFoundException;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.springframework.graphql.data.method.annotation.GraphQlExceptionHandler;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.web.bind.annotation.ControllerAdvice;

/**
 * Maps a missing pet or order to a GraphQL {@code NOT_FOUND} error, and a violated constraint to a
 * {@code BAD_REQUEST} one, instead of an internal error. A value {@code Inputs.argument} cannot
 * read is a {@code BAD_REQUEST} too.
 */
@ControllerAdvice
class GraphQlErrorAdvice {

  @GraphQlExceptionHandler
  GraphQLError notFound(NotFoundException e, DataFetchingEnvironment environment) {
    return GraphqlErrorBuilder.newError(environment)
        .errorType(ErrorType.NOT_FOUND)
        .message(e.getMessage())
        .build();
  }

  /** A mutation's input broke a constraint; the message lists each {@code path: message}. */
  @GraphQlExceptionHandler
  GraphQLError invalidInput(ConstraintViolationException e, DataFetchingEnvironment environment) {
    List<String> violations =
        e.getConstraintViolations().stream()
            .map(v -> v.getPropertyPath() + ": " + v.getMessage())
            .sorted()
            .toList();
    return GraphqlErrorBuilder.newError(environment)
        .errorType(ErrorType.BAD_REQUEST)
        .message("Invalid input: " + String.join("; ", violations))
        .build();
  }

  /**
   * An input value the record cannot hold. {@code Inputs.argument} throws this with a message that
   * names the input path (such as {@code input.id}). Spring for GraphQL would otherwise answer an
   * internal error, so the handler reports it as a bad request with the same message and the {@code
   * inputPaths} extension.
   */
// --8<-- [start:unreadable]
  @GraphQlExceptionHandler
  GraphQLError unreadableInput(GraphqlErrorException e, DataFetchingEnvironment environment) {
    return GraphqlErrorBuilder.newError(environment)
        .errorType(ErrorType.BAD_REQUEST)
        .message(e.getMessage())
        .extensions(e.getExtensions())
        .build();
  }
// --8<-- [end:unreadable]
}
