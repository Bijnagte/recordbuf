package bijnagte.recordbuf.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.KeyDeserializer;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;

/**
 * Generated records name this module's (de)serializers in
 * {@code @JsonSerialize}/{@code @JsonDeserialize}, and Jackson instantiates them reflectively
 * through the public no-arg constructor, so a native image needs each one registered. The set is
 * derived from the module's own classes, so a serializer added later cannot be forgotten.
 */
class NativeImageMetadataTest {

  private static final String METADATA =
      "META-INF/native-image/io.github.bijnagte.recordbuf/recordbuf-json/"
          + "reachability-metadata.json";

  @Test
  void everyInstantiableSerdeClassIsRegisteredForReflection() throws Exception {
    assertEquals(instantiableSerdeClasses(), registeredReflectionTypes());
  }

  @Test
  void everyTemporalSerdeForTypeReturnsIsRegistered() throws Exception {
    Set<String> registered = registeredReflectionTypes();
    for (String wkt : List.of("google.protobuf.Timestamp", "google.protobuf.Duration")) {
      for (JacksonTemporalFormat format : JacksonTemporalFormat.values()) {
        JsonTemporal.Coords coords = Objects.requireNonNull(JavaTimeTemporal.forType(wkt, format));
        assertTrue(registered.contains(coords.serializer.getName()), coords.serializer.getName());
        assertTrue(
            registered.contains(coords.deserializer.getName()), coords.deserializer.getName());
      }
    }
  }

  private static Set<String> registeredReflectionTypes() throws IOException {
    var types = new TreeSet<String>();
    try (InputStream in =
        NativeImageMetadataTest.class.getClassLoader().getResourceAsStream(METADATA)) {
      assertNotNull(in, METADATA);
      JsonNode root = new ObjectMapper().readTree(in);
      for (JsonNode entry : Objects.requireNonNull(root.get("reflection"))) {
        types.add(entry.get("type").asString());
        var methods = entry.get("methods");
        assertEquals("<init>", methods.get(0).get("name").asString());
        assertEquals(0, methods.get(0).get("parameterTypes").size());
      }
    }
    return types;
  }

  private static Set<String> instantiableSerdeClasses()
      throws IOException, URISyntaxException, ClassNotFoundException {
    var root =
        Path.of(
            RecordbufJsonModule.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    var names = new TreeSet<String>();
    try (Stream<Path> files = Files.walk(root)) {
      for (var file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
        var relative = root.relativize(file).toString();
        var className =
            relative.substring(0, relative.length() - ".class".length()).replace('/', '.');
        if (className.endsWith("package-info")) {
          continue;
        }
        var type = Class.forName(className, false, RecordbufJsonModule.class.getClassLoader());
        if (isSerde(type)
            && Modifier.isPublic(type.getModifiers())
            && !Modifier.isAbstract(type.getModifiers())
            && hasPublicNoArgConstructor(type)) {
          names.add(type.getName());
        }
      }
    }
    assertFalse(names.isEmpty());
    return names;
  }

  private static boolean isSerde(Class<?> type) {
    return ValueSerializer.class.isAssignableFrom(type)
        || ValueDeserializer.class.isAssignableFrom(type)
        || KeyDeserializer.class.isAssignableFrom(type);
  }

  private static boolean hasPublicNoArgConstructor(Class<?> type) {
    try {
      return Modifier.isPublic(type.getConstructor().getModifiers());
    } catch (NoSuchMethodException e) {
      return false;
    }
  }
}
