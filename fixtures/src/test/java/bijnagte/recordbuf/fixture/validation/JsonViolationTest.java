package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.javatype.rec.FormatFields;
import bijnagte.recordbuf.fixture.validation.rec.Account;
import bijnagte.recordbuf.fixture.validation.rec.Ledger;
import bijnagte.recordbuf.json.JsonViolations;
import bijnagte.recordbuf.runtime.validation.RecordViolation;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import jakarta.validation.ConstraintViolation;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * A failed Jackson read of a generated record translates, through {@link JsonViolations}, into the
 * same {@link RecordViolationException} wire decode throws: JSON property names on the paths, the
 * record being read as the root class, and a syntax error left alone.
 */
class JsonViolationTest {

  private static final JsonMapper M = JsonMapper.builder().findAndAddModules().build();

  private static final String AT = "\"at\":\"2024-01-01T00:00:00Z\"";

  private static RecordViolationException violations(String json, Class<?> type) {
    JacksonException e = assertThrows(JacksonException.class, () -> M.readValue(json, type));
    RecordViolationException v = JsonViolations.from(e);
    assertNotNull(v, () -> "not translated: " + e);
    assertInstanceOf(RecordViolationException.class, JsonViolations.translate(e));
    return v;
  }

  private static List<String> paths(RecordViolationException e) {
    return e.getConstraintViolations().stream().map(v -> v.getPropertyPath().toString()).toList();
  }

  private static ConstraintViolation<?> only(RecordViolationException e) {
    assertEquals(1, e.getConstraintViolations().size(), e.getConstraintViolations()::toString);
    return e.getConstraintViolations().iterator().next();
  }

  @Test
  void missingNotNullFields_reportBothUnderTheirJsonNames() {
    RecordViolationException e = violations("{\"name\":\"x\"}", Account.class);

    assertEquals(List.of("born", "address"), paths(e));
    assertEquals(Account.class, e.recordClass());
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      assertEquals("must not be null", v.getMessage());
      assertEquals(RecordViolation.NOT_NULL_TEMPLATE, v.getMessageTemplate());
      assertEquals(Account.class, v.getRootBeanClass());
    }
  }

  @Test
  void explicitNullOnNotNullField_reportsThatField() {
    RecordViolationException e =
        violations("{\"born\":null,\"address\":{\"street\":\"s\"}}", Account.class);

    assertEquals(List.of("born"), paths(e));
    assertEquals("must not be null", only(e).getMessage());
  }

  @Test
  void explicitNullOnUnconstrainedField_readsAsTheDefault() {
    Account account =
        M.readValue(
            "{\"name\":null,\"born\":\"2000-01-01T00:00:00Z\",\"address\":{\"street\":\"s\"}}",
            Account.class);

    assertEquals("", account.name());
  }

  @Test
  void unparseableUuid_isOneViolationOnItsProperty() {
    RecordViolationException e = violations("{\"uid\":\"nope\"}", FormatFields.class);

    ConstraintViolation<?> v = only(e);
    assertEquals("uid", v.getPropertyPath().toString());
    assertEquals(RecordViolation.TYPE_MISMATCH_TEMPLATE, v.getMessageTemplate());
    assertEquals("nope", v.getInvalidValue());
    assertEquals(FormatFields.class, v.getRootBeanClass());
    assertEquals(FormatFields.class, e.recordClass());
  }

  @Test
  void stringWhereNumberBelongs_isATypeMismatch() {
    RecordViolationException e =
        violations(
            "{\"age\":\"abc\",\"born\":\"2000-01-01T00:00:00Z\",\"address\":{\"street\":\"s\"}}",
            Account.class);

    ConstraintViolation<?> v = only(e);
    assertEquals("age", v.getPropertyPath().toString());
    assertEquals(RecordViolation.TYPE_MISMATCH_TEMPLATE, v.getMessageTemplate());
    assertTrue(v.getMessage().startsWith("type mismatch"), v.getMessage());
    assertEquals("abc", v.getInvalidValue());
  }

  @Test
  void objectWhereStringBelongs_isATypeMismatchOnThatProperty() {
    RecordViolationException e = violations("{\"name\":{}}", Account.class);

    ConstraintViolation<?> v = only(e);
    assertEquals("name", v.getPropertyPath().toString());
    assertEquals(RecordViolation.TYPE_MISMATCH_TEMPLATE, v.getMessageTemplate());
    assertEquals(Account.class, e.recordClass());
  }

  @Test
  void unparseableTimestamp_isAnInvalidValue() {
    RecordViolationException e = violations("{\"at\":\"yesterday\"}", Ledger.class);

    ConstraintViolation<?> v = only(e);
    assertEquals("at", v.getPropertyPath().toString());
    assertEquals(RecordViolation.INVALID_VALUE_TEMPLATE, v.getMessageTemplate());
    assertTrue(v.getMessage().startsWith("invalid value"), v.getMessage());
    assertEquals(Ledger.class, e.recordClass());
  }

  @Test
  void nestedRecordMissingItsField_isReportedUnderTheProperty() {
    RecordViolationException e = violations("{" + AT + ",\"owner\":{}}", Ledger.class);

    assertEquals(List.of("owner.at"), paths(e));
    assertEquals(Ledger.class, e.recordClass());
    assertEquals(Ledger.class, only(e).getRootBeanClass());
  }

  @Test
  void listElementMissingItsField_isReportedAtItsIndex() {
    RecordViolationException e =
        violations("{" + AT + ",\"history\":[{" + AT + "},{}]}", Ledger.class);

    assertEquals(List.of("history[1].at"), paths(e));
    assertEquals(Ledger.class, e.recordClass());
  }

  @Test
  void mapEntryMissingItsField_isReportedAtItsKey() {
    RecordViolationException e = violations("{" + AT + ",\"byId\":{\"k\":{}}}", Ledger.class);

    assertEquals(List.of("byId[k].at"), paths(e));
    assertEquals(Ledger.class, e.recordClass());
  }

  @Test
  void oneofMemberMissingItsField_isReportedUnderTheMember() {
    RecordViolationException e = violations("{" + AT + ",\"chosen\":{}}", Ledger.class);

    assertEquals(List.of("chosen.at"), paths(e));
    assertEquals(Ledger.class, e.recordClass());
  }

  @Test
  void unparseableValueInAListElement_isReportedAtItsIndexAndProperty() {
    RecordViolationException e =
        violations("{" + AT + ",\"history\":[{" + AT + ",\"ref\":\"bad\"}]}", Ledger.class);

    ConstraintViolation<?> v = only(e);
    assertEquals("history[0].ref", v.getPropertyPath().toString());
    assertEquals(Ledger.class, e.recordClass());
  }

  @Test
  void syntaxError_isNotTranslated() {
    JacksonException e =
        assertThrows(JacksonException.class, () -> M.readValue("{\"name\":", Account.class));

    assertNull(JsonViolations.from(e));
    assertSame(e, JsonViolations.translate(e));
  }

  @Test
  void validDocument_reads() {
    Ledger ledger =
        M.readValue(
            "{" + AT + ",\"owner\":{" + AT + "},\"history\":[{" + AT + "}],\"label\":\"l\"}",
            Ledger.class);

    assertEquals(1, ledger.history().size());
  }
}
