package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The map-entry codec: how often it sizes a message value, and that a well-known-type value is
 * unsupported.
 */
class MapEntryCodecSourceMappingTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.writer.entrycodec";

  /**
   * Sizing a message value walks its whole subtree, so sizing it twice in one entry doubles the
   * work at every level of maps nested in messages.
   */
  @Test
  void a_message_map_value_is_sized_once() {
    Field messageValued =
        Field.builder()
            .name("children")
            .javaName("children")
            .number(1)
            .label(FieldLabel.OPTIONAL)
            .shape(FieldTestShapes.map("string", FieldTestShapes.message(PKG + ".Node")))
            .type(
                TypeRefs.MAP.withGenerics(
                    TypeRef.of("java.lang.String"), TypeRef.of(PKG + ".Node")))
            .jsonName("children")
            .build();

    String codec =
        SourceRenderer.render(
            J.javaFile(
                PKG,
                MapEntryCodecSourceMapping.emitEntryCodec(
                    TypeRef.named(PKG, "Holder").sub("ChildrenEntry"), messageValued),
                Set.of()));

    assertEquals(1, codec.split("getSerializedSize\\(v\\.value\\(\\)\\)", -1).length - 1, codec);
  }

  @Test
  void a_well_known_type_map_value_is_unsupported() {
    Field wktValued =
        Field.builder()
            .name("stamps")
            .javaName("stamps")
            .number(1)
            .label(FieldLabel.OPTIONAL)
            .shape(
                FieldTestShapes.map("string", FieldTestShapes.message("google.protobuf.Timestamp")))
            .type(
                TypeRefs.MAP.withGenerics(
                    TypeRef.of("java.lang.String"), TypeRef.of("java.time.Instant")))
            .jsonName("stamps")
            .build();

    var thrown =
        assertThrows(
            UnsupportedOperationException.class,
            () ->
                MapEntryCodecSourceMapping.emitEntryCodec(
                    TypeRef.named(PKG, "Holder").sub("StampsEntry"), wktValued));

    assertEquals(
        "map value of well-known type google.protobuf.Timestamp is not supported",
        thrown.getMessage());
  }
}
