package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import org.junit.jupiter.api.Test;

/** {@link Field#elementType()}: the Java type of one value of a field. */
class FieldTest {

  private static FieldBuilder base() {
    return Field.builder().name("f").javaName("f").number(1).jsonName("f");
  }

  @Test
  void elementType_repeatedUnwrapsTheListArgument() {
    TypeRef element = TypeRef.named("p", "M");
    Field repeated =
        base()
            .label(FieldLabel.REPEATED)
            .shape(FieldTestShapes.message("p.M"))
            .type(TypeRefs.LIST.withGenerics(element))
            .build();
    assertEquals(element, repeated.elementType());
    assertEquals(
        element,
        base()
            .label(FieldLabel.OPTIONAL)
            .shape(FieldTestShapes.message("p.M"))
            .type(element)
            .build()
            .elementType());
  }
}
