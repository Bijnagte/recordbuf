package io.github.bijnagte.petstore.config;

import bijnagte.recordbuf.json.RecordbufJsonModule;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

/**
 * Registers recordbuf's Jackson module with Micronaut's {@code ObjectMapper}. Micronaut collects
 * every {@code JacksonModule} bean into the mapper it builds, so this bean is all the wiring the
 * JSON side needs. (The module also sits in {@code META-INF/services}, which Micronaut's default
 * module scan would find; the bean makes the registration explicit and independent of the scan.)
 * The opt-in {@code -Pserde} build (see SERDE.md) runs in the {@code serde} environment, which
 * leaves this bean out.
 */
@Factory
@Requires(notEnv = "serde")
class JsonConfig {

// --8<-- [start:module]
  @Singleton
  RecordbufJsonModule recordbufJsonModule() {
    return new RecordbufJsonModule();
  }
// --8<-- [end:module]
}
