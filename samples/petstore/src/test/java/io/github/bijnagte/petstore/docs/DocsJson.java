package io.github.bijnagte.petstore.docs;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import tools.jackson.databind.json.JsonMapper;

/** The JSON files the docs site embeds, to compare with what the examples there print. */
final class DocsJson {

  static final JsonMapper MAPPER = JsonMapper.builder().build();

  private DocsJson() {}

  static String pretty(Object value) {
    return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(value);
  }

  /** The file {@code name} under {@code docs/} in the test resources. */
  static String shown(String name) throws IOException {
    try (InputStream in =
        Objects.requireNonNull(DocsJson.class.getResourceAsStream("/docs/" + name), name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
    }
  }
}
