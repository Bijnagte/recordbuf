package bijnagte.recordbuf.fixture.sealed;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.format.ProtobufBinaryFormat;
import bijnagte.recordbuf.fixture.sealed.rec.CatCompanion;
import bijnagte.recordbuf.fixture.sealed.rec.Companion;
import bijnagte.recordbuf.fixture.sealed.rec.HoundCompanion;
import bijnagte.recordbuf.fixture.sealed.rec.LabHound;
import bijnagte.recordbuf.fixture.sealed.rec.MixedHound;
import bijnagte.recordbuf.fixture.sealed.rec.OtherCompanion;
import bijnagte.recordbuf.fixture.sealed.rec.OtherHound;
import bijnagte.recordbuf.fixture.sealed.rec.Poodle;
import bijnagte.recordbuf.fixture.sealed.rec.PoodleHound;
import bijnagte.recordbuf.json.JsonViolations;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A sealed message whose member is a sealed message itself. */
class SealedMemberTest {

  private static final JsonMapper M = JsonMapper.builder().build();
  private static final JsonMapper KEEPING =
      JsonMapper.builder().addModule(RecordbufJsonModule.keepUnknowns(unknown -> {})).build();

  private static String describe(Companion companion) {
    return switch (companion) {
      case HoundCompanion h ->
          switch (h.hound()) {
            case LabHound lab -> h.name() + " fetches " + lab.favoriteToy();
            case PoodleHound poodle -> h.name() + " has a " + poodle.haircut();
            case MixedHound mixed -> mixed.mixed();
            case OtherHound other -> h.name() + " is " + other.age();
          };
      case CatCompanion c -> c.indoor() ? "indoor" : "outdoor";
      case OtherCompanion o -> o.name();
    };
  }

  @Test
  void aSwitchInASwitchNeedsNoDefault() {
    assertEquals("Rex fetches ball", describe(SealedCases.labCompanion()));
    assertEquals(
        "x is 4", describe(HoundCompanion.builder().name("x").age(4).build()));
  }

  @Test
  void theRecordHasTheCommonFieldsOfItsMember() {
    HoundCompanion lab = SealedCases.labCompanion();

    assertEquals(3, lab.age());
    assertEquals(lab.hound().breed(), lab.breed());
  }

  @Test
  void theBuilderChangesACommonFieldAndKeepsTheBreed() {
    HoundCompanion older = SealedCases.labCompanion().toBuilder().age(9).build();

    LabHound lab = assertInstanceOf(LabHound.class, older.hound());
    assertEquals(9, lab.age());
    assertEquals("ball", lab.favoriteToy());
  }

  @Test
  void theBuilderChangesTheBreedAndKeepsTheCommonFields() {
    Poodle poodle = Poodle.builder().haircut("lion").build();

    HoundCompanion changed = SealedCases.labCompanion().toBuilder().breed(poodle).age(4).build();

    PoodleHound hound = assertInstanceOf(PoodleHound.class, changed.hound());
    assertEquals("lion", hound.haircut());
    assertEquals(4, hound.age());
    assertEquals("Rex", changed.name());
    assertInstanceOf(
        OtherHound.class, changed.toBuilder().breed(null).build().hound());
  }

  @Test
  void unknownFieldsStayAtTheirLevel() throws Exception {
    // name; hound { age; lab { favorite_toy, 77: 5 }, 50: 1 }; 60: 2
    byte[] bytes = {
      10, 1, 'R', 18, 15, 8, 3, 18, 8, 10, 3, 'b', 'a', 'l', (byte) 232, 4, 5, (byte) 144, 3, 1,
      (byte) 224, 3, 2
    };
    ProtobufBinaryFormat wire = new ProtobufBinaryFormat();

    HoundCompanion read =
        assertInstanceOf(HoundCompanion.class, wire.deserialize(bytes, Companion.class));

    LabHound lab = assertInstanceOf(LabHound.class, read.hound());
    assertEquals("bal", lab.favoriteToy());
    assertTrue(!read.unknownFields().isEmpty());
    assertTrue(!lab.unknownFields().isEmpty());
    assertTrue(!lab.lab().unknownFields().isEmpty());
    assertArrayEquals(bytes, wire.serialize(read));
  }

  @Test
  void jsonIsFlatWithTwoDiscriminators() {
    String json =
        "{\"name\":\"Rex\",\"kind\":\"hound\",\"age\":3,\"breed\":\"lab\","
            + "\"favoriteToy\":\"ball\"}";

    assertEquals(SealedCases.labCompanion(), M.readValue(json, Companion.class));
    assertEquals(M.readTree(json), M.readTree(M.writeValueAsString(SealedCases.labCompanion())));
  }

  @Test
  void eachDiscriminatorIsNeeded() {
    assertFails("{\"kind\":\"hound\",\"favoriteToy\":\"ball\"}", "\"breed\" is missing");
    assertFails("{\"breed\":\"lab\"}", "\"kind\" is missing");
    assertFails("{\"kind\":\"hound\",\"breed\":\"wolf\"}", "unknown member \"wolf\"");
  }

  private static void assertFails(String json, String message) {
    JacksonException e =
        assertThrows(JacksonException.class, () -> M.readValue(json, Companion.class));
    assertTrue(String.valueOf(JsonViolations.translate(e).getMessage()).contains(message));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"kind\":\"hound\",\"breed\":\"wolf\",\"wild\":true}",
        "{\"kind\":\"hound\",\"breed\":\"lab\",\"haircut\":\"x\",\"y\":1}",
        "{\"kind\":\"hound\",\"favoriteToy\":\"ball\"}",
        "{\"kind\":\"wolf\",\"breed\":\"lab\"}"
      })
  void aServiceThatPassesJsonOnLosesNothing(String json) {
    Companion companion = KEEPING.readValue(json, Companion.class);

    JsonNode written = KEEPING.readTree(KEEPING.writeValueAsString(companion));
    JsonNode sent = KEEPING.readTree(json);
    sent.propertyNames()
        .forEach(name -> assertEquals(sent.get(name), written.get(name), written::toString));
    assertEquals(companion, KEEPING.readValue(written.toString(), Companion.class));
  }

  @Test
  void anUnknownBreedIsTheOtherHound() {
    HoundCompanion companion =
        assertInstanceOf(
            HoundCompanion.class,
            KEEPING.readValue("{\"kind\":\"hound\",\"breed\":\"wolf\"}", Companion.class));

    OtherHound hound = assertInstanceOf(OtherHound.class, companion.hound());
    assertEquals("wolf", Objects.requireNonNull(hound.breedUnrecognized()).value());
    assertEquals(Map.of(), companion.jsonExtras());
  }
}
