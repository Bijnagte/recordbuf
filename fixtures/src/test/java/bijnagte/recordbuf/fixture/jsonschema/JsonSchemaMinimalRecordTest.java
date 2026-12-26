package bijnagte.recordbuf.fixture.jsonschema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.runtime.Bytes;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code required} list of every output definition, against the record itself. A record with
 * nothing set but the components that a constraint demands writes exactly the properties that every record
 * writes, so those are the ones the definition has to require: no fewer, and no more.
 */
class JsonSchemaMinimalRecordTest {

  private static final JsonSchemaRegistry SCHEMAS = JsonSchemaRegistry.instance();
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final Validator VALIDATOR =
      Validation.buildDefaultValidatorFactory().getValidator();

  /** Records that no finite instance exists of: proto2 messages that require themselves. */
  private static final Set<String> IMPOSSIBLE =
      Set.of("TestAllRequiredTypesProto2", "TestAllRequiredTypesProto2$NestedMessage");

  private static final Map<Class<?>, Object> VALUES =
      Map.ofEntries(
          Map.entry(String.class, ""),
          Map.entry(Boolean.class, false),
          Map.entry(Integer.class, 0),
          Map.entry(Long.class, 0L),
          Map.entry(Float.class, 0f),
          Map.entry(Double.class, 0d),
          Map.entry(Bytes.class, Bytes.EMPTY),
          Map.entry(Instant.class, Instant.EPOCH),
          Map.entry(Duration.class, Duration.ZERO),
          Map.entry(UUID.class, new UUID(0, 0)),
          Map.entry(URI.class, URI.create("a:b")));

  @TestFactory
  Stream<DynamicTest> aMinimalRecordWritesExactlyTheRequiredProperties() {
    List<Class<?>> records = records();
    assertTrue(records.size() > 80, "expected every fixture record, got " + records.size());
    return records.stream()
        .filter(record ->
            !IMPOSSIBLE.contains(record.getName().substring(record.getPackageName().length() + 1)))
        .map(record ->
            DynamicTest.dynamicTest(
                record.getName(),
                () -> {
                  Object minimal = minimal(record);
                  JsonNode json = MAPPER.valueToTree(minimal);
                  assertEquals(
                      SCHEMAS.requiredOutput(record), new TreeSet<>(json.propertyNames()));
                  // Defaults can break the record's own limits: an empty name that is not_blank.
                  Set<?> violations = VALIDATOR.validate(minimal);
                  List<String> errors =
                      JsonSchemaRegistry.errors(SCHEMAS.outputOf(record), json.toString());
                  assertEquals(violations.isEmpty(), errors.isEmpty(), violations + " " + errors);
                }));
  }

  /** The record class of every output definition. */
  private static List<Class<?>> records() {
    List<Class<?>> out = new ArrayList<>();
    for (String path : SCHEMAS.paths()) {
      String pkg =
          path.substring("jsonschema/".length(), path.lastIndexOf('/')).replace('/', '.');
      JsonNode definitions = SCHEMAS.document(path).path("$defs");
      for (String name : definitions.propertyNames()) {
        if (!definitions.path(name).path("type").asString().equals("object")) {
          continue;
        }
        String type =
            Stream.of(name.split("\\.", -1))
                .map(n -> Character.toUpperCase(n.charAt(0)) + n.substring(1))
                .collect(Collectors.joining("$"));
        try {
          Class<?> found = Class.forName(pkg + "." + type);
          out.add(found);
        } catch (ClassNotFoundException e) {
          assertTrue(name.endsWith("Input"), "no record for " + path + " " + name);
        }
      }
    }
    return out;
  }

  private static Object minimal(Class<?> type) throws ReflectiveOperationException {
    // A sealed message with nothing set is its last record, the one for no known member.
    Class<?> record = type.isSealed() ? type.getPermittedSubclasses()[type.getPermittedSubclasses().length - 1] : type;
    Object builder = record.getMethod("builder").invoke(null);
    for (RecordComponent component : record.getRecordComponents()) {
      if (Stream.of(NotNull.class, NotBlank.class, NotEmpty.class)
          .anyMatch(component.getAccessor()::isAnnotationPresent)) {
        set(builder, component);
      }
    }
    return builder.getClass().getMethod("build").invoke(builder);
  }

  private static void set(Object builder, RecordComponent component)
      throws ReflectiveOperationException {
    Class<?> type = component.getType();
    if (type.isPrimitive() || List.class == type || Map.class == type) {
      return;
    }
    Object value = VALUES.get(type);
    if (value == null) {
      value = type.isEnum() ? type.getEnumConstants()[0] : minimal(type);
    }
    // The builder takes a sealed view as its interface.
    Method setter =
        Stream.of(builder.getClass().getMethods())
            .filter(m -> m.getName().equals(component.getName()) && m.getParameterCount() == 1)
            .filter(m -> m.getParameterTypes()[0].isAssignableFrom(type))
            .findFirst()
            .orElseThrow();
    setter.invoke(builder, value);
  }
}
