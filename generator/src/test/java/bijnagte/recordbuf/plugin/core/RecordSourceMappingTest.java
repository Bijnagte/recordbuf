package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.Message;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Only the REQUIRED-enum default kept from this file: proto3 fixtures never set a REQUIRED label,
 * so the {@code null}-not-{@code 0} builder default is not proved by any golden.
 */
class RecordSourceMappingTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.writer.out";

  /**
   * A plain enum has no absent state: the component is not {@code @Nullable}, and the builder
   * starts it at the zero constant, as protobuf-java reads an unset one.
   */
  @Test
  void plain_enum_field_defaults_to_its_zero_constant() {
    var colorField =
        Field.builder()
            .name("color")
            .javaName("color")
            .number(1)
            .label(FieldLabel.REQUIRED)
            .shape(FieldTestShapes.enumOf(PKG + ".Color"))
            .type(TypeRef.named(PKG, "Color"))
            .jsonName("jsonName")
            .build();
    var m =
        Message.builder()
            .name("EnumMsg")
            .type(TypeRef.named(PKG, "EnumMsg"))
            .fields(List.of(colorField))
            .build();
    var rec = RecordSourceMapping.toSourceWithCodec(m, "test.proto", false);
    var src = SourceRenderer.render(J.javaFile(PKG, rec, Set.of()));

    assertTrue(src.contains("Color color = Color.forNumber(0)"), src);
    assertFalse(src.contains("@Nullable Color color"), src);
  }
}
