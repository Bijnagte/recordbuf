package io.github.bijnagte.petstore.rest;

import bijnagte.recordbuf.json.JsonViolations;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import io.github.bijnagte.petstore.domain.NotFoundException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jboss.resteasy.reactive.RestResponse;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Maps domain and validation failures to HTTP responses. Every bad-input case answers with one
 * shape: a 400 "Invalid request" problem detail whose {@code violations} property lists {@code
 * {field, message}} pairs. The body has the members Spring's {@code ProblemDetail} writes, so the
 * shared scenario suite reads it the same way from every sample.
 */
class RestExceptionHandler {

  private static final String PROBLEM_JSON = "application/problem+json";

  @ServerExceptionMapper
  RestResponse<Map<String, Object>> notFound(NotFoundException e, UriInfo uri) {
    return problem(uri, 404, "Not Found", e.getMessage(), null);
  }

  /**
   * A violation from {@code @Valid}, wire decode, a record constructor or a {@code Validator} the
   * application ran: all are the same exception type.
   */
  @ServerExceptionMapper
  RestResponse<Map<String, Object>> constraintViolations(
      ConstraintViolationException e, UriInfo uri) {
    List<Map<String, String>> violations = new ArrayList<>();
    for (ConstraintViolation<?> violation : e.getConstraintViolations()) {
      violations.add(violation(violation));
    }
    return invalidRequest(uri, violations);
  }

  /**
   * A body whose JSON does not fit the record: a bad field value or a record that rejects what it
   * was given. Quarkus has its own mapper for this exception, which answers with a different JSON
   * body; declaring the same exception here replaces it.
   */
  @ServerExceptionMapper
  RestResponse<Map<String, Object>> unreadableBody(MismatchedInputException e, UriInfo uri) {
    return unreadable(e, uri);
  }

  /**
   * A body that is not JSON at all: Quarkus's Jackson reader reports it as a {@code
   * WebApplicationException} (a 400 with no body) with Jackson's exception as the cause. Any other
   * {@code WebApplicationException}, such as the 404 for an unknown route, keeps its own response.
   */
  @ServerExceptionMapper
  Response webApplication(WebApplicationException e, UriInfo uri) {
    if (e.getCause() instanceof JacksonException cause) {
      return unreadable(cause, uri).toResponse();
    }
    return e.getResponse();
  }

  private RestResponse<Map<String, Object>> unreadable(JacksonException e, UriInfo uri) {
    RecordViolationException violations = JsonViolations.from(e);
    return violations != null ? constraintViolations(violations, uri) : malformed(uri);
  }

  private static RestResponse<Map<String, Object>> malformed(UriInfo uri) {
    return problem(uri, 400, "Bad Request", "Malformed request body", null);
  }

  private static RestResponse<Map<String, Object>> invalidRequest(
      UriInfo uri, List<Map<String, String>> violations) {
    return problem(
        uri,
        400,
        "Invalid request",
        "The request body has " + violations.size() + " violation(s)",
        violations);
  }

  private static RestResponse<Map<String, Object>> problem(
      UriInfo uri,
      int status,
      String title,
      String detail,
      @Nullable List<Map<String, String>> violations) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "about:blank");
    body.put("title", title);
    body.put("status", status);
    body.put("detail", detail);
    body.put("instance", uri.getRequestUri().getPath());
    if (violations != null) {
      body.put("violations", violations);
    }
    return RestResponse.ResponseBuilder.create(RestResponse.Status.fromStatusCode(status), body)
        .type(MediaType.valueOf(PROBLEM_JSON))
        .build();
  }

  /**
   * One violation as {@code {field, message}}. Validating a {@code @Valid} resource argument names
   * the method and the parameter first ({@code create.arg0.name}); the field is what follows. A
   * node inside a list or map carries its index or key, written before its name as {@code
   * Path.toString} does: {@code petIds[0].id}.
   */
  private static Map<String, String> violation(ConstraintViolation<?> violation) {
    StringBuilder field = new StringBuilder();
    for (Path.Node node : violation.getPropertyPath()) {
      switch (node.getKind()) {
        case METHOD, PARAMETER -> {}
        default -> {
          if (node.isInIterable()) {
            Object at = node.getIndex() != null ? node.getIndex() : node.getKey();
            field.append('[').append(at == null ? "" : at).append(']');
          }
          String name = node.getName();
          if (name != null && !name.isEmpty()) {
            if (!field.isEmpty()) {
              field.append('.');
            }
            field.append(name);
          }
        }
      }
    }
    Map<String, String> entry = new LinkedHashMap<>();
    entry.put("field", field.toString());
    entry.put("message", String.valueOf(violation.getMessage()));
    return entry;
  }
}
