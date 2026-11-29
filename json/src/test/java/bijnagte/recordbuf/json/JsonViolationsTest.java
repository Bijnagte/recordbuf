package bijnagte.recordbuf.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.runtime.validation.RecordViolation;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.ConstraintViolation;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link JsonViolations}: a failed read of hand-written records whose JSON creator rejects a value
 * translates into one {@link RecordViolationException}, its paths prefixed with where the failing
 * value sat in the document.
 */
class JsonViolationsTest {

  private static final JsonMapper M = JsonMapper.builder().build();

  /** A record whose creator reports its property {@code a} as null when it is absent. */
  record Leaf(@JsonProperty("a") String a) {
    @JsonCreator
    static Leaf of(@JsonProperty("a") String a) {
      ViolationCollector.throwIfAny(ViolationCollector.checkNotNull(null, a, Leaf.class, "a"));
      return new Leaf(a);
    }
  }

  record Holder(
      @JsonProperty("child") Leaf child,
      @JsonProperty("items") List<Leaf> items,
      @JsonProperty("byKey") Map<String, Leaf> byKey) {}

  record Counter(@JsonProperty("n") int n) {}

  record Moment(
      @JsonProperty("at") @JsonDeserialize(using = JavaTimeTemporal.InstantIsoDeserializer.class)
          Instant at) {}

  private static JacksonException failure(String json, Class<?> type) {
    return assertThrows(JacksonException.class, () -> M.readValue(json, type));
  }

  private static ConstraintViolation<?> only(RecordViolationException e) {
    assertEquals(1, e.getConstraintViolations().size(), e.getConstraintViolations()::toString);
    return e.getConstraintViolations().iterator().next();
  }

  @Test
  void creatorViolationAtTheRoot_keepsItsPathAndRecord() {
    RecordViolationException e = JsonViolations.from(failure("{}", Leaf.class));

    assertNotNull(e);
    assertEquals(Leaf.class, e.recordClass());
    ConstraintViolation<?> v = only(e);
    assertEquals("a", v.getPropertyPath().toString());
    assertEquals(RecordViolation.NOT_NULL_TEMPLATE, v.getMessageTemplate());
  }

  @Test
  void creatorViolationInANestedRecord_isPrefixedWithTheProperty() {
    RecordViolationException e = JsonViolations.from(failure("{\"child\":{}}", Holder.class));

    assertNotNull(e);
    assertEquals(Holder.class, e.recordClass());
    assertEquals("child.a", only(e).getPropertyPath().toString());
    assertEquals(Holder.class, only(e).getRootBeanClass());
  }

  @Test
  void creatorViolationInAListElement_isPrefixedWithPropertyAndIndex() {
    RecordViolationException e =
        JsonViolations.from(failure("{\"items\":[{\"a\":\"x\"},{\"a\":\"y\"},{}]}", Holder.class));

    assertNotNull(e);
    assertEquals(Holder.class, e.recordClass());
    assertEquals("items[2].a", only(e).getPropertyPath().toString());
  }

  @Test
  void creatorViolationInAMapEntry_isPrefixedWithPropertyAndKey() {
    RecordViolationException e =
        JsonViolations.from(failure("{\"byKey\":{\"j\":{\"a\":\"x\"},\"k\":{}}}", Holder.class));

    assertNotNull(e);
    assertEquals(Holder.class, e.recordClass());
    assertEquals("byKey[k].a", only(e).getPropertyPath().toString());
  }

  @Test
  void valueJacksonCannotBind_isOneTypeMismatchOnItsProperty() {
    RecordViolationException e = JsonViolations.from(failure("{\"n\":\"abc\"}", Counter.class));

    assertNotNull(e);
    ConstraintViolation<?> v = only(e);
    assertEquals("n", v.getPropertyPath().toString());
    assertEquals(RecordViolation.TYPE_MISMATCH_TEMPLATE, v.getMessageTemplate());
    assertTrue(v.getMessage().startsWith("type mismatch"), v.getMessage());
    assertEquals("abc", v.getInvalidValue());
    assertEquals(Counter.class, e.recordClass());
  }

  @Test
  void failureWithANonJacksonCause_isAnInvalidValue() {
    RecordViolationException e =
        JsonViolations.from(failure("{\"at\":\"yesterday\"}", Moment.class));

    assertNotNull(e);
    ConstraintViolation<?> v = only(e);
    assertEquals("at", v.getPropertyPath().toString());
    assertEquals(RecordViolation.INVALID_VALUE_TEMPLATE, v.getMessageTemplate());
    assertTrue(v.getMessage().startsWith("invalid value"), v.getMessage());
    assertNull(v.getInvalidValue());
    assertEquals(Moment.class, e.recordClass());
  }

  @Test
  void failureWithoutAPath_isNotTranslated() {
    JacksonException e = failure("\"x\"", Counter.class);

    assertTrue(e.getPath().isEmpty(), e.getPath()::toString);
    assertNull(JsonViolations.from(e));
    assertSame(e, JsonViolations.translate(e));
  }

  @Test
  void syntaxError_isNotTranslated() {
    JacksonException e = failure("{\"n\":", Counter.class);

    assertNull(JsonViolations.from(e));
    assertSame(e, JsonViolations.translate(e));
  }

  @Test
  void translate_returnsTheViolationsForAFieldFailure() {
    RuntimeException translated =
        JsonViolations.translate(failure("{\"n\":\"abc\"}", Counter.class));

    assertInstanceOf(RecordViolationException.class, translated);
  }
}
