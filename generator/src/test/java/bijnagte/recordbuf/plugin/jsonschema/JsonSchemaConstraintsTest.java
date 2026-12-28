package bijnagte.recordbuf.plugin.jsonschema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.Constraints.PatternFlag;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The mapping of {@code (recordbuf.constraints)} to JSON Schema keywords: what is emitted per field
 * shape, and what is dropped because JSON Schema has no faithful equivalent.
 */
class JsonSchemaConstraintsTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private static ObjectNode string(Constraints c) {
    ObjectNode node = MAPPER.createObjectNode();
    node.put("type", "string");
    JsonSchemaConstraints.applyToString(c, node);
    return node;
  }

  private static ObjectNode number(
      Constraints c, @Nullable Long impliedMin, @Nullable Long impliedMax) {
    ObjectNode node = MAPPER.createObjectNode();
    node.put("type", "integer");
    JsonSchemaConstraints.applyToNumber(c, node, impliedMin, impliedMax);
    return node;
  }

  @Test
  void sizeOnAStringIsLengthBounds() {
    ObjectNode node = string(Constraints.builder().sizeMin(2).sizeMax(8).build());

    assertEquals(2, node.path("minLength").asInt());
    assertEquals(8, node.path("maxLength").asInt());
  }

  @Test
  void aOneSidedSizeGivesOneKeyword() {
    ObjectNode max = string(Constraints.builder().sizeMax(8).build());

    assertTrue(max.path("minLength").isMissingNode());
    assertEquals(8, max.path("maxLength").asInt());
  }

  @Test
  void sizeOnAListAndAMapIsItemAndPropertyBounds() {
    ObjectNode list = MAPPER.createObjectNode();
    JsonSchemaConstraints.applyToList(Constraints.builder().sizeMin(1).sizeMax(3).build(), list);
    ObjectNode map = MAPPER.createObjectNode();
    JsonSchemaConstraints.applyToMap(Constraints.builder().sizeMin(1).sizeMax(3).build(), map);

    assertEquals(1, list.path("minItems").asInt());
    assertEquals(3, list.path("maxItems").asInt());
    assertEquals(1, map.path("minProperties").asInt());
    assertEquals(3, map.path("maxProperties").asInt());
  }

  @Test
  void uniqueItemsIsAKeywordOfTheArray() {
    ObjectNode list = MAPPER.createObjectNode();
    JsonSchemaConstraints.applyToList(Constraints.builder().uniqueItems(true).build(), list);
    ObjectNode without = MAPPER.createObjectNode();
    JsonSchemaConstraints.applyToList(Constraints.builder().sizeMax(3).build(), without);

    assertTrue(list.path("uniqueItems").asBoolean());
    assertFalse(without.has("uniqueItems"));
  }

  @Test
  void notEmptyIsAtLeastOneOfWhateverTheFieldHolds() {
    Constraints c = Constraints.builder().notEmpty(true).build();
    ObjectNode list = MAPPER.createObjectNode();
    JsonSchemaConstraints.applyToList(c, list);
    ObjectNode map = MAPPER.createObjectNode();
    JsonSchemaConstraints.applyToMap(c, map);

    assertEquals(1, string(c).path("minLength").asInt());
    assertEquals(1, list.path("minItems").asInt());
    assertEquals(1, map.path("minProperties").asInt());
  }

  @Test
  void aLargerSizeMinimumBeatsNotEmpty() {
    ObjectNode node = string(Constraints.builder().notEmpty(true).sizeMin(4).build());

    assertEquals(4, node.path("minLength").asInt());
  }

  @Test
  void notBlankNeedsANonWhitespaceCharacter() {
    ObjectNode node = string(Constraints.builder().notBlank(true).build());

    assertEquals(1, node.path("minLength").asInt());
    assertEquals("\\S", node.path("pattern").asString());
  }

  @Test
  void notBlankAndAPatternKeepBoth() {
    ObjectNode node = string(Constraints.builder().notBlank(true).pattern("[a-z ]+").build());

    assertEquals("^(?:[a-z ]+)$", node.path("pattern").asString());
    assertEquals("\\S", node.path("allOf").path(0).path("pattern").asString());
  }

  @Test
  void minMaxAndPositiveOnANumber() {
    ObjectNode node =
        number(Constraints.builder().min(3L).max(9L).positive(true).build(), null, null);

    assertEquals(3, node.path("minimum").asLong());
    assertEquals(9, node.path("maximum").asLong());
    assertEquals(0, node.path("exclusiveMinimum").asInt());
  }

  @Test
  void aConstraintTighterThanTheTypeRangeWinsAndALooserOneDoesNot() {
    ObjectNode tighter =
        number(
            Constraints.builder().min(5L).build(),
            (long) Integer.MIN_VALUE,
            (long) Integer.MAX_VALUE);
    ObjectNode looser =
        number(
            Constraints.builder().min(-5_000_000_000L).build(),
            (long) Integer.MIN_VALUE,
            (long) Integer.MAX_VALUE);

    assertEquals(5, tighter.path("minimum").asLong());
    assertEquals(Integer.MIN_VALUE, looser.path("minimum").asLong());
    assertEquals(Integer.MAX_VALUE, looser.path("maximum").asLong());
  }

  @Test
  void emailIsAFormat() {
    assertEquals(
        "email", string(Constraints.builder().email(true).build()).path("format").asString());
  }

  @Test
  void aFlagFreePatternMatchesTheWholeValue() {
    ObjectNode node = string(Constraints.builder().pattern("[A-Z]{3}").build());

    assertEquals("^(?:[A-Z]{3})$", node.path("pattern").asString());
  }

  @Test
  void notNullNotBlankAndNotEmptyRequireAValue() {
    assertTrue(JsonSchemaConstraints.requiresValue(Constraints.builder().notNull(true).build()));
    assertTrue(JsonSchemaConstraints.requiresValue(Constraints.builder().notBlank(true).build()));
    assertTrue(JsonSchemaConstraints.requiresValue(Constraints.builder().notEmpty(true).build()));
    assertFalse(JsonSchemaConstraints.requiresValue(Constraints.builder().sizeMax(3).build()));
    assertFalse(JsonSchemaConstraints.requiresValue(null));
  }

  @Test
  void constraintsWithoutAnEquivalentAddNothing() {
    ObjectNode node = string(Constraints.builder().past(true).future(true).valid(true).build());

    assertEquals(1, node.size(), node.toString());
  }

  @Test
  void aFlaggedPatternIsDropped() {
    ObjectNode node =
        string(
            Constraints.builder()
                .pattern("abc")
                .patternFlags(List.of(PatternFlag.CASE_INSENSITIVE))
                .build());

    assertNull(node.get("pattern"));
  }

  @Test
  void aPatternWithJavaOnlySyntaxIsDropped() {
    for (String regexp :
        List.of("(?i)abc", "\\p{Alpha}+", "a++", "\\Aabc", "[a-z&&[^aeiou]]", "(?>a|ab)c")) {
      assertNull(string(Constraints.builder().pattern(regexp).build()).get("pattern"), regexp);
    }
  }

  @Test
  void aPatternWithPortableSyntaxIsKept() {
    for (String regexp :
        List.of("(?:ab)+c", "a(?=b)", "(?<year>[0-9]{4})-[0-9]{2}", "\\d{3}-\\w+")) {
      assertTrue(JsonSchemaConstraints.isEcmaCompatible(regexp), regexp);
    }
  }
}
