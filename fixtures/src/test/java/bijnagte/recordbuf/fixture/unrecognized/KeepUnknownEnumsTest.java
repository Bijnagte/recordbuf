package bijnagte.recordbuf.fixture.unrecognized;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.unrecognized.rec.Graded;
import bijnagte.recordbuf.fixture.unrecognized.rec.Level;
import bijnagte.recordbuf.fixture.unrecognized.rec.Levels;
import bijnagte.recordbuf.fixture.unrecognized.rec.Report;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import bijnagte.recordbuf.runtime.UnrecognizedEnum;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Enum values the schema does not know in a service that passes JSON on: a mapper with {@code
 * keepUnknownEnums} reads them, reports them and writes them back.
 */
class KeepUnknownEnumsTest {

  private static final JsonMapper STRICT = JsonMapper.builder().build();

  private final List<UnrecognizedEnum> reported = new ArrayList<>();
  private final JsonMapper mapper =
      JsonMapper.builder().addModule(RecordbufJsonModule.keepUnknownEnums(reported::add)).build();

  @Test
  void aSingularNameReadsAsTheDefaultAndIsWrittenBack() {
    Levels levels = mapper.readValue("{\"level\":\"NEW\",\"maybe\":\"NEWER\"}", Levels.class);

    assertEquals(Level.LEVEL_UNSET, levels.level());
    assertNull(levels.maybe());
    assertEquals("level = NEW", String.valueOf(levels.levelUnrecognized_()));
    assertEquals("maybe = NEWER", String.valueOf(levels.maybeUnrecognized()));
    JsonNode written = write(levels);
    assertEquals("NEW", written.get("level").asString());
    assertEquals("NEWER", written.get("maybe").asString());
  }

  @Test
  void aListLeavesTheNameOutAndWritesItLast() {
    Levels levels =
        mapper.readValue(
            "{\"all\":[\"NEW\",\"LEVEL_LOW\",\"NEWER\",\"LEVEL_UNSET\"]}", Levels.class);

    assertEquals(List.of(Level.LEVEL_LOW, Level.LEVEL_UNSET), levels.all());
    assertEquals(
        List.of("NEW", "NEWER"),
        levels.allUnrecognized().stream().map(UnrecognizedEnum::value).toList());
    assertEquals(
        "[\"LEVEL_LOW\",\"LEVEL_UNSET\",\"NEW\",\"NEWER\"]", write(levels).get("all").toString());
  }

  @Test
  void aMapKeepsTheKey() {
    String id = "2d7eec83-fbc0-4d95-a5f6-fcdea0c49bca";
    Levels levels =
        mapper.readValue(
            "{\"byName\":{\"a\":\"LEVEL_LOW\",\"b\":\"NEW\"},\"byId\":{\"-5\":\"NEW\"},"
                + "\"byFlag\":{\"true\":\"NEW\"},\"byUuid\":{\"%s\":\"NEW\"}}".formatted(id),
            Levels.class);

    assertEquals(Map.of("a", Level.LEVEL_LOW, "b", Level.LEVEL_UNSET), levels.byName());
    assertEquals("byName[b] = NEW", String.valueOf(levels.byNameUnrecognized().get("b")));
    assertEquals("NEW", Objects.requireNonNull(levels.byIdUnrecognized().get(-5L)).value());
    JsonNode written = write(levels);
    assertEquals("{\"a\":\"LEVEL_LOW\",\"b\":\"NEW\"}", written.get("byName").toString());
    assertEquals("{\"-5\":\"NEW\"}", written.get("byId").toString());
    assertEquals("{\"true\":\"NEW\"}", written.get("byFlag").toString());
    assertEquals("{\"" + id + "\":\"NEW\"}", written.get("byUuid").toString());
  }

  @Test
  void aOneofMemberIsNotSetAndIsWrittenBackWithItsDiscriminator() {
    Levels levels =
        mapper.readValue("{\"choice\":\"picked\",\"picked\":\"NEW\"}", Levels.class);

    assertNull(levels.choice());
    assertEquals("picked = NEW", String.valueOf(levels.pickedUnrecognized()));
    JsonNode written = write(levels);
    assertEquals("NEW", written.get("picked").asString());
    assertEquals("picked", written.get("choice").asString());
    assertEquals(levels, mapper.readValue(written.toString(), Levels.class));
  }

  @Test
  void aFlattenedViewKeepsItsNames() {
    Graded graded =
        mapper.readValue(
            "{\"id\":\"x\",\"grade\":\"NEW\",\"past\":[\"NEW\",\"LEVEL_LOW\"]}", Graded.class);

    assertEquals("grade = NEW", String.valueOf(graded.data().gradeUnrecognized()));
    assertEquals(List.of(Level.LEVEL_LOW), graded.past());
    assertEquals(
        List.of("data.grade = NEW", "data.past = NEW"),
        graded.unrecognizedEnums().stream().map(Object::toString).toList());
    JsonNode written = write(graded);
    assertEquals("NEW", written.get("grade").asString());
    assertEquals("[\"LEVEL_LOW\",\"NEW\"]", written.get("past").toString());
  }

  @Test
  void theHandlerSeesEachValueWithItsPathInTheDocument() {
    String json =
        "{\"main\":{\"level\":\"NEW\"},\"parts\":[{},{\"all\":[\"LEVEL_LOW\",\"NEW\"]}],"
            + "\"named\":{\"k\":{\"byName\":{\"b\":99}}},\"gapped\":1}";
    Report report = mapper.readValue(json, Report.class);

    assertEquals(
        List.of(
            "main.level = NEW", "parts[1].all[1] = NEW", "named[k].byName[b] = 99", "gapped = 1"),
        reported.stream().map(Object::toString).toList());
    assertEquals(
        List.of("main.level = NEW", "parts[1].all = NEW", "named[k].byName[b] = 99", "gapped = 1"),
        report.unrecognizedEnums().stream().map(Object::toString).toList());
    JsonNode written = write(report);
    assertEquals("NEW", written.at("/main/level").asString());
    assertEquals("NEW", written.at("/parts/1/all/1").asString());
    assertEquals(99, written.at("/named/k/byName/b").asInt());
    assertEquals(1, written.at("/gapped").asInt());
  }

  @Test
  void whatTheHandlerThrowsFailsTheRead() {
    JsonMapper rejecting =
        JsonMapper.builder()
            .addModule(
                RecordbufJsonModule.keepUnknownEnums(
                    e -> {
                      throw new IllegalArgumentException(e.message());
                    }))
            .build();

    Exception e =
        assertThrows(
            Exception.class, () -> rejecting.readValue("{\"level\":\"NEW\"}", Levels.class));
    assertTrue(String.valueOf(e.getMessage()).contains("unknown value \"NEW\""), e::toString);
  }

  @Test
  void settingTheFieldReplacesTheName() {
    Levels read =
        mapper.readValue(
            "{\"level\":\"NEW\",\"picked\":\"NEW\",\"byName\":{\"a\":\"NEW\",\"b\":\"NEW\"}}",
            Levels.class);

    Levels changed =
        read.toBuilder()
            .level(Level.LEVEL_UNSET)
            .choice(Level.LEVEL_LOW)
            .byName(Map.of("a", Level.LEVEL_HIGH))
            .build();

    assertEquals(List.of(), changed.unrecognizedEnums());
  }

  @Test
  void aNameCannotBeWrittenToTheWireUntilItIsDropped() throws Exception {
    Report report =
        mapper.readValue(
            "{\"main\":{\"level\":\"NEW\",\"maybe\":99},\"parts\":[{\"level\":\"NEW\"}]}",
            Report.class);

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> toWire(report));
    assertTrue(String.valueOf(e.getMessage()).contains("\"NEW\" of level"), e::toString);

    Report sendable = report.withoutUnrecognizedNames();
    assertEquals(
        List.of("main.maybe = 99"),
        sendable.unrecognizedEnums().stream().map(Object::toString).toList());
    toWire(sendable);
    assertSame(sendable, sendable.withoutUnrecognizedNames());
  }

  @Test
  void theOwnersCheckRejectsNamesToo() {
    Levels levels = mapper.readValue("{\"level\":\"NEW\"}", Levels.class);

    RecordViolationException e =
        assertThrows(RecordViolationException.class, levels::requireRecognizedEnums);
    assertTrue(
        String.valueOf(e.getMessage())
            .contains("level: unknown value \"NEW\", expected one of LEVEL_UNSET"),
        e::toString);
  }

  @Test
  void otherErrorsAndOtherMappersAreUnchanged() {
    assertThrows(JacksonException.class, () -> mapper.readValue("{\"level\":{}}", Levels.class));
    assertThrows(JacksonException.class, () -> mapper.readValue("{\"level\":true}", Levels.class));
    assertThrows(
        JacksonException.class, () -> STRICT.readValue("{\"level\":\"NEW\"}", Levels.class));
    Levels known = Levels.builder().level(Level.LEVEL_LOW).all(List.of(Level.LEVEL_HIGH)).build();
    assertEquals(STRICT.writeValueAsString(known), mapper.writeValueAsString(known));
    assertEquals(List.of(), reported);
  }

  /** Writes with the codec, or in native mode, which has none, through {@code Interop}. */
  private static void toWire(Report report) throws Exception {
    try {
      for (Class<?> nested : Report.class.getDeclaredClasses()) {
        if (nested.getSimpleName().equals("Interop")) {
          nested.getMethod("to", Report.class).invoke(null, report);
        }
      }
      for (Method method : Report.class.getMethods()) {
        if (method.getName().equals("toByteArray")) {
          method.invoke(report);
        }
      }
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof RuntimeException cause) {
        throw cause;
      }
      throw e;
    }
  }

  private JsonNode write(Object record) {
    return STRICT.readTree(mapper.writeValueAsString(record));
  }
}
