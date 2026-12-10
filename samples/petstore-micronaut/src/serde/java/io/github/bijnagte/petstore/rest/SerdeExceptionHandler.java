package io.github.bijnagte.petstore.rest;

import bijnagte.recordbuf.runtime.validation.RecordPath;
import bijnagte.recordbuf.runtime.validation.RecordViolation;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import io.micronaut.core.convert.exceptions.ConversionErrorException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Error;
import io.micronaut.serde.exceptions.SerdeException;
import io.micronaut.serde.exceptions.path.ReferencePath;
import java.util.List;
import java.util.Map;

/**
 * Opt-in {@code -Pserde} build only (see SERDE.md): the Serde counterpart of {@link
 * RestExceptionHandler}'s Jackson handlers. A body Serde cannot bind reaches the app as Micronaut's
 * {@code ConversionErrorException} with a {@code SerdeException} underneath; a record constructor
 * rejecting a value is a {@code RecordViolationException} in the same chain.
 */
@Controller
class SerdeExceptionHandler {

  private final RestExceptionHandler delegate = new RestExceptionHandler();

  @Error(global = true, exception = ConversionErrorException.class)
  HttpResponse<Map<String, Object>> unreadableBody(
      HttpRequest<?> request, ConversionErrorException e) {
    for (Throwable c = e; c != null; c = c.getCause()) {
      if (c instanceof RecordViolationException violations) {
        return delegate.constraintViolations(request, violations);
      }
    }
    for (Throwable c = e; c != null; c = c.getCause()) {
      if (c instanceof SerdeException serde && !serde.getPath().isEmpty()) {
        return delegate.constraintViolations(request, fieldViolation(serde));
      }
    }
    return RestExceptionHandler.malformedBody(request);
  }

  private static RecordViolationException fieldViolation(SerdeException e) {
    List<ReferencePath> path = e.getPath();
    RecordPath field = RecordPath.root();
    for (ReferencePath step : path) {
      field = field.under(step.getArgument().getName());
    }
    return ViolationCollector.add(
            null,
            Object.class,
            field,
            "type mismatch: " + e.getMessage(),
            RecordViolation.TYPE_MISMATCH_TEMPLATE,
            null)
        .toException();
  }
}
