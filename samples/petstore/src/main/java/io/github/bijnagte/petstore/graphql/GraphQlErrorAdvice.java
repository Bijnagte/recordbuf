package io.github.bijnagte.petstore.graphql;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.NotFoundException;
import org.springframework.graphql.data.method.annotation.GraphQlExceptionHandler;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.web.bind.annotation.ControllerAdvice;

/** Maps a missing pet or order to a GraphQL {@code NOT_FOUND} error instead of an internal one. */
@ControllerAdvice
class GraphQlErrorAdvice {

  @GraphQlExceptionHandler
  GraphQLError notFound(NotFoundException e, DataFetchingEnvironment environment) {
    return GraphqlErrorBuilder.newError(environment)
        .errorType(ErrorType.NOT_FOUND)
        .message(e.getMessage())
        .build();
  }
}
