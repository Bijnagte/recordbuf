package bijnagte.recordbuf.fixture.editions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.legacy.Required.Inner;
import bijnagte.recordbuf.fixture.legacy.rec.Closed;
import bijnagte.recordbuf.fixture.legacy.rec.ClosedEnums;
import bijnagte.recordbuf.fixture.legacy.rec.Defaults;
import bijnagte.recordbuf.fixture.legacy.rec.HoldsRequired;
import bijnagte.recordbuf.fixture.legacy.rec.LimitData;
import bijnagte.recordbuf.fixture.legacy.rec.Limited;
import bijnagte.recordbuf.fixture.legacy.rec.Required;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Required fields, declared defaults and closed enums, with protobuf-java as the reference. */
class LegacySettingsTest {

  /** Acceptance example 3 of the editions plan. */
  @Test
  void aDeclaredDefaultIsOfferedAndNotFilledIn() throws Exception {
    var reference = bijnagte.recordbuf.fixture.legacy.Defaults.newBuilder().build();
    Defaults unset = Defaults.Interop.from(reference);

    assertNull(unset.retries());
    assertEquals(3, unset.retriesOrDefault_());
    assertEquals(0, Defaults.Interop.to(unset).getSerializedSize());

    Defaults set = Defaults.builder().retries(5).build();
    assertEquals(5, set.retriesOrDefault_());
    assertTrue(Defaults.Interop.to(Defaults.builder().retries(3).build()).hasRetries());
  }

  @Test
  void everyDefaultIsWhatProtobufJavaReturnsForAnUnsetField() {
    var reference = bijnagte.recordbuf.fixture.legacy.Defaults.getDefaultInstance();
    Defaults unset = Defaults.builder().build();

    assertEquals(reference.getRetries(), unset.retriesOrDefault_());
    assertEquals(reference.getLow(), unset.lowOrDefault());
    assertEquals(reference.getHigh(), unset.highOrDefault());
    assertEquals(reference.getBits(), unset.bitsOrDefault());
    assertEquals(reference.getRatio(), unset.ratioOrDefault());
    assertEquals(reference.getNotANumber(), unset.notANumberOrDefault());
    assertEquals(reference.getEndless(), unset.endlessOrDefault());
    assertEquals(reference.getBelow(), unset.belowOrDefault());
    assertEquals(reference.getTiny(), unset.tinyOrDefault());
    assertEquals(reference.getOn(), unset.onOrDefault());
    assertEquals(reference.getText(), unset.textOrDefault());
    assertEquals(
        Arrays.toString(reference.getRaw().toByteArray()),
        Arrays.toString(unset.rawOrDefault().toByteArray()));
    assertEquals(reference.getClosed().getNumber(), unset.closedOrDefault().getNumber());
    assertEquals(reference.getOpen().getNumber(), unset.openOrDefault().getNumber());
    assertEquals(reference.getFromOne().getNumber(), unset.fromOneOrDefault().getNumber());
    assertEquals(UUID.fromString(reference.getId()), unset.idOrDefault());
    assertEquals(reference.getNumber(), unset.numberOrDefault());
    assertEquals(reference.getPicked().getNumber(), unset.pickedOrDefault().getNumber());
  }

  @Test
  void aOneofMemberHasItsDefaultUntilItIsSet() {
    Defaults number =
        Defaults.builder().choice(new Defaults.Choice.NumberValue(9)).build();

    assertEquals(9, number.numberOrDefault());
    assertEquals(Closed.CLOSED_ONE, number.pickedOrDefault());
  }

  @Test
  void aMessageOffersTheDefaultsOfItsFlattenedViews() {
    Limited unset = Limited.builder().data(LimitData.builder().build()).build();
    assertEquals(10, unset.limitOrDefault());
    assertEquals(Closed.CLOSED_ONE, unset.levelOrDefault());
    assertNull(unset.more());
    assertEquals("none", unset.labelOrDefault());

    Limited set = unset.toBuilder().limit(1).label("l").build();
    assertEquals(1, set.limitOrDefault());
    assertEquals("l", set.labelOrDefault());
  }

  @Test
  void onlyAFieldWithADefaultHasTheAccessor() {
    assertThrows(
        NoSuchMethodException.class, () -> Defaults.class.getMethod("undeclaredOrDefault"));
  }

  @Test
  void theJsonMetadataHasTheDefault() throws IOException {
    JsonProperty retries =
        Objects.requireNonNull(
            component("retries").getAnnotation(JsonProperty.class), "no annotation");
    assertEquals("retries", retries.value());
    assertEquals("3", retries.defaultValue());

    JsonNode properties = schema().at("/$defs/DefaultsInput/properties");
    assertEquals(3, properties.at("/retries/default").asInt());
    // As the JSON has it, which writes a uint64 as the Java long.
    assertEquals(-1, properties.at("/high/default").asLong());
    assertEquals("NaN", properties.at("/notANumber/default").asString());
    assertEquals("Infinity", properties.at("/endless/default").asString());
    assertEquals("AP9h", properties.at("/raw/default").asString());
    assertEquals("CLOSED_TWO", properties.at("/closed/default").asString());
    assertTrue(properties.at("/undeclared/default").isMissingNode());
    assertTrue(schema().at("/$defs/Defaults/properties/retries/default").isMissingNode());
  }

  /** Acceptance example 4 of the editions plan. */
  @Test
  void everyMissingRequiredFieldIsReported() {
    var partial =
        bijnagte.recordbuf.fixture.legacy.Required.newBuilder()
            .setCount(1)
            .setInner(Inner.newBuilder().setName("n"))
            .setFlag(true)
            .buildPartial();

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> Required.Interop.from(partial));

    assertEquals(
        List.of("id", "kind", "data"),
        e.getConstraintViolations().stream().map(v -> v.getPropertyPath().toString()).toList());
  }

  @Test
  void aRequiredFieldIsMissingInTheBuilderAndInJsonToo() {
    assertThrows(RecordViolationException.class, () -> Required.builder().id("x").build());
    assertThrows(
        Exception.class,
        () -> JsonMapper.builder().build().readValue("{\"id\":\"x\"}", Required.class));
    assertThrows(
        RecordViolationException.class,
        () ->
            HoldsRequired.Interop.from(
                bijnagte.recordbuf.fixture.legacy.HoldsRequired.newBuilder()
                    .addMany(Inner.newBuilder().buildPartial())
                    .buildPartial()));
  }

  @Test
  void anEnumWithoutAZeroConstantIsNullUntilItIsSet() {
    assertNull(ClosedEnums.builder().build().fromOne());
    assertEquals(
        1, bijnagte.recordbuf.fixture.legacy.ClosedEnums.getDefaultInstance().getFromOne().getNumber());
  }

  /** The number 99 is no value of the field, so {@code Interop} leaves it where it was. */
  @Test
  void unknownNumbersOfAClosedEnumGoThroughInterop() throws Exception {
    byte[] message = {
      0x08, 1, 0x08, 99, // one: CLOSED_ONE, then 99
      0x10, 2, 0x10, 98, // many: CLOSED_TWO, 98
      0x1a, 5, 0x0a, 1, 'a', 0x10, 1, // by_name: a -> CLOSED_ONE
      0x1a, 5, 0x0a, 1, 'b', 0x10, 97 // by_name: b -> 97
    };
    var reference = bijnagte.recordbuf.fixture.legacy.ClosedEnums.parseFrom(message);

    ClosedEnums record = ClosedEnums.Interop.from(reference);

    assertEquals(Closed.CLOSED_ONE, record.one());
    assertEquals("one = 99", String.valueOf(record.oneUnrecognized()));
    assertEquals(List.of(Closed.CLOSED_TWO), record.many());
    assertEquals(Map.of("a", Closed.CLOSED_ONE, "b", Closed.CLOSED_ZERO), record.byName());
    assertEquals("byName[b] = 97", String.valueOf(record.byNameUnrecognized().get("b")));
    assertEquals(reference, ClosedEnums.Interop.to(record));
    assertNull(record.toBuilder().one(Closed.CLOSED_TWO).build().oneUnrecognized());
  }

  private static Method component(String name) {
    return Arrays.stream(Defaults.class.getRecordComponents())
        .filter(c -> c.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getAccessor();
  }

  private static JsonNode schema() throws IOException {
    String name = "/jsonschema/bijnagte/recordbuf/fixture/legacy/rec/legacy_settings.schema.json";
    try (InputStream in =
        Objects.requireNonNull(LegacySettingsTest.class.getResourceAsStream(name), name)) {
      return JsonMapper.builder().build().readTree(in);
    }
  }
}
