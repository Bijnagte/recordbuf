package io.github.bijnagte.petstore.rest;

import bijnagte.recordbuf.json.JsonViolations;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import io.github.bijnagte.petstore.domain.NotFoundException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Error;
import io.micronaut.json.JsonSyntaxException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;

/**
 * Maps domain and validation failures to HTTP responses. Every bad-input case answers with one
 * shape: a 400 "Invalid request" problem detail whose {@code violations} property lists {@code
 * {field, message}} pairs. The body has the members Spring's {@code ProblemDetail} writes, so the
 * shared scenario suite reads it the same way from every sample.
 */
@Controller
class RestExceptionHandler {

  private static final String PROBLEM_JSON = "application/problem+json";

  @Error(global = true, exception = NotFoundException.class)
  HttpResponse<Map<String, Object>> notFound(HttpRequest<?> request, NotFoundException e) {
    return problem(
        request, HttpStatus.NOT_FOUND, HttpStatus.NOT_FOUND.getReason(), e.getMessage(), null);
  }

  /**
   * A violation from wire decode, a record constructor or a {@code Validator} the application ran:
   * all are the same exception type.
   */
  @Error(global = true, exception = ConstraintViolationException.class)
  HttpResponse<Map<String, Object>> constraintViolations(
      HttpRequest<?> request, ConstraintViolationException e) {
    return invalidRequest(
        request,
        e.getConstraintViolations().stream().map(RestExceptionHandler::violation).toList());
  }

  /**
   * A body Jackson could not read. Micronaut lets Jackson's own exception through, so when the
   * failure is a bad field value or a rejected record it is reported like any other violation.
   */
  @Error(global = true, exception = JacksonException.class)
  HttpResponse<Map<String, Object>> unreadableBody(HttpRequest<?> request, JacksonException e) {
    RecordViolationException violations = JsonViolations.from(e);
    return violations != null ? constraintViolations(request, violations) : malformedBody(request);
  }

  /** A syntax error: Micronaut wraps it in its own exception, so it is a plain malformed body. */
  @Error(global = true, exception = JsonSyntaxException.class)
  HttpResponse<Map<String, Object>> syntaxError(HttpRequest<?> request, JsonSyntaxException e) {
    return malformedBody(request);
  }

  private static HttpResponse<Map<String, Object>> malformedBody(HttpRequest<?> request) {
    return problem(
        request,
        HttpStatus.BAD_REQUEST,
        HttpStatus.BAD_REQUEST.getReason(),
        "Malformed request body",
        null);
  }

  private static HttpResponse<Map<String, Object>> invalidRequest(
      HttpRequest<?> request, List<Map<String, String>> violations) {
    return problem(
        request,
        HttpStatus.BAD_REQUEST,
        "Invalid request",
        "The request body has " + violations.size() + " violation(s)",
        violations);
  }

  private static HttpResponse<Map<String, Object>> problem(
      HttpRequest<?> request,
      HttpStatus status,
      String title,
      String detail,
      @Nullable List<Map<String, String>> violations) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "about:blank");
    body.put("title", title);
    body.put("status", status.getCode());
    body.put("detail", detail);
    body.put("instance", request.getPath());
    if (violations != null) {
      body.put("violations", violations);
    }
    return HttpResponse.<Map<String, Object>>status(status).contentType(PROBLEM_JSON).body(body);
  }

  private static Map<String, String> violation(ConstraintViolation<?> violation) {
    Map<String, String> entry = new LinkedHashMap<>();
    entry.put("field", violation.getPropertyPath().toString());
    entry.put("message", String.valueOf(violation.getMessage()));
    return entry;
  }
}
