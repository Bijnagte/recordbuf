package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.all.rec.Enums;
import bijnagte.recordbuf.fixture.all.rec.Flavor;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * The alias enum {@link Flavor}, whose {@code foo} and {@code FOO} share a number: the Jackson
 * reading of the alias and the constants the record enum keeps, which {@code EnumAliasJacksonTest}
 * asserted over the {@code enumalias} family.
 */
class AllCasesEnumsTest {

  private static final JsonMapper M = new JsonMapper();

  @Test
  void aliasAndCanonicalSpellingReadTheSameConstant() {
    assertEquals(Flavor.FOO, M.readValue("\"foo\"", Flavor.class));
    assertEquals(Flavor.FOO, M.readValue("\"FOO\"", Flavor.class));
  }

  @Test
  void mergedConstantWritesItsCanonicalSpelling() {
    assertEquals("\"FOO\"", M.writeValueAsString(Flavor.FOO));
  }

  @Test
  void aliasInARecordReadsThroughBothEnumShapes() {
    Enums read = M.readValue("{\"flavor\":\"foo\",\"flavors\":[\"foo\",\"BAR\"]}", Enums.class);

    assertEquals(Flavor.FOO, read.flavor());
    assertEquals(List.of(Flavor.FOO, Flavor.BAR), read.flavors());
  }

  @Test
  void mergedConstantsKeepTheProtoNumbers() {
    assertEquals(
        List.of("FLAVOR_ZERO", "FOO", "BAR"),
        Arrays.stream(Flavor.values()).map(Enum::name).toList(),
        "foo and FOO share one constant");
    assertEquals(1, Flavor.FOO.getNumber());
    assertEquals(Flavor.FOO, Flavor.forNumber(1));
  }
}
