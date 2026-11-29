package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.jackson.full.rec.Full;
import bijnagte.recordbuf.fixture.jackson.full.rec.Inner;
import bijnagte.recordbuf.fixture.jackson.off.rec.Off;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.validation.RecordViolation;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * A generated record's compact constructor rejects a null plain {@code string}/{@code bytes}
 * component with a {@link RecordViolationException}, on every construction path, while repeated
 * components and the unknown-field carrier normalize a null instead. Records under test:
 *
 * <ul>
 *   <li>{@link Inner}: jackson-enabled file, one plain string ({@code label}), no oneof.
 *   <li>{@link Full}: jackson-enabled file, two strict components ({@code name} string, {@code
 *       blob} bytes, in that order) and a repeated component ({@code chunks}).
 *   <li>{@link Off}: file with {@code recordbuf.jackson = false}, a plain string ({@code name}), a
 *       plain bytes ({@code blob}) and a repeated component ({@code chunks}).
 * </ul>
 */
class NullRejectionTest {

  private static final JsonMapper M = new JsonMapper();

  @Test
  void builderWithDefaults_buildsWithAnEmptyPlainString() {
    Inner inner = Inner.builder().build();
    Full full = Full.builder().build();
    Off off = Off.builder().build();

    assertEquals("", inner.label());
    assertEquals("", full.name());
    assertEquals("", off.name());
    assertTrue(full.blob().isEmpty());
  }

  @Test
  void constructorWithANullString_throwsOneViolationNamingTheComponent() {
    RecordViolationException e =
        assertThrows(
            RecordViolationException.class, () -> new Inner(null, null, UnknownFields.empty()));

    assertInstanceOf(ConstraintViolationException.class, e);
    assertSingleNotNullViolation(e, Inner.class, "label");
  }

  @Test
  void builderWithANullString_throwsTheSameViolation() {
    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> Inner.builder().label(null).build());

    assertSingleNotNullViolation(e, Inner.class, "label");
  }

  @Test
  void builderWithANullBytes_throwsAViolationNamingTheBytesComponent() {
    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> Full.builder().blob(null).build());

    assertSingleNotNullViolation(e, Full.class, "blob");
  }

  @Test
  void twoNullStrictComponents_areReportedTogetherInComponentOrder() {
    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> full(null, null, List.of(), null));

    assertInstanceOf(ConstraintViolationException.class, e);
    assertEquals(Full.class, e.recordClass());
    assertEquals(2, e.getConstraintViolations().size());
    assertEquals(2, e.totalViolations());
    List<String> paths = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      paths.add(v.getPropertyPath().toString());
      assertEquals(RecordViolation.NOT_NULL_MESSAGE, v.getMessage());
      assertEquals(Full.class, v.getRootBeanClass());
    }
    assertEquals(List.of("name", "blob"), paths);
  }

  @Test
  void jacksonOffRecord_rejectsANullStringTheSameWay() {
    RecordViolationException e =
        assertThrows(
            RecordViolationException.class,
            () -> new Off(null, 0, false, 0, Bytes.empty(), null, null, null, null, null, null));

    assertSingleNotNullViolation(e, Off.class, "name");
  }

  @Test
  void jacksonOffRecord_rejectsANullStringOnTheBuilderToo() {
    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> Off.builder().name(null).build());

    assertSingleNotNullViolation(e, Off.class, "name");
  }

  @Test
  void jacksonOffRecord_reportsBothNullStrictComponentsInOrder() {
    RecordViolationException e =
        assertThrows(
            RecordViolationException.class,
            () -> new Off(null, 0, false, 0, null, null, null, null, null, List.of(), null));

    List<String> paths = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      paths.add(v.getPropertyPath().toString());
    }
    assertEquals(List.of("name", "blob"), paths);
  }

  @Test
  void aNullRepeatedComponent_becomesAnEmptyList() {
    Full full = full("n", Bytes.empty(), null, UnknownFields.empty());
    Off off = new Off("n", 0, false, 0, Bytes.empty(), null, null, null, null, null, null);

    assertEquals(List.of(), full.chunks());
    assertEquals(List.of(), off.chunks());
  }

  @Test
  void aNullUnknownFields_becomesEmpty() {
    Full full = full("n", Bytes.empty(), List.of(), null);
    Off off = new Off("n", 0, false, 0, Bytes.empty(), null, null, null, null, List.of(), null);

    assertNotNull(full.unknownFields());
    assertTrue(full.unknownFields().isEmpty());
    assertTrue(off.unknownFields().isEmpty());
  }

  @Test
  void jsonNullOnAPlainString_becomesTheProto3Default() {
    Inner inner = M.readValue("{\"label\":null}", Inner.class);
    Full full = M.readValue("{\"name\":null,\"blob\":null}", Full.class);

    assertEquals("", inner.label());
    assertEquals("", full.name());
    assertTrue(full.blob().isEmpty());
  }

  @Test
  void aMissingJsonProperty_becomesTheProto3Default() {
    Inner inner = M.readValue("{}", Inner.class);
    Full full = M.readValue("{}", Full.class);

    assertEquals("", inner.label());
    assertEquals("", full.name());
    assertTrue(full.blob().isEmpty());
  }

  @Test
  void aRecordWithoutAnyOneof_declaresAJsonCreatorFromJsonFactory() throws Exception {
    for (Class<?> type : List.of(Inner.class, Full.class)) {
      Method fromJson = null;
      for (Method m : type.getDeclaredMethods()) {
        if (m.getName().equals("fromJson")) {
          fromJson = m;
        }
      }

      assertNotNull(fromJson, type + " declares fromJson");
      assertTrue(Modifier.isStatic(fromJson.getModifiers()), type + ".fromJson is static");
      assertNotNull(
          fromJson.getAnnotation(JsonCreator.class), type + ".fromJson carries @JsonCreator");
    }
  }

  @Test
  void validWireBytes_stillDecode() throws Exception {
    Full full =
        full("hello", Bytes.of(new byte[] {1, 2, 3}), List.of(Bytes.of(new byte[] {9})), null);
    Off off = Off.builder().name("hello").blob(Bytes.of(new byte[] {4, 5})).count(7).build();

    assertEquals(full, Full.fromBytes(full.toByteArray()));
    assertEquals(full, Full.FullCodec.decode(full.toByteArray()));
    assertEquals(off, Off.fromBytes(off.toByteArray()));
  }

  @Test
  void emptyWireBytes_decodeToTheDefaults() throws Exception {
    Full full = Full.fromBytes(new byte[0]);

    assertEquals("", full.name());
    assertTrue(full.blob().isEmpty());
  }

  private static Full full(
      String name, Bytes blob, List<Bytes> chunks, UnknownFields unknownFields) {
    return new Full(
        name,
        0,
        false,
        0,
        blob,
        null,
        null,
        null,
        null,
        null,
        List.of(),
        null,
        null,
        null,
        chunks,
        null,
        unknownFields);
  }

  private static void assertSingleNotNullViolation(
      RecordViolationException e, Class<?> type, String component) {
    assertEquals(type, e.recordClass());
    assertEquals(1, e.getConstraintViolations().size());
    ConstraintViolation<?> v = e.getConstraintViolations().iterator().next();
    assertEquals(component, v.getPropertyPath().toString());
    assertEquals(RecordViolation.NOT_NULL_MESSAGE, v.getMessage());
    assertEquals("must not be null", v.getMessage());
    assertEquals(RecordViolation.NOT_NULL_TEMPLATE, v.getMessageTemplate());
    assertEquals("{jakarta.validation.constraints.NotNull.message}", v.getMessageTemplate());
    assertEquals(type, v.getRootBeanClass());
  }
}
