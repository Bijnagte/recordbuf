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
   * Regression for the singular MESSAGE/ENUM default: a {@code REQUIRED} enum-typed field is
   * presence-tracked, so the record component is {@code @Nullable} and its builder-storage default
   * must be {@code null} -- not the boxed {@code 0} that the old typeUrl-default fallback used to
   * emit (which would not compile against a reference type, since {@code 0} is not a {@code
   * Color}). A {@code REQUIRED} enum field has {@code isNullable() == false} (proto3 default ->
   * "0"}. This pins the fix: singular MESSAGE/ENUM fields default to {@code null}.
   */
  @Test
  void required_enum_field_defaults_to_null_not_zero() {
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

    // The record component is @Nullable Color, and the builder-storage default is null -- not 0.
    // The @Nullable annotation renders on its own line above the component type.
    assertTrue(
        src.contains("@Nullable") && src.contains("Color color = null"),
        "a REQUIRED enum field's @Nullable component defaults to null: " + src);
    assertFalse(src.contains("Color color = 0"), "the boxed-0 default must not be emitted: " + src);
  }
}
