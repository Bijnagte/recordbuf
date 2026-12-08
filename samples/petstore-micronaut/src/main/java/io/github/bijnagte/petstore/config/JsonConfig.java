package io.github.bijnagte.petstore.config;

import bijnagte.recordbuf.json.RecordbufJsonModule;
import io.micronaut.context.annotation.Factory;
import jakarta.inject.Singleton;

/**
 * Registers recordbuf's Jackson module with Micronaut's {@code ObjectMapper}. Micronaut collects
 * every {@code JacksonModule} bean into the mapper it builds, so this bean is all the wiring the
 * JSON side needs. (The module also sits in {@code META-INF/services}, which Micronaut's default
 * module scan would find; the bean makes the registration explicit and independent of the scan.)
 */
@Factory
class JsonConfig {

  @Singleton
  RecordbufJsonModule recordbufJsonModule() {
    return new RecordbufJsonModule();
  }
}
