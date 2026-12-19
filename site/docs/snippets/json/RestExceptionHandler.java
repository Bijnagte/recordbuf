package io.github.bijnagte.petstore.rest;

import bijnagte.recordbuf.json.JsonViolations;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import io.github.bijnagte.petstore.domain.NotFoundException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tools.jackson.core.JacksonException;

/**
 * Maps domain and validation failures to HTTP responses. Every bad-input case answers with one
 * shape: a 400 "Invalid request" problem detail whose {@code violations} property lists {@code
 * {field, message}} pairs.
 */
@RestControllerAdvice
class RestExceptionHandler {

  @ExceptionHandler(NotFoundException.class)
  ProblemDetail notFound(NotFoundException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
  }

  /**
   * A violation from wire decode, a record constructor or a {@code Validator} the application ran:
   * all are the same exception type.
   */
  @ExceptionHandler(ConstraintViolationException.class)
  ProblemDetail constraintViolations(ConstraintViolationException e) {
    return invalidRequest(
        e.getConstraintViolations().stream().map(RestExceptionHandler::violation).toList());
  }

  /** The result of Spring's {@code @Valid} on a request body. */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  ProblemDetail invalidBody(MethodArgumentNotValidException e) {
    return invalidRequest(
        e.getBindingResult().getFieldErrors().stream()
            .map(error -> violation(error.getField(), error.getDefaultMessage()))
            .toList());
  }

  /**
   * A body Jackson could not read. When the failure is a bad field value or a rejected record, it
   * is reported like any other violation; a syntax error is a plain malformed body.
   */
// --8<-- [start:unreadable]
  @ExceptionHandler(HttpMessageNotReadableException.class)
  ProblemDetail unreadableBody(HttpMessageNotReadableException e) {
    if (e.getCause() instanceof JacksonException jackson) {
      RecordViolationException violations = JsonViolations.from(jackson); // (1)
      if (violations != null) {
        return constraintViolations(violations);
      }
    }
    return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Malformed request body"); // (2)
  }
// --8<-- [end:unreadable]

  private static ProblemDetail invalidRequest(List<Map<String, String>> violations) {
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST, "The request body has " + violations.size() + " violation(s)");
    problem.setTitle("Invalid request");
    problem.setProperty("violations", violations);
    return problem;
  }

  private static Map<String, String> violation(ConstraintViolation<?> violation) {
    return violation(violation.getPropertyPath().toString(), violation.getMessage());
  }

  private static Map<String, String> violation(String field, String message) {
    return Map.of("field", field, "message", String.valueOf(message));
  }
}
