package io.github.bijnagte.petstore.config;

import bijnagte.recordbuf.json.RecordbufJsonModule;
import io.quarkus.jackson.JsonMapperBuilderCustomizer;
import jakarta.inject.Singleton;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registers recordbuf's Jackson module with the {@code JsonMapper} Quarkus builds. Quarkus hands
 * every {@link JsonMapperBuilderCustomizer} bean the mapper's builder; REST bodies, and anything
 * that injects the mapper, then read and write the generated records through the annotations
 * recordbuf put on them. (The module also sits in {@code META-INF/services}, which Jackson's own
 * module discovery would find, but Quarkus's mapper does not use discovery.)
 */
@Singleton
class JsonConfig implements JsonMapperBuilderCustomizer {

  @Override
// --8<-- [start:customize]
  public void customize(JsonMapper.Builder builder) {
    builder.addModule(new RecordbufJsonModule());
  }
// --8<-- [end:customize]
}
