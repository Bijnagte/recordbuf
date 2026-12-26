package bijnagte.recordbuf.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/** {@link InlineOneof} on a record written by hand in the shape the generator gives it. */
class InlineOneofTest {

  private static final JsonMapper M = new JsonMapper();

  /** The oneof of {@link Pet}. */
  public sealed interface Kind {}

  /** An inline member. Its {@code size} is a number. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Dog(
      @JsonProperty("breed") @Nullable String breed,
      @JsonProperty("size") @Nullable Integer size,
      @JsonIgnore @JsonAnyGetter @JsonAnySetter Map<String, JsonNode> jsonExtras)
      implements Kind {
    public Dog {
      jsonExtras = jsonExtras == null ? new LinkedHashMap<>() : jsonExtras;
    }

    @JsonCreator
    static Dog fromJson(
        @JsonProperty("breed") @Nullable String breed,
        @JsonProperty("size") @Nullable Integer size) {
      return new Dog(breed, size, new LinkedHashMap<>());
    }
  }

  /** An inline member. Its {@code size} is text. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Cat(
      @JsonProperty("indoor") @Nullable Boolean indoor, @JsonProperty("size") @Nullable String size)
      implements Kind {}

  /** An inline member with a field of its own name. */
  public record Text(@JsonProperty("text") String text) implements Kind {}

  /** A member with its own property. */
  public record Sku(String value) implements Kind {}

  /** The parent. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  @JsonIgnoreProperties({"kind$"})
  public record Pet(
      @JsonProperty("name") String name,
      @JsonIgnore(false) @JsonProperty("kind$") @Nullable Kind kind,
      @JsonIgnore @JsonAnyGetter @JsonAnySetter Map<String, JsonNode> jsonExtras) {

    private static final InlineOneof.Members KIND_MEMBERS =
        InlineOneof.members("kind", "kind")
            .inline("dog", "breed", "size")
            .inline("cat", "indoor", "size")
            .inline("text", "text")
            .own("sku");

    @JsonProperty("kind")
    @Nullable String kindType() {
      return switch (kind) {
        case Dog _ -> "dog";
        case Cat _ -> "cat";
        case Text _ -> "text";
        case Sku _ -> "sku";
        case null -> null;
      };
    }

    @JsonUnwrapped
    @JsonProperty("kindFields$")
    @Nullable Object kindFields() {
      return kind instanceof Sku ? null : kind;
    }

    @JsonProperty("sku")
    @Nullable String sku() {
      return kind instanceof Sku v ? v.value() : null;
    }

    @JsonCreator
    static Pet fromJson(
        @JsonProperty("name") @Nullable String name,
        @JsonProperty("kind") @InlineOneof.Discriminator({"dog", "cat", "text", "sku"})
            InlineOneof kindType,
        @JsonProperty("sku") @Nullable String sku,
        @JsonAnySetter Map<String, JsonNode> jsonExtras) {
      Kind kind =
          switch (kindType.select(KIND_MEMBERS, jsonExtras, null, null, null, sku)) {
            case 0 -> kindType.read(KIND_MEMBERS, jsonExtras, Dog.class);
            case 1 -> kindType.read(KIND_MEMBERS, jsonExtras, Cat.class);
            case 2 -> kindType.read(KIND_MEMBERS, jsonExtras, Text.class);
            case 3 -> new Sku(Objects.requireNonNull(sku));
            default -> null;
          };
      return new Pet(name == null ? "" : name, kind, jsonExtras);
    }
  }

  /** A list of parents, for paths. */
  public record Pets(@JsonProperty("pets") List<Pet> pets) {}

  private static Pet read(String json) {
    return M.readValue(json, Pet.class);
  }

  private static void assertFails(String json, String message) {
    JacksonException e = assertThrows(JacksonException.class, () -> read(json), json);
    assertTrue(String.valueOf(e.getMessage()).contains(message), e.getMessage());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"name\":\"Rex\",\"kind\":\"dog\",\"breed\":\"Lab\"}",
        "{\"kind\":\"dog\",\"breed\":\"Lab\",\"name\":\"Rex\"}",
        "{\"breed\":\"Lab\",\"name\":\"Rex\",\"kind\":\"dog\"}"
      })
  void theDiscriminatorCanBeAnywhere(String json) {
    Pet pet = read(json);

    assertEquals("Rex", pet.name());
    assertEquals(new Dog("Lab", null, new LinkedHashMap<>()), pet.kind());
    assertEquals(Map.of(), pet.jsonExtras());
    assertEquals(M.readTree(json), M.valueToTree(pet));
  }

  @Test
  void membersCanShareANameWithAnotherType() {
    assertEquals(new Cat(null, "big"), read("{\"kind\":\"cat\",\"size\":\"big\"}").kind());
    assertEquals(
        "{\"name\":\"\",\"kind\":\"cat\",\"size\":\"big\"}",
        M.writeValueAsString(new Pet("", new Cat(null, "big"), new LinkedHashMap<>())));
    assertEquals(
        new Dog(null, 3, new LinkedHashMap<>()), read("{\"kind\":\"dog\",\"size\":3}").kind());
  }

  @Test
  void aMemberCanHaveAFieldOfItsOwnName() {
    String json = "{\"name\":\"\",\"kind\":\"text\",\"text\":\"hi\"}";

    assertEquals(new Text("hi"), read(json).kind());
    assertEquals(json, M.writeValueAsString(read(json)));
    assertEquals(
        Map.of("text", M.readTree("\"hi\"")),
        read("{\"kind\":\"dog\",\"text\":\"hi\"}").jsonExtras());
  }

  @Test
  void theDiscriminatorAloneSetsAMember() {
    assertEquals(new Dog(null, null, new LinkedHashMap<>()), read("{\"kind\":\"dog\"}").kind());
  }

  @Test
  void aPropertyOfAnotherMemberIsUnknownWhateverItsType() {
    String json = "{\"name\":\"\",\"kind\":\"dog\",\"breed\":\"Lab\",\"indoor\":\"yes\"}";
    Pet pet = read(json);

    assertEquals(new Dog("Lab", null, new LinkedHashMap<>()), pet.kind());
    assertEquals(Map.of("indoor", M.readTree("\"yes\"")), pet.jsonExtras());
    assertEquals(M.readTree(json), M.valueToTree(pet));
  }

  @Test
  void aMissingDiscriminatorFailsOnlyBesideAPropertyOfAMember() {
    assertFails("{\"name\":\"Rex\",\"breed\":\"Lab\"}", "\"kind\" is missing");
    assertFails("{\"kind\":null,\"breed\":\"Lab\"}", "\"kind\" is missing");
    assertNull(read("{\"name\":\"Rex\"}").kind());
    assertNull(read("{\"name\":\"Rex\",\"kind\":null}").kind());
    assertNull(read("{\"name\":\"Rex\",\"breed\":null}").kind());
    assertNull(read("{\"name\":\"Rex\",\"other\":1}").kind());
  }

  @Test
  void aMemberWithItsOwnPropertyReadsAsBefore() {
    assertEquals(new Sku("A-1"), read("{\"sku\":\"A-1\"}").kind());
    assertEquals(new Sku("A-1"), read("{\"kind\":\"sku\",\"sku\":\"A-1\"}").kind());
    assertEquals(
        new Dog(null, null, new LinkedHashMap<>()), read("{\"kind\":\"dog\",\"sku\":null}").kind());
    assertFails("{\"kind\":\"dog\",\"sku\":\"A-1\"}", "more than one member set");
    assertFails("{\"kind\":\"sku\"}", "no member is set");
  }

  @Test
  void anUnknownDiscriminatorFailsAndNamesTheMembers() {
    assertFails("{\"kind\":\"fish\",\"scales\":true}", "expected one of [dog, cat, text, sku]");
  }

  @Test
  void anErrorInAMemberHasThePathTheClientSent() {
    JacksonException top =
        assertThrows(JacksonException.class, () -> read("{\"kind\":\"dog\",\"size\":\"three\"}"));
    assertTrue(
        String.valueOf(JsonViolations.translate(top)).contains(" size: "),
        String.valueOf(JsonViolations.translate(top)));

    JacksonException nested =
        assertThrows(
            JacksonException.class,
            () -> M.readValue("{\"pets\":[{},{\"kind\":\"dog\",\"size\":\"three\"}]}", Pets.class));
    assertTrue(
        String.valueOf(JsonViolations.translate(nested)).contains(" pets[1].size: "),
        String.valueOf(JsonViolations.translate(nested)));
  }

  @Test
  void namesFollowTheMappersCaseSetting() {
    JsonMapper anyCase =
        JsonMapper.builder().enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES).build();

    assertEquals(
        new Dog("Lab", null, new LinkedHashMap<>()),
        anyCase.readValue("{\"Kind\":\"dog\",\"Breed\":\"Lab\"}", Pet.class).kind());
  }

  @Test
  void settingTheOneofForgetsThePropertiesOfItsMembers() {
    Map<String, JsonNode> extras = new LinkedHashMap<>(read("{\"x\":1}").jsonExtras());
    extras.put("indoor", M.readTree("true"));

    Pet.KIND_MEMBERS.removeFrom(extras);

    assertEquals(Map.of("x", M.readTree("1")), extras);
  }
}
