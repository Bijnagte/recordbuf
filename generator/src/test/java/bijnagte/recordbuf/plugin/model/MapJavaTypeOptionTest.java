package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.UnknownFieldSet;
import org.junit.jupiter.api.Test;

/**
 * The map twins of {@code java_type}: the generator reads {@code recordbuf.key_java_type} (tag
 * 50011) and {@code recordbuf.value_java_type} (tag 50012) off a map field, substitutes the named
 * types into the map's generics, keeps the wire tokens {@code "string"}, and fails loud on any
 * other shape.
 */
@SuppressWarnings("BadImport")
class MapJavaTypeOptionTest {

  private static final int KEY_TAG = 50011;
  private static final int VALUE_TAG = 50012;

  private static FieldDescriptorProto scalar(String name, int number, Type type) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(number)
        .setLabel(Label.LABEL_OPTIONAL)
        .setType(type)
        .build();
  }

  private static FieldOptions options(int tag, String fqcn) {
    return FieldOptions.newBuilder()
        .setUnknownFields(
            UnknownFieldSet.newBuilder()
                .addField(
                    tag,
                    UnknownFieldSet.Field.newBuilder()
                        .addLengthDelimited(ByteString.copyFromUtf8(fqcn))
                        .build())
                .build())
        .build();
  }

  private static FieldOptions both(String keyFqcn, String valueFqcn) {
    return options(KEY_TAG, keyFqcn).toBuilder()
        .setUnknownFields(
            UnknownFieldSet.newBuilder()
                .addField(
                    KEY_TAG,
                    UnknownFieldSet.Field.newBuilder()
                        .addLengthDelimited(ByteString.copyFromUtf8(keyFqcn))
                        .build())
                .addField(
                    VALUE_TAG,
                    UnknownFieldSet.Field.newBuilder()
                        .addLengthDelimited(ByteString.copyFromUtf8(valueFqcn))
                        .build())
                .build())
        .build();
  }

  /** A {@code Doc} with one map field {@code pairs} over a map-entry of the given key/value. */
  private static Field mapField(Type keyType, Type valueType, FieldOptions opts) {
    DescriptorProto entry =
        DescriptorProto.newBuilder()
            .setName("PairsEntry")
            .setOptions(MessageOptions.newBuilder().setMapEntry(true).build())
            .addField(scalar("key", 1, keyType))
            .addField(scalar("value", 2, valueType))
            .build();
    FieldDescriptorProto pairs =
        FieldDescriptorProto.newBuilder()
            .setName("pairs")
            .setNumber(1)
            .setLabel(Label.LABEL_REPEATED)
            .setType(Type.TYPE_MESSAGE)
            .setTypeName("PairsEntry")
            .setOptions(opts)
            .build();
    DescriptorProto doc =
        DescriptorProto.newBuilder().setName("Doc").addField(pairs).addNestedType(entry).build();
    return load(doc).messages().get(0).fields().get(0);
  }

  private static FieldShape.Map mapShape(Field f) {
    return (FieldShape.Map) f.shape();
  }

  /** The value of a map whose values are scalars, as every map in this test is. */
  private static FieldShape.Scalar valueShape(Field f) {
    return (FieldShape.Scalar) mapShape(f).value();
  }

  private static ProtoFile load(DescriptorProto doc) {
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setName("doc.proto")
            .setPackage("pkg")
            .addMessageType(doc)
            .build();
    return new ModelLoader(new FileTable(""), "pkg").load(file);
  }

  private static String failure(Runnable load) {
    String m = assertThrows(IllegalStateException.class, load::run).getMessage();
    assertNotNull(m);
    return m;
  }

  @Test
  void keyOnlyYieldsTypedKeyAndStringValue() {
    Field f = mapField(Type.TYPE_STRING, Type.TYPE_STRING, options(KEY_TAG, "java.util.UUID"));

    assertEquals("java.util.UUID", mapShape(f).key().formatJavaType());
    assertNull(valueShape(f).formatJavaType());
    assertEquals("java.util.UUID", f.mapKeyType().fqn());
    assertEquals("java.lang.String", f.mapValueType().fqn());
    assertEquals("string", mapShape(f).key().proto().protoName(), "the wire token stays string");
    assertEquals("string", valueShape(f).proto().protoName());
    assertTrue(f.isMap(), "a map is not a singular format field");
  }

  @Test
  void valueOnlyYieldsTypedValueAndStringKey() {
    Field f = mapField(Type.TYPE_STRING, Type.TYPE_STRING, options(VALUE_TAG, "java.net.URI"));

    assertNull(mapShape(f).key().formatJavaType());
    assertEquals("java.net.URI", valueShape(f).formatJavaType());
    assertEquals("java.lang.String", f.mapKeyType().fqn());
    assertEquals("java.net.URI", f.mapValueType().fqn());
  }

  @Test
  void bothYieldBothTypes() {
    Field f = mapField(Type.TYPE_STRING, Type.TYPE_STRING, both("java.util.UUID", "java.net.URI"));

    assertEquals("java.util.UUID", f.mapKeyType().fqn());
    assertEquals("java.net.URI", f.mapValueType().fqn());
    assertEquals("string", mapShape(f).key().proto().protoName());
    assertEquals("string", valueShape(f).proto().protoName());
  }

  @Test
  void plainMapIsUnchanged() {
    Field f = mapField(Type.TYPE_STRING, Type.TYPE_STRING, FieldOptions.getDefaultInstance());

    assertNull(mapShape(f).key().formatJavaType());
    assertNull(valueShape(f).formatJavaType());
    assertEquals("java.lang.String", f.mapKeyType().fqn());
    assertEquals("java.lang.String", f.mapValueType().fqn());
  }

  @Test
  void keyOptionOnNonStringKeyFailsLoud() {
    String m =
        failure(
            () -> mapField(Type.TYPE_INT32, Type.TYPE_STRING, options(KEY_TAG, "java.util.UUID")));

    assertTrue(m.contains("recordbuf.key_java_type") && m.contains("pairs"), m);
  }

  @Test
  void valueOptionOnNonStringValueFailsLoud() {
    String m =
        failure(
            () -> mapField(Type.TYPE_STRING, Type.TYPE_INT32, options(VALUE_TAG, "java.net.URI")));

    assertTrue(m.contains("recordbuf.value_java_type") && m.contains("pairs"), m);
  }

  @Test
  void valueOptionOnBytesValueFailsLoud() {
    String m =
        failure(
            () -> mapField(Type.TYPE_STRING, Type.TYPE_BYTES, options(VALUE_TAG, "java.net.URI")));

    assertTrue(m.contains("recordbuf.value_java_type"), m);
  }

  @Test
  void emptyValueFailsLoud() {
    String m = failure(() -> mapField(Type.TYPE_STRING, Type.TYPE_STRING, options(KEY_TAG, "")));

    assertTrue(m.contains("recordbuf.key_java_type") && m.contains("empty"), m);
  }

  @Test
  void optionsOnSingularFieldFailLoud() {
    FieldDescriptorProto field =
        scalar("id", 1, Type.TYPE_STRING).toBuilder()
            .setOptions(options(KEY_TAG, "java.util.UUID"))
            .build();
    DescriptorProto doc = DescriptorProto.newBuilder().setName("Doc").addField(field).build();

    String m = failure(() -> load(doc));

    assertTrue(m.contains("recordbuf.key_java_type") && m.contains("not a map"), m);
  }

  @Test
  void optionsOnRepeatedFieldFailLoud() {
    FieldDescriptorProto field =
        scalar("ids", 1, Type.TYPE_STRING).toBuilder()
            .setLabel(Label.LABEL_REPEATED)
            .setOptions(options(VALUE_TAG, "java.util.UUID"))
            .build();
    DescriptorProto doc = DescriptorProto.newBuilder().setName("Doc").addField(field).build();

    String m = failure(() -> load(doc));

    assertTrue(m.contains("recordbuf.value_java_type") && m.contains("not a map"), m);
  }
}
