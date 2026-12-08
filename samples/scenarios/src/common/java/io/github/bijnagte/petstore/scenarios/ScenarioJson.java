package io.github.bijnagte.petstore.scenarios;

import bijnagte.recordbuf.json.RecordbufJsonModule;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The client side's JSON: a Jackson mapper with recordbuf's module, which reads and writes the
 * generated records the way the pet store does.
 */
public final class ScenarioJson {

  private static final JsonMapper MAPPER =
      JsonMapper.builder().addModule(new RecordbufJsonModule()).build();

  private ScenarioJson() {}

  /**
   * Writes a value as JSON.
   *
   * @param value a generated record, a map or any Jackson-writable value
   * @return the JSON text
   */
  public static String write(Object value) {
    return MAPPER.writeValueAsString(value);
  }

  /**
   * Reads JSON into a type.
   *
   * @param json the JSON text
   * @param type the target type, usually a generated record
   * @param <T> the target type
   * @return the value
   */
  public static <T> T read(String json, Class<T> type) {
    return MAPPER.readValue(json, type);
  }

  /**
   * Reads a JSON array into a list.
   *
   * @param json the JSON text
   * @param element the element type
   * @param <T> the element type
   * @return the list
   */
  public static <T> List<T> readList(String json, Class<T> element) {
    return MAPPER.readValue(
        json, MAPPER.getTypeFactory().constructCollectionType(List.class, element));
  }

  /**
   * Parses JSON into a tree.
   *
   * @param json the JSON text
   * @return the tree
   */
  public static JsonNode tree(String json) {
    return MAPPER.readTree(json);
  }
}
