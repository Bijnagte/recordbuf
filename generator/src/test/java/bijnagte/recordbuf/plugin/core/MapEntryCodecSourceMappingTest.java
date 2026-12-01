package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import org.junit.jupiter.api.Test;

/** The map-entry codec's failure modes: a well-known-type value is unsupported. */
class MapEntryCodecSourceMappingTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.writer.entrycodec";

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
