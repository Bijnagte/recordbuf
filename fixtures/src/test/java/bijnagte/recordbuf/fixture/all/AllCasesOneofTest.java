package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import tools.jackson.databind.cfg.PackageVersion;
import tools.jackson.core.Version;
import java.util.ArrayList;
import bijnagte.recordbuf.fixture.all.rec.Happening;
import bijnagte.recordbuf.fixture.all.rec.Hue;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.all.rec.Selection;
import bijnagte.recordbuf.fixture.all.rec.Selection.Choice.NameValue;
import bijnagte.recordbuf.json.JsonFieldMaskFilter;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.Unwrapable;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The oneof checks that are not goldens, over {@link Selection} and {@link Happening}: the unwrap
 * of a member value, which has no golden shape, and the flat Jackson rendering of a oneof (the set
 * member under its JSON name plus a discriminator), which {@code OneofRoundTripTest} and {@code
 * JacksonOneofRoundTripTest} asserted over {@code Compat} and {@code Event}.
 */
class AllCasesOneofTest {

  /**
   * Jackson 3.2 and later skip the discriminator of a oneof whose component is ignored, see
   * docs/known-findings.md. {@code compatTest} runs this on such versions.
   */
  private static final boolean READS_DISCRIMINATOR =
      PackageVersion.VERSION.compareTo(
              new Version(3, 2, 0, "SNAPSHOT", null, null))
          < 0;

  private static final JsonMapper M = new JsonMapper();

  private static Selection selection(Selection.Choice choice) {
    return Selection.builder().choice(choice).build();
  }

  private static void assertRoundTrip(Object record) throws Exception {
    assertEquals(record, M.readValue(M.writeValueAsString(record), record.getClass()));
  }

  @Test
  void unwrapableValueForScalar() {
    Selection record = selection(new NameValue("hello"));

    assertTrue(record.choice() instanceof Unwrapable<?>);
    assertEquals("hello", ((Unwrapable<?>) record.choice()).value());
  }

  @Test
  void unwrapableValueForMessageMember() {
    Part part = Part.builder().id(7).name("seven").build();
    Selection record = selection(part);

    // Part is an identity subtype of Choice: not Unwrapable, the oneof member IS the value.
    assertSame(part, record.choice());
    assertFalse(record.choice() instanceof Unwrapable<?>);
  }

  @Test
  void eachMemberRoundTripsThroughThePlainMapper() throws Exception {
    assertRoundTrip(selection(new NameValue("blue")));
    assertRoundTrip(selection(new Selection.Choice.CountValue(3)));
    assertRoundTrip(selection(Part.builder().id(1).name("t").build()));
    assertRoundTrip(selection(Hue.HUE_RED));
    assertRoundTrip(Selection.builder().build());
  }

  @Test
  void overriddenDiscriminatorAndPairedMembersRoundTripThroughThePlainMapper() throws Exception {
    assertRoundTrip(OneofCases.happeningAt());
    assertRoundTrip(OneofCases.happeningBlob());
  }

  @Test
  void theDiscriminatorIsOptionalOnRead() {
    Selection back = M.readValue("{\"count\":5}", Selection.class);

    assertEquals(new Selection.Choice.CountValue(5), back.choice());
  }

  @Test
  void unknownPropertiesAreRetainedNextToTheOneof() {
    Selection back =
        M.readValue("{\"name\":\"blue\",\"choice\":\"name\",\"x\":1}", Selection.class);

    assertEquals(new NameValue("blue"), back.choice());
    assertEquals(M.readTree("1"), back.jsonExtras().get("x"));
    assertTrue(M.writeValueAsString(back).contains("\"x\":1"));
  }

  @Test
  void malformedOneofJsonFails() {
    List<String> malformed = new ArrayList<>();
    malformed.add("{\"name\":\"blue\",\"count\":1}"); // two members
    if (READS_DISCRIMINATOR) {
      malformed.add("{\"name\":\"blue\",\"choice\":\"count\"}"); // it names another member
      malformed.add("{\"choice\":\"name\"}"); // it names a member that is not there
      malformed.add("{\"name\":\"blue\",\"choice\":\"shade\"}"); // it names no member
    }
    for (String json : malformed) {
      JacksonException e =
          assertThrows(JacksonException.class, () -> M.readValue(json, Selection.class), json);
      assertTrue(String.valueOf(e.getMessage()).contains("oneof choice"), e.getMessage());
    }
  }

  @Test
  void nullMemberValuesAreAbsent() {
    Selection back = M.readValue("{\"name\":null}", Selection.class);

    assertNull(back.choice());
    assertInstanceOf(Selection.class, back);
  }

  /** Masking a oneof member keeps it without the discriminator, which is optional on read. */
  @Test
  void aMaskedOneofMemberReadsBackWithoutItsDiscriminator() {
    Selection selection = selection(new NameValue("blue"));

    JsonNode projected = JsonFieldMaskFilter.filter(M.valueToTree(selection), FieldMask.of("name"));

    assertEquals(M.readTree("{\"name\":\"blue\"}"), projected);
    assertEquals(selection, M.treeToValue(projected, Selection.class));
  }
}
