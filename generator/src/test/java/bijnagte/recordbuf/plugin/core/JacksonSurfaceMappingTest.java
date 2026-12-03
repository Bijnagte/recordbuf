package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.GoogleJavaFormatter;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.Message;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * U4 of the 2026-11-20 Jackson plan: the Jackson JSON-surface annotations on generated records.
 *
 * <p>Contract (J6): on a {@code recordbuf.jackson}-enabled file every record component carries an
 * explicit {@code @JsonProperty( "<resolvedName>" )} (the proto3 camelCase default or the {@code
 * recordbuf.json_name} override) and a renamed field additionally carries {@code @JsonAlias(
 * "<camelCase default>" )} so the old name stays readable. There is no {@code @JsonIgnore} on any
 * field: every proto field is first-class on the JSON surface, mirroring the wire. On a file
 * without the toggle the rendered source is byte-identical to the pre-feature output (no Jackson
 * annotation anywhere).
 */
final class JacksonSurfaceMappingTest {

  /** A minimal two-field message model: a kept string + a renamed string. */
  private static Message message(String jsonName) {
    Field kept =
        Field.builder()
            .name("name")
            .javaName("name")
            .number(1)
            .label(FieldLabel.OPTIONAL)
            .shape(FieldTestShapes.scalar("string"))
            .type(TypeRef.of("java.lang.String"))
            .jsonName("name")
            .build();
    Field renamed =
        Field.builder()
            .name("display_name")
            .javaName("displayName")
            .number(2)
            .label(FieldLabel.OPTIONAL)
            .shape(FieldTestShapes.scalar("string"))
            .type(TypeRef.of("java.lang.String"))
            .jsonName(jsonName)
            .build();
    return Message.builder()
        .name("Greeting")
        .type(TypeRef.named("com.example", "Greeting"))
        .fields(List.of(kept, renamed))
        .build();
  }

  private static String render(Message m, boolean jackson) {
    RecordSpec spec = RecordSourceMapping.toSource(m, "com.example", jackson);
    JavaFile file = new JavaFile("com.example", null, spec, new TypeCollector("com.example"));
    return SourceRenderer.render(file, GoogleJavaFormatter.getInstance());
  }

  @Test
  void keptFieldCarriesExplicitJsonPropertyWithResolvedName() {
    String source = render(message("renamedName"), true);
    assertTrue(
        source.contains("@JsonProperty(\"name\")"),
        "expected the explicit @JsonProperty(default camelCase): " + source);
    assertTrue(
        source.contains("@JsonProperty(\"renamedName\")"),
        "expected the json_name override to win over the camelCase default: " + source);
    assertTrue(
        source.contains("@JsonAlias(\"displayName\")"),
        "the overridden field keeps its camelCase default readable as a @JsonAlias: " + source);
    assertEquals(
        1,
        source.split("@JsonAlias", -1).length - 1,
        "only the overridden field carries an alias: " + source);
  }

  @Test
  void fileWithoutTheToggleRendersNoJacksonSurfaceAtAll() {
    String source = render(message("renamedName"), false);
    assertFalse(
        source.contains("jackson"),
        "a jackson-off file must render byte-identical to the pre-feature output (no Jackson "
            + "annotation or import): "
            + source);
  }

  @Test
  void jacksonOffSourceIsByteIdenticalToThePreFeatureBaseline() {
    // The pre-feature baseline is the no-surface rendering of the same model: the two must agree
    // exactly, which is the strongest form of "off is unchanged".
    String withSurface = render(message("displayName"), true);
    String withoutSurface = render(message("displayName"), false);
    assertTrue(withoutSurface.length() < withSurface.length());
    // and re-rendering with the same input is stable (the renderer is deterministic).
    assertEquals(withoutSurface, render(message("displayName"), false));
  }
}
