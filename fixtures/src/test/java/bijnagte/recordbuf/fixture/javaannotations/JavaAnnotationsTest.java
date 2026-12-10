package bijnagte.recordbuf.fixture.javaannotations;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.javaannotations.api.Builder;
import bijnagte.recordbuf.fixture.javaannotations.api.Inner;
import bijnagte.recordbuf.fixture.javaannotations.api.Keyed;
import bijnagte.recordbuf.fixture.javaannotations.api.Kind;
import bijnagte.recordbuf.fixture.javaannotations.api.Kinds;
import bijnagte.recordbuf.fixture.javaannotations.api.Label;
import bijnagte.recordbuf.fixture.javaannotations.api.Marker;
import bijnagte.recordbuf.fixture.javaannotations.api.Shape;
import bijnagte.recordbuf.fixture.javaannotations.api.Skipped;
import bijnagte.recordbuf.fixture.javaannotations.api.Tag;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Where the annotations of {@code java_annotations.proto} land in the generated records: the
 * message's own {@code java_annotation} values on the record, {@code oneof_java_annotation} on the
 * oneof's sealed interface, {@code field_java_annotation} on the field's component, and the file's
 * {@code carrier_java_annotation} on every oneof holder, {@code jsonExtras} and {@code
 * unknownFields} component. A component annotation is also on the canonical constructor parameter
 * when its target allows a parameter. {@code AllKinds} carries a {@link Kinds} with every value
 * kind set, which the test reads back.
 */
class JavaAnnotationsTest {

  private static RecordComponent component(Class<? extends Record> record, String name) {
    return Arrays.stream(record.getRecordComponents())
        .filter(c -> c.getName().equals(name))
        .findFirst()
        .orElseThrow();
  }

  private static Parameter canonicalParameter(Class<? extends Record> record, String name) {
    Class<?>[] types =
        Arrays.stream(record.getRecordComponents())
            .map(RecordComponent::getType)
            .toArray(Class<?>[]::new);
    Constructor<?> canonical;
    try {
      canonical = record.getDeclaredConstructor(types);
    } catch (NoSuchMethodException e) {
      throw new AssertionError(e);
    }
    return Arrays.stream(canonical.getParameters())
        .filter(p -> p.getName().equals(name))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void recordCarriesItsAnnotationsAfterTheGeneratedOnesInOptionOrder() {
    List<Class<? extends Annotation>> types =
        Arrays.stream(Pet.class.getDeclaredAnnotations()).map(Annotation::annotationType).toList();

    assertEquals(List.of(JsonInclude.class, Label.class, Keyed.class), types);
    assertEquals("pet", Pet.class.getAnnotation(Label.class).value());
  }

  @Test
  void nestedAnnotationInAnElementIsKeptWithItsAtSignedText() {
    assertEquals("id@pets", Pet.class.getAnnotation(Keyed.class).key().value());
  }

  @Test
  void oneofAnnotationIsOnTheSealedInterfaceOnly() {
    assertNotNull(Pet.Kind.class.getAnnotation(Marker.class));
    assertNull(Pet.class.getAnnotation(Marker.class));
    assertNull(Pet.Kind.DogValue.class.getAnnotation(Marker.class));
  }

  @Test
  void fieldAnnotationIsOnTheComponentAndTheConstructorParameter() {
    for (String name : List.of("id", "labels")) {
      Label onComponent = component(Pet.class, name).getAnnotation(Label.class);
      Label onParameter = canonicalParameter(Pet.class, name).getAnnotation(Label.class);

      assertNotNull(onComponent, name);
      assertNotNull(onParameter, name);
      assertEquals(onComponent.value(), onParameter.value());
    }
    assertEquals(
        "owner@example.com", component(Pet.class, "id").getAnnotation(Label.class).value());
    assertEquals("map", component(Pet.class, "labels").getAnnotation(Label.class).value());
  }

  @Test
  void typesNamedLikeTheRecordsMemberTypesAreTheApiTypes() {
    Tag tag = component(Pet.class, "alias").getAnnotation(Tag.class);

    assertNotNull(tag);
    assertArrayEquals(new Class<?>[] {Kind.class, Builder.class}, tag.value());
    assertEquals(Shape.ROUND, tag.shape());
  }

  @Test
  void aFieldWithoutTheOptionHasNoneOfThem() {
    assertNull(component(Pet.class, "name").getAnnotation(Label.class));
    assertNull(component(Pet.class, "name").getAnnotation(Skipped.class));
  }

  @Test
  void carrierAnnotationIsOnEveryCarrierComponentAndItsConstructorParameter() {
    for (String name : List.of("kind", "jsonExtras", "unknownFields")) {
      assertNotNull(component(Pet.class, name).getAnnotation(Skipped.class), name);
      assertNotNull(canonicalParameter(Pet.class, name).getAnnotation(Skipped.class), name);
    }
  }

  @Test
  void carrierAnnotationReachesNestedAndOptionlessRecords() {
    for (Class<? extends Record> record : List.of(Pet.Tag.class, Plain.class)) {
      for (String name : List.of("jsonExtras", "unknownFields")) {
        assertNotNull(component(record, name).getAnnotation(Skipped.class), record + " " + name);
        assertNotNull(
            canonicalParameter(record, name).getAnnotation(Skipped.class), record + " " + name);
      }
    }
  }

  @Test
  void carrierAnnotationIsNotOnProtoFields() {
    assertNull(component(Plain.class, "text").getAnnotation(Skipped.class));
    assertNull(component(Pet.Tag.class, "text").getAnnotation(Skipped.class));
  }

  @Test
  void optionlessRecordHasNoRecordLevelFixtureAnnotation() {
    assertNull(Plain.class.getAnnotation(Label.class));
    assertNull(Plain.class.getAnnotation(Keyed.class));
  }

  @Test
  void mapEntryRecordIsNotAnnotated() {
    assertTrue(Pet.LabelsEntry.class.isRecord());
    assertEquals(0, Pet.LabelsEntry.class.getAnnotations().length);
    for (RecordComponent c : Pet.LabelsEntry.class.getRecordComponents()) {
      assertFalse(c.isAnnotationPresent(Skipped.class), c.getName());
    }
  }

  @Test
  void everyValueKindReadsBackAsWritten() {
    Kinds kinds = AllKinds.class.getAnnotation(Kinds.class);

    assertNotNull(kinds);
    assertEquals("say \"hi\" (to @all)", kinds.text());
    assertTrue(kinds.flag());
    assertEquals((byte) -128, kinds.smallByte());
    assertEquals((short) 32767, kinds.smallShort());
    assertEquals(42, kinds.count());
    assertEquals(9_000_000_000L, kinds.big());
    assertEquals(0.5f, kinds.ratio());
    assertEquals(0.00001, kinds.precise());
    assertEquals('\'', kinds.separator());
    assertEquals(UUID.class, kinds.type());
    assertEquals(Kinds.Mode.SAFE, kinds.mode());
    assertEquals("nested", kinds.inner().value());
    assertArrayEquals(new String[] {"a", "b@c"}, kinds.names());
    assertArrayEquals(new int[0], kinds.none());
    assertEquals(
        List.of("first", "second"), Arrays.stream(kinds.inners()).map(Inner::value).toList());
  }
}
