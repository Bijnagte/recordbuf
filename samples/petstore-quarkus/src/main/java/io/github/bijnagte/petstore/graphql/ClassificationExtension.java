package io.github.bijnagte.petstore.graphql;

import io.github.bijnagte.petstore.domain.NotFoundException;
import io.smallrye.graphql.api.ErrorExtensionProvider;
import jakarta.json.Json;
import jakarta.json.JsonValue;
import jakarta.validation.ConstraintViolationException;

/**
 * Sets {@code extensions.classification} on every GraphQL error to {@code NOT_FOUND} for a missing
 * pet or order and {@code BAD_REQUEST} for a violated constraint or an id that is not a UUID, as
 * the other samples do. SmallRye's own value is {@code DataFetchingException}; an extension
 * provider with the same key replaces it. SmallRye finds providers with {@code ServiceLoader}, so
 * this class is listed in {@code META-INF/services}.
 */
public class ClassificationExtension implements ErrorExtensionProvider {

  @Override
  public String getKey() {
    return "classification";
  }

  @Override
  public JsonValue mapValueFrom(Throwable throwable) {
    for (Throwable t = throwable; t != null; t = t.getCause()) {
      if (t instanceof NotFoundException) {
        return Json.createValue("NOT_FOUND");
      }
      if (t instanceof ConstraintViolationException || t instanceof IllegalArgumentException) {
        return Json.createValue("BAD_REQUEST");
      }
    }
    return Json.createValue("DataFetchingException");
  }
}
