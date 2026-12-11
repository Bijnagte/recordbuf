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
import io.micronaut.serde.exceptions.path.CollectionItemReferencePath;
import io.micronaut.serde.exceptions.path.MapItemReferencePath;
import io.micronaut.serde.exceptions.path.PropertyReferencePath;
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

  /**
   * Turns Serde's path, innermost step first, into a record path from the body's root. A list
   * element or map entry step is followed by the step of the property that holds it, so the two
   * become one node: {@code petIds[0].id}, not {@code petIds.petIds.id}.
   */
  private static RecordViolationException fieldViolation(SerdeException e) {
    List<ReferencePath> path = e.getPath();
    RecordPath field = RecordPath.root();
    int i = 0;
    while (i < path.size()) {
      ReferencePath step = path.get(i);
      String name = step.getArgument().getName();
      if (step instanceof CollectionItemReferencePath item) {
        field = field.underIndex(name, item.index());
      } else if (step instanceof MapItemReferencePath entry) {
        field = field.underKey(name, entry.key());
      } else {
        field = field.under(name);
      }
      boolean element = !(step instanceof PropertyReferencePath);
      boolean ownerFollows =
          i + 1 < path.size() && name.equals(path.get(i + 1).getArgument().getName());
      i += element && ownerFollows ? 2 : 1;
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
