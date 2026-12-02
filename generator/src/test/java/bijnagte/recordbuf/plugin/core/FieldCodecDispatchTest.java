package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldBuilder;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import org.junit.jupiter.api.Test;

/** {@link FieldCodecs#of} picks a strategy by shape, and the scalar strategy's wire facts. */
class FieldCodecDispatchTest {

  private static FieldBuilder base() {
    return Field.builder().name("f").javaName("f").number(1).jsonName("f");
  }

  private static Field withShape(FieldShape shape) {
    return base().label(FieldLabel.OPTIONAL).shape(shape).type(TypeRef.named("p", "M")).build();
  }

  private static Field scalar(String proto, FieldLabel label) {
    return base()
        .label(label)
        .shape(FieldTestShapes.scalar(proto))
        .type(TypeRef.Primitive.INT)
        .build();
  }

  @Test
  void of_scalarShape_returnsScalarCodec() {
    assertSame(ScalarCodec.INSTANCE, FieldCodecs.of(scalar("int32", FieldLabel.OPTIONAL)));
    assertSame(ScalarCodec.INSTANCE, FieldCodecs.of(scalar("string", FieldLabel.REPEATED)));
  }

  @Test
  void of_enumShape_returnsEnumCodec() {
    assertSame(EnumCodec.INSTANCE, FieldCodecs.of(withShape(FieldTestShapes.enumOf("p.E"))));
  }

  @Test
  void of_messageShape_returnsMessageCodec() {
    assertSame(MessageCodec.INSTANCE, FieldCodecs.of(withShape(FieldTestShapes.message("p.M"))));
  }

  @Test
  void of_wktShape_returnsWktCodec() {
    assertSame(
        WktCodec.INSTANCE,
        FieldCodecs.of(withShape(FieldTestShapes.message("google.protobuf.Timestamp"))));
  }

  @Test
  void of_mapShape_returnsMapCodec() {
    assertSame(
        MapCodec.INSTANCE,
        FieldCodecs.of(withShape(FieldTestShapes.map("string", FieldTestShapes.scalar("int32")))));
  }

  @Test
  void wireType_enumIsVarintAndMessageIsLengthDelimited() {
    assertEquals(0, EnumCodec.INSTANCE.wireType(withShape(FieldTestShapes.enumOf("p.E"))));
    assertEquals(2, MessageCodec.INSTANCE.wireType(withShape(FieldTestShapes.message("p.M"))));
  }

  @Test
  void catchesViolations_messageOnly() {
    assertTrue(MessageCodec.INSTANCE.catchesViolations(withShape(FieldTestShapes.message("p.M"))));
    assertFalse(EnumCodec.INSTANCE.catchesViolations(withShape(FieldTestShapes.enumOf("p.E"))));
  }

  @Test
  void wktCodec_isLengthDelimitedAndNeverCatches() {
    Field timestamp = withShape(FieldTestShapes.message("google.protobuf.Timestamp"));
    assertEquals(2, WktCodec.INSTANCE.wireType(timestamp));
    assertFalse(WktCodec.INSTANCE.catchesViolations(timestamp));
  }

  @Test
  void mapCodec_isLengthDelimitedAndCatchesFormatKeysAndValuesAndMessageValues() {
    Field scalars = withShape(FieldTestShapes.map("string", FieldTestShapes.scalar("int32")));
    assertEquals(2, MapCodec.INSTANCE.wireType(scalars));
    assertFalse(MapCodec.INSTANCE.catchesViolations(scalars));
    assertFalse(
        MapCodec.INSTANCE.catchesViolations(
            withShape(FieldTestShapes.map("string", FieldTestShapes.enumOf("p.E")))));
    assertTrue(
        MapCodec.INSTANCE.catchesViolations(
            withShape(FieldTestShapes.map("string", FieldTestShapes.message("p.M")))));
    assertTrue(
        MapCodec.INSTANCE.catchesViolations(
            withShape(
                FieldTestShapes.map("string", FieldTestShapes.formatString("java.util.UUID")))));
    assertTrue(
        MapCodec.INSTANCE.catchesViolations(
            withShape(
                FieldTestShapes.map(
                    FieldTestShapes.formatString("java.util.UUID"),
                    FieldTestShapes.scalar("int32")))));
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
    assertEquals(element, FieldCodecs.elementType(repeated));
    assertEquals(
        element,
        FieldCodecs.elementType(
            base()
                .label(FieldLabel.OPTIONAL)
                .shape(FieldTestShapes.message("p.M"))
                .type(element)
                .build()));
  }

  @Test
  void wireType_scalars_followTheProtoWireType() {
    assertEquals(0, ScalarCodec.INSTANCE.wireType(scalar("int32", FieldLabel.OPTIONAL)));
    assertEquals(0, ScalarCodec.INSTANCE.wireType(scalar("sint64", FieldLabel.OPTIONAL)));
    assertEquals(0, ScalarCodec.INSTANCE.wireType(scalar("bool", FieldLabel.OPTIONAL)));
    assertEquals(1, ScalarCodec.INSTANCE.wireType(scalar("double", FieldLabel.OPTIONAL)));
    assertEquals(1, ScalarCodec.INSTANCE.wireType(scalar("fixed64", FieldLabel.OPTIONAL)));
    assertEquals(1, ScalarCodec.INSTANCE.wireType(scalar("sfixed64", FieldLabel.OPTIONAL)));
    assertEquals(2, ScalarCodec.INSTANCE.wireType(scalar("string", FieldLabel.OPTIONAL)));
    assertEquals(2, ScalarCodec.INSTANCE.wireType(scalar("bytes", FieldLabel.OPTIONAL)));
    assertEquals(5, ScalarCodec.INSTANCE.wireType(scalar("float", FieldLabel.OPTIONAL)));
    assertEquals(5, ScalarCodec.INSTANCE.wireType(scalar("fixed32", FieldLabel.OPTIONAL)));
    assertEquals(5, ScalarCodec.INSTANCE.wireType(scalar("sfixed32", FieldLabel.OPTIONAL)));
  }

  @Test
  void catchesViolations_scalar_onlyForAFormatField() {
    assertFalse(ScalarCodec.INSTANCE.catchesViolations(scalar("string", FieldLabel.OPTIONAL)));
    Field format =
        base()
            .label(FieldLabel.OPTIONAL)
            .shape(FieldTestShapes.formatString("java.util.UUID"))
            .type(TypeRef.of("java.util.UUID"))
            .build();
    assertTrue(ScalarCodec.INSTANCE.catchesViolations(format));
  }
}
