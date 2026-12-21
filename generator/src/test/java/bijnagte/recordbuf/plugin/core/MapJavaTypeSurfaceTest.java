package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Type;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The map twins of {@code java_type} on the writer surfaces: a map field carrying {@code
 * key_java_type} / {@code value_java_type} renders typed components, entry codecs that format and
 * parse through the runtime registry, an Interop converter that converts entry by entry, and the
 * constant Jackson {@code keyUsing} / {@code contentUsing} pair. The model is built directly (the
 * loader is covered by {@code MapJavaTypeOptionTest}); the rendered source is asserted
 * structurally, and the fixture matrix compiles and round-trips the real output.
 */
class MapJavaTypeSurfaceTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.writer.maptype";

  private static Field mapField(@Nullable String keyType, @Nullable String valueType) {
    TypeRef key = keyType != null ? TypeRef.of(keyType) : TypeRef.of("java.lang.String");
    TypeRef value = valueType != null ? TypeRef.of(valueType) : TypeRef.of("java.lang.String");
    return Field.builder()
        .name("pairs")
        .javaName("pairs")
        .number(1)
        .label(FieldLabel.OPTIONAL)
        .shape(
            FieldTestShapes.map(
                new FieldShape.Scalar(ProtoScalar.STRING, keyType),
                new FieldShape.Scalar(ProtoScalar.STRING, valueType)))
        .type(TypeRefs.MAP.withGenerics(key, value))
        .jsonName("pairs")
        .build();
  }

  private static Message message(Field field) {
    return Message.builder()
        .name("Doc")
        .type(TypeRef.named(PKG, "Doc"))
        .fields(List.of(field))
        .build();
  }

  private static String render(Type rec) {
    return SourceRenderer.render(J.javaFile(PKG, rec, Set.of()));
  }

  @Test
  void record_component_and_entry_record_carry_the_typed_types() {
    String src =
        render(
            RecordSourceMapping.toSourceWithCodec(
                message(mapField("java.util.UUID", "java.net.URI")), "test.proto", false));

    assertTrue(src.contains("Map<UUID, URI> pairs"), "the component is typed: " + src);
    assertTrue(src.contains("record PairsEntry(\nUUID key,\nURI value\n)"), "the entry: " + src);
  }

  @Test
  void entry_codec_formats_on_encode_and_parses_on_decode() {
    String src =
        render(
            RecordSourceMapping.toSourceWithCodec(
                message(mapField("java.util.UUID", "java.net.URI")), "test.proto", false));

    assertTrue(
        src.contains("FormatRegistry.format(UUID.class).format(v.key())"),
        "the key is formatted on encode: " + src);
    assertTrue(
        src.contains("FormatRegistry.format(URI.class).format(v.value())"),
        "the value is formatted on encode: " + src);
    assertTrue(
        src.contains("ViolationCollector.parse(FormatRegistry.format(UUID.class), key)"),
        "the key is parsed on decode: " + src);
    assertTrue(
        src.contains("ViolationCollector.parse(FormatRegistry.format(URI.class), value)"),
        "the value is parsed on decode: " + src);
  }

  @Test
  void untyped_side_of_an_entry_codec_is_unchanged() {
    String src =
        render(
            RecordSourceMapping.toSourceWithCodec(
                message(mapField("java.util.UUID", null)), "test.proto", false));

    assertTrue(
        src.contains("ViolationCollector.parse(FormatRegistry.format(UUID.class), key)"), src);
    assertFalse(src.contains("parse(value)"), "the string value is not parsed: " + src);
    assertTrue(src.contains("out.writeString(2, v.value())"), "the value writes through: " + src);
  }

  @Test
  void interop_converts_typed_maps_entry_by_entry() {
    String src =
        render(
            InteropSourceMapping.toInterop(
                message(mapField("java.util.UUID", null)),
                "doc.proto",
                false,
                "com.example.ref",
                null));

    assertTrue(
        src.contains("FormatRegistry.format(UUID.class).parse(_e.getKey())"),
        "from parses the key: " + src);
    assertTrue(
        src.contains("FormatRegistry.format(UUID.class).format(_e.getKey())"),
        "to formats the key: " + src);
    assertFalse(src.contains("new HashMap<>(x.getPairsMap())"), "no direct copy: " + src);
  }

  @Test
  void interop_doc_names_the_proto_file_the_record_comes_from() {
    String src =
        render(
            RecordSourceMapping.toSourceForMode(
                message(mapField(null, null)),
                "doc.proto",
                false,
                false,
                PluginParameters.ProtoMode.BOTH,
                "com.example.ref",
                null));

    assertTrue(src.contains("generated from {@code doc.proto}."), src);
  }

  @Test
  void untyped_string_map_still_copies_directly_in_interop() {
    String src =
        render(
            InteropSourceMapping.toInterop(
                message(mapField(null, null)), "doc.proto", false, "com.example.ref", null));

    assertTrue(src.contains("new HashMap<>(x.getPairsMap())"), src);
  }

  @Test
  void jackson_emits_key_and_content_pairs_only_for_the_typed_sides() {
    String both =
        render(
            RecordSourceMapping.toSource(
                message(mapField("java.util.UUID", "java.net.URI")), PKG, true));
    assertTrue(both.contains("keyUsing=FormatKeySerializer.class"), both);
    assertTrue(both.contains("keyUsing=FormatKeyDeserializer.class"), both);
    assertTrue(both.contains("contentUsing=FormatSerializer.class"), both);
    assertTrue(both.contains("contentUsing=FormatDeserializer.class"), both);

    String keyOnly =
        render(RecordSourceMapping.toSource(message(mapField("java.util.UUID", null)), PKG, true));
    assertTrue(keyOnly.contains("keyUsing=FormatKeySerializer.class"), keyOnly);
    assertFalse(keyOnly.contains("contentUsing"), keyOnly);

    String valueOnly =
        render(RecordSourceMapping.toSource(message(mapField(null, "java.net.URI")), PKG, true));
    assertTrue(valueOnly.contains("contentUsing=FormatSerializer.class"), valueOnly);
    assertFalse(valueOnly.contains("keyUsing"), valueOnly);

    String plain = render(RecordSourceMapping.toSource(message(mapField(null, null)), PKG, true));
    assertFalse(plain.contains("JsonSerialize"), "an untyped map needs no pair: " + plain);
  }
}
