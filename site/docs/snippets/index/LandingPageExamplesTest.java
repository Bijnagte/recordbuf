package io.github.bijnagte.petstore;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.greeting.Greeting;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.apache.avro.util.ClassSecurityValidator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tutorial.v1.GreetingAvro;

/**
 * The code and output the docs site's landing page shows. The page embeds the marked ranges of this
 * file and the JSON file under {@code docs/landing/} (through the snippets drift check), so the
 * examples there compile, run and print exactly what the page says.
 */
class LandingPageExamplesTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  /**
   * Avro refuses to instantiate classes from a package it was not told to trust. The Greeting's
   * Avro wrapper lives in its proto package, so trust that, as an application does once at startup.
   */
  @BeforeAll
  static void trustTheGreetingAvroPackage() {
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.getGlobal(),
            type -> type.getPackageName().equals("tutorial.v1")));
  }

  @Test
  void aGreetingRoundTripsThroughEveryFormat() throws IOException {
    // --8<-- [start:usage]
    Greeting greeting =
        Greeting.builder()
            .text("hello")
            .sentAt(Instant.parse("2026-01-02T03:04:05Z"))
            .tags(List.of("a", "b"))
            .audience(new Greeting.Audience.UserValue("ada"))
            .build();

    byte[] wire = greeting.toByteArray(); // protobuf
    Greeting fromWire = Greeting.fromBytes(wire);

    JsonMapper mapper = JsonMapper.builder().build();
    String json = mapper.writeValueAsString(greeting); // JSON
    Greeting fromJson = mapper.readValue(json, Greeting.class);

    ByteBuffer avro = GreetingAvro.of(greeting).toByteBuffer(); // Avro
    Greeting fromAvro = GreetingAvro.fromByteBuffer(avro).record();
    // --8<-- [end:usage]

    assertEquals(greeting, fromWire);
    assertEquals(greeting, fromJson);
    assertEquals(greeting, fromAvro);
    assertEquals(resource("greeting.json"), pretty(greeting));
  }

  private static String pretty(Object value) {
    return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(value);
  }

  private static String resource(String name) throws IOException {
    try (InputStream in =
        Objects.requireNonNull(
            LandingPageExamplesTest.class.getResourceAsStream("/docs/landing/" + name), name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
    }
  }
}
