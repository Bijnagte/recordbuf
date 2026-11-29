package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.jackson.full.rec.Full;
import bijnagte.recordbuf.fixture.jackson.full.rec.Inner;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.validation.RecordPath;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.ValidationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A generated record's violations reported inside an enclosing record, the way decode reports a bad
 * nested message: re-rooted at the outer record, under the field, list element or map entry.
 */
class NestedViolationTest {

  /** The violations a generated constructor throws for a null {@code Inner.label}. */
  private static RecordViolationException innerViolation() {
    return assertThrows(
        RecordViolationException.class, () -> new Inner(null, Map.of(), UnknownFields.empty()));
  }

  private static RecordViolationException thrown(ViolationCollector c) {
    return assertThrows(RecordViolationException.class, () -> ViolationCollector.throwIfAny(c));
  }

  private static List<String> paths(RecordViolationException e) {
    List<String> out = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      out.add(v.getPropertyPath().toString());
    }
    return out;
  }

  @Test
  void nestedUnderAFieldListElementAndMapEntry() {
    RecordViolationException inner = innerViolation();
    ViolationCollector c = ViolationCollector.nested(null, Full.class, "inner", inner);
    c = ViolationCollector.nestedIndex(c, Full.class, "inners", 2, inner);
    c = ViolationCollector.nestedKey(c, Full.class, "byName", "k", inner);

    RecordViolationException e = thrown(c);

    assertEquals(List.of("inner.label", "inners[2].label", "byName[k].label"), paths(e));
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      assertSame(Full.class, v.getRootBeanClass());
      assertEquals("must not be null", v.getMessage());
    }
    assertSame(Full.class, e.recordClass());
    assertTrue(e.getMessage().startsWith("3 constraint violations on Full"), e.getMessage());
  }

  @Test
  void nestedPathNodesCarryTheElementIndex() {
    ViolationCollector c =
        ViolationCollector.nestedIndex(null, Full.class, "inners", 4, innerViolation());
    Path path = thrown(c).getConstraintViolations().iterator().next().getPropertyPath();

    List<Path.Node> nodes = new ArrayList<>();
    path.forEach(nodes::add);
    assertEquals(2, nodes.size());
    assertEquals("inners", nodes.get(0).getName());
    assertEquals("label", nodes.get(1).getName());
    assertTrue(nodes.get(1).isInIterable());
    assertEquals(4, nodes.get(1).getIndex());
    assertEquals(ElementKind.PROPERTY, nodes.get(1).getKind());
    assertSame(nodes.get(1), nodes.get(1).as(Path.PropertyNode.class));
    assertThrows(ClassCastException.class, () -> nodes.get(1).as(Path.BeanNode.class));
  }

  @Test
  void anElementWithoutAFollowingPropertyRendersAsAnIndex() {
    assertEquals("tags[0]", RecordPath.root().underIndex("tags", 0).toString());
    assertEquals("attrs[x]", RecordPath.root().underKey("attrs", "x").toString());
    assertEquals("", RecordPath.root().toString());
    assertEquals(RecordPath.property("a").under("b"), RecordPath.property("a").under("b"));
  }

  @Test
  void anUnparseableValueNamesTheValueAndTheCause() {
    ViolationCollector c =
        ViolationCollector.invalidValue(
            null, Full.class, "name", "%%", new IllegalArgumentException("not a name"));
    c = ViolationCollector.invalidValue(c, Full.class, "blob", null, new IllegalStateException());

    RecordViolationException e = thrown(c);
    List<ConstraintViolation<?>> vs = new ArrayList<>(e.getConstraintViolations());
    assertEquals("invalid value: not a name", vs.get(0).getMessage());
    assertEquals("%%", vs.get(0).getInvalidValue());
    assertEquals("invalid value", vs.get(1).getMessage());
    assertEquals("name: invalid value: not a name", vs.get(0).toString());
  }

  @Test
  void aViolationUnwrapsOnlyToItself() {
    ConstraintViolation<?> v = innerViolation().getConstraintViolations().iterator().next();
    assertSame(v, v.unwrap(v.getClass()));
    assertThrows(ValidationException.class, () -> v.unwrap(String.class));
  }

  @Test
  void aTruncatedNestedReportKeepsItsCount() {
    ViolationCollector innerC = null;
    for (int i = 0; i < ViolationCollector.MAX_VIOLATIONS + 3; i++) {
      innerC = ViolationCollector.notNull(innerC, Inner.class, "label");
    }
    RecordViolationException inner = thrown(innerC);

    RecordViolationException e =
        thrown(ViolationCollector.nested(null, Full.class, "inner", inner));

    assertEquals(ViolationCollector.MAX_VIOLATIONS + 3, e.totalViolations());
    assertTrue(e.truncated());
  }
}
