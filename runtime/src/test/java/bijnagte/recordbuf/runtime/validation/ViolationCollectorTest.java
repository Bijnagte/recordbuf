package bijnagte.recordbuf.runtime.validation;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.ValidationException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/** The {@link ViolationCollector} API: accumulation, the reported maximum, nesting and paths. */
class ViolationCollectorTest {

  record Sample(String name) {}

  record Inner(String id) {}

  private static RecordViolationException thrown(ViolationCollector collector) {
    return assertThrows(
        RecordViolationException.class, () -> ViolationCollector.throwIfAny(collector));
  }

  @Test
  void throwIfAnyOfNullDoesNothing() {
    assertDoesNotThrow(() -> ViolationCollector.throwIfAny(null));
  }

  @Test
  void notNullViolationsAreReportedInInsertionOrder() {
    ViolationCollector c = ViolationCollector.notNull(null, Sample.class, "a");
    c = ViolationCollector.notNull(c, Sample.class, "b");

    RecordViolationException e = thrown(c);

    assertInstanceOf(ConstraintViolationException.class, e);
    assertEquals(2, e.getConstraintViolations().size());
    List<ConstraintViolation<?>> violations = new ArrayList<>(e.getConstraintViolations());
    assertEquals(
        List.of("a", "b"), violations.stream().map(v -> v.getPropertyPath().toString()).toList());
    for (ConstraintViolation<?> v : violations) {
      assertEquals("must not be null", v.getMessage());
      assertEquals("{jakarta.validation.constraints.NotNull.message}", v.getMessageTemplate());
      assertSame(Sample.class, v.getRootBeanClass());
      assertNull(v.getRootBean());
      assertNull(v.getInvalidValue());
    }
    assertSame(Sample.class, e.recordClass());
    assertEquals(2, e.totalViolations());
    assertFalse(e.truncated());
    String message = Objects.requireNonNull(e.getMessage());
    assertTrue(message.startsWith("2 constraint violations on Sample"), message);
    assertTrue(message.contains("a: must not be null; b: must not be null"), message);
  }

  @Test
  void violationsBeyondTheMaximumAreCountedButNotReported() {
    int extra = 5;
    ViolationCollector c = ViolationCollector.notNull(null, Sample.class, "name");
    for (int i = 1; i < ViolationCollector.MAX_VIOLATIONS + extra; i++) {
      c = ViolationCollector.notNull(c, Sample.class, "name");
    }

    RecordViolationException e = thrown(c);

    assertEquals(ViolationCollector.MAX_VIOLATIONS, e.getConstraintViolations().size());
    assertEquals(ViolationCollector.MAX_VIOLATIONS + extra, e.totalViolations());
    assertTrue(e.truncated());
    String message = Objects.requireNonNull(e.getMessage());
    assertTrue(message.contains("(first 100 reported)"), message);
  }

  @Test
  void invalidValueDetailComesFromTheCauseMessage() {
    ViolationCollector c =
        ViolationCollector.invalidValue(
            null, Sample.class, "name", "xyz", new IllegalArgumentException("bad uuid"));

    ConstraintViolation<?> v = thrown(c).getConstraintViolations().iterator().next();

    assertEquals("invalid value: bad uuid", v.getMessage());
    assertEquals(RecordViolation.INVALID_VALUE_TEMPLATE, v.getMessageTemplate());
    assertSame("xyz", v.getInvalidValue());
  }

  @Test
  void invalidValueWithoutCauseMessageHasPlainDetail() {
    ViolationCollector c =
        ViolationCollector.invalidValue(
            null, Sample.class, "name", "xyz", new IllegalArgumentException());

    ConstraintViolation<?> v = thrown(c).getConstraintViolations().iterator().next();

    assertEquals("invalid value", v.getMessage());
  }

  @Test
  void pathRendersPropertyIndexAndKeyNodes() {
    assertEquals("name", RecordPath.property("name").toString());
    assertEquals("owner.name", RecordPath.property("name").under("owner").toString());
    assertEquals("items[2].name", RecordPath.property("name").underIndex("items", 2).toString());
    assertEquals(
        "attributes[color].name",
        RecordPath.property("name").underKey("attributes", "color").toString());
    assertEquals("tags[0]", RecordPath.root().underIndex("tags", 0).toString());
    assertEquals("", RecordPath.root().toString());
  }

  @Test
  void nestedIndexReRootsInnerViolationsUnderTheListElement() {
    ViolationCollector inner = ViolationCollector.notNull(null, Inner.class, "id");
    RecordViolationException innerEx = thrown(inner);

    ViolationCollector outer =
        ViolationCollector.nestedIndex(null, Sample.class, "items", 3, innerEx);

    RecordViolationException e = thrown(outer);
    assertEquals(1, e.getConstraintViolations().size());
    ConstraintViolation<?> v = e.getConstraintViolations().iterator().next();
    assertEquals("items[3].id", v.getPropertyPath().toString());
    assertSame(Sample.class, v.getRootBeanClass());
  }

  @Test
  void nestedAndNestedKeyReRootUnderPropertyAndMapKey() {
    RecordViolationException innerEx = thrown(ViolationCollector.notNull(null, Inner.class, "id"));

    RecordViolationException nested =
        thrown(ViolationCollector.nested(null, Sample.class, "child", innerEx));
    assertEquals(
        "child.id",
        nested.getConstraintViolations().iterator().next().getPropertyPath().toString());

    RecordViolationException keyed =
        thrown(ViolationCollector.nestedKey(null, Sample.class, "m", "k", innerEx));
    assertEquals(
        "m[k].id", keyed.getConstraintViolations().iterator().next().getPropertyPath().toString());
  }

  @Test
  void nestedTruncationStillCountsTheUnreportedViolations() {
    int total = ViolationCollector.MAX_VIOLATIONS + 10;
    ViolationCollector inner = ViolationCollector.notNull(null, Inner.class, "id");
    for (int i = 1; i < total; i++) {
      inner = ViolationCollector.notNull(inner, Inner.class, "id");
    }
    RecordViolationException innerEx = thrown(inner);

    RecordViolationException outer =
        thrown(ViolationCollector.nestedIndex(null, Sample.class, "items", 0, innerEx));

    assertEquals(total, outer.totalViolations());
    assertTrue(outer.truncated());
  }

  @Test
  void pathNodesExposeNamesIndexesAndKinds() {
    RecordPath path = RecordPath.property("name").underIndex("items", 2);

    Iterator<Path.Node> nodes = path.iterator();

    Path.Node items = nodes.next();
    assertEquals("items", items.getName());
    assertFalse(items.isInIterable());
    assertEquals(ElementKind.PROPERTY, items.getKind());

    Path.Node name = nodes.next();
    assertEquals("name", name.getName());
    assertTrue(name.isInIterable());
    assertEquals(2, name.getIndex());

    assertFalse(nodes.hasNext());
  }

  @Test
  void unwrapReturnsTheViolationItselfOnlyForItsOwnType() {
    RecordViolation<Sample> violation =
        new RecordViolation<>(
            Sample.class, RecordPath.property("name"), "must not be null", "template", null);

    assertSame(violation, violation.unwrap(RecordViolation.class));
    assertThrows(ValidationException.class, () -> violation.unwrap(String.class));
  }

  @Test
  void aNullPropertyThatAlreadyReportsNestedViolationsIsNotReportedAgain() {
    // The decode of `child` failed, so its failure is reported under child.id; the constructor
    // then reports `child` itself as null. One failure, reported once.
    RecordViolationException inner = thrown(ViolationCollector.notNull(null, Inner.class, "id"));
    ViolationCollector c = ViolationCollector.nested(null, Sample.class, "child", inner);

    ViolationCollector ctor = ViolationCollector.notNull(null, Sample.class, "child");
    ctor = ViolationCollector.notNull(ctor, Sample.class, "name");
    RecordViolationException e = thrown(ViolationCollector.merge(c, Sample.class, thrown(ctor)));

    List<ConstraintViolation<?>> vs = new ArrayList<>(e.getConstraintViolations());
    assertEquals(
        List.of("child.id", "name"), vs.stream().map(v -> v.getPropertyPath().toString()).toList());
    assertEquals(2, e.totalViolations());
    assertFalse(e.truncated());
  }

  @Test
  void aNullViolationRecordedBeforeItsNestedViolationsIsKept() {
    // Generated code records the nested violations before the constructor's null (the decode
    // arms run first); a null recorded before them is kept.
    ViolationCollector c = ViolationCollector.notNull(null, Sample.class, "child");
    RecordViolationException inner = thrown(ViolationCollector.notNull(null, Inner.class, "id"));
    RecordViolationException e = thrown(ViolationCollector.nested(c, Sample.class, "child", inner));

    assertEquals(2, e.totalViolations());
    assertFalse(e.truncated());
  }
}
