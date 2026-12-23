package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * {@link Field#shape()} is the stored component the {@link ModelLoader} sets. The loader tests
 * check it against what the loader really produces for every kind and label; the rest build a
 * {@link Field} directly to check the constructor's rejections and the presence rule.
 */
@SuppressWarnings("BadImport")
class FieldShapeTest {

  private static final int JAVA_TYPE_TAG = 50010;
  private static final int KEY_JAVA_TYPE_TAG = 50011;
  private static final int VALUE_JAVA_TYPE_TAG = 50012;

  // --- descriptor construction ---

  private static FieldDescriptorProto.Builder field(String name, int number, Type type) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(number)
        .setLabel(Label.LABEL_OPTIONAL)
        .setType(type);
  }

  private static FieldDescriptorProto.Builder typed(
      String name, int number, Type type, String typeName) {
    return field(name, number, type).setTypeName(typeName);
  }

  private static FieldDescriptorProto.Builder repeated(FieldDescriptorProto.Builder f) {
    return f.setLabel(Label.LABEL_REPEATED);
  }

  private static FieldOptions option(int tag, String value) {
    return FieldOptions.newBuilder()
        .setUnknownFields(
            UnknownFieldSet.newBuilder()
                .addField(
                    tag,
                    UnknownFieldSet.Field.newBuilder()
                        .addLengthDelimited(ByteString.copyFromUtf8(value))
                        .build())
                .build())
        .build();
  }

  private static DescriptorProto mapEntry(
      String name, Type keyType, Type valueType, String valueTypeName) {
    FieldDescriptorProto.Builder value = field("value", 2, valueType);
    if (!valueTypeName.isEmpty()) {
      value.setTypeName(valueTypeName);
    }
    return DescriptorProto.newBuilder()
        .setName(name)
        .setOptions(MessageOptions.newBuilder().setMapEntry(true).build())
        .addField(field("key", 1, keyType))
        .addField(value)
        .build();
  }

  private static FieldDescriptorProto.Builder mapOf(
      String name, int number, String entryName, FieldOptions options) {
    return repeated(typed(name, number, Type.TYPE_MESSAGE, entryName)).setOptions(options);
  }

  private static Message load(DescriptorProto holder) {
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("holder.proto")
            .setPackage("pkg")
            .addMessageType(holder)
            .build();
    FileTable table = new FileTable();
    table.addAll(List.of(file));
    return Protos.load(table, "pkg", file).messages().get(0);
  }

  private static Field only(DescriptorProto.Builder holder) {
    return load(holder.build()).fields().get(0);
  }

  private static DescriptorProto.Builder holder(FieldDescriptorProto.Builder... fields) {
    DescriptorProto.Builder holder = DescriptorProto.newBuilder().setName("Holder");
    for (FieldDescriptorProto.Builder f : fields) {
      holder.addField(f);
    }
    return holder;
  }

  private static Field fieldNamed(Message message, String name) {
    return message.fields().stream()
        .filter(f -> f.name().equals(name))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no field " + name + " in " + message.fields()));
  }

  // --- scalars ---

  @Test
  void everyProtoScalarTypeIsAScalarShapeOfItsName() {
    Type[] types = {
      Type.TYPE_INT32, Type.TYPE_UINT32, Type.TYPE_SINT32, Type.TYPE_FIXED32, Type.TYPE_SFIXED32,
      Type.TYPE_INT64, Type.TYPE_UINT64, Type.TYPE_SINT64, Type.TYPE_FIXED64, Type.TYPE_SFIXED64,
      Type.TYPE_FLOAT, Type.TYPE_DOUBLE, Type.TYPE_BOOL, Type.TYPE_STRING, Type.TYPE_BYTES
    };
    ProtoScalar[] expected = ProtoScalar.values();
    assertEquals(expected.length, types.length);
    for (int i = 0; i < types.length; i++) {
      Field f = only(holder(field("v", 1, types[i])));
      assertEquals(
          new FieldShape.Scalar(expected[i], null), f.shape(), types[i].name() + " singular");
      Field r = only(holder(repeated(field("v", 1, types[i]))));
      assertEquals(
          new FieldShape.Scalar(expected[i], null), r.shape(), types[i].name() + " repeated");
    }
  }

  @Test
  void aProto3OptionalScalarHasTheSameShapeAsAPlainOne() {
    Field f = only(holder(field("v", 1, Type.TYPE_INT64).setProto3Optional(true)));

    assertEquals(new FieldShape.Scalar(ProtoScalar.INT64, null), f.shape());
  }

  // --- messages, enums and well-known types ---

  @Test
  void aGeneratedMessageIsAMessageShapeSingularOrRepeated() {
    DescriptorProto.Builder holder =
        holder(
            typed("one", 1, Type.TYPE_MESSAGE, ".pkg.Other"),
            repeated(typed("many", 2, Type.TYPE_MESSAGE, ".pkg.Other")));
    Message message = load(holder.build());

    assertEquals(new FieldShape.Message("pkg.Other"), fieldNamed(message, "one").shape());
    assertEquals(new FieldShape.Message("pkg.Other"), fieldNamed(message, "many").shape());
  }

  @Test
  void aGeneratedEnumIsAnEnumShapeSingularOrRepeated() {
    DescriptorProto.Builder holder =
        holder(
            typed("one", 1, Type.TYPE_ENUM, ".pkg.Color"),
            repeated(typed("many", 2, Type.TYPE_ENUM, ".pkg.Color")));
    Message message = load(holder.build());

    assertEquals(new FieldShape.Enum("pkg.Color"), fieldNamed(message, "one").shape());
    assertEquals(new FieldShape.Enum("pkg.Color"), fieldNamed(message, "many").shape());
  }

  @Test
  void everyWellKnownTypeMessageFieldIsAWktShape() {
    for (WellKnownType wkt : WellKnownType.values()) {
      if (wkt == WellKnownType.NULL_VALUE) {
        continue; // an enum, covered below
      }
      Field one = only(holder(typed("v", 1, Type.TYPE_MESSAGE, "." + wkt.fqn())));
      assertEquals(new FieldShape.Wkt(wkt), one.shape(), wkt.name() + " singular");
      Field many = only(holder(repeated(typed("v", 1, Type.TYPE_MESSAGE, "." + wkt.fqn()))));
      assertEquals(new FieldShape.Wkt(wkt), many.shape(), wkt.name() + " repeated");
    }
  }

  @Test
  void timestampAndStructAreWktShapesAndOtherMessagesAreNot() {
    DescriptorProto.Builder holder =
        holder(
            typed("at", 1, Type.TYPE_MESSAGE, ".google.protobuf.Timestamp"),
            typed("extra", 2, Type.TYPE_MESSAGE, ".google.protobuf.Struct"),
            typed("plain", 3, Type.TYPE_MESSAGE, ".google.protobuf.Unregistered"));
    Message message = load(holder.build());

    assertEquals(new FieldShape.Wkt(WellKnownType.TIMESTAMP), fieldNamed(message, "at").shape());
    assertEquals(new FieldShape.Wkt(WellKnownType.STRUCT), fieldNamed(message, "extra").shape());
    assertEquals(
        new FieldShape.Message("google.protobuf.Unregistered"),
        fieldNamed(message, "plain").shape());
  }

  // --- format fields ---

  @Test
  void aFormatStringCarriesItsJavaTypeSingularRepeatedAndAsAnOptional() {
    DescriptorProto.Builder holder =
        holder(
            field("one", 1, Type.TYPE_STRING).setOptions(option(JAVA_TYPE_TAG, "java.util.UUID")),
            repeated(field("many", 2, Type.TYPE_STRING))
                .setOptions(option(JAVA_TYPE_TAG, "java.net.URI")),
            field("opt", 3, Type.TYPE_STRING)
                .setProto3Optional(true)
                .setOptions(option(JAVA_TYPE_TAG, "java.time.ZoneId")),
            field("plain", 4, Type.TYPE_STRING));
    Message message = load(holder.build());

    assertEquals(
        new FieldShape.Scalar(ProtoScalar.STRING, "java.util.UUID"),
        fieldNamed(message, "one").shape());
    assertEquals(
        new FieldShape.Scalar(ProtoScalar.STRING, "java.net.URI"),
        fieldNamed(message, "many").shape());
    assertEquals(
        new FieldShape.Scalar(ProtoScalar.STRING, "java.time.ZoneId"),
        fieldNamed(message, "opt").shape());
    assertEquals(
        new FieldShape.Scalar(ProtoScalar.STRING, null), fieldNamed(message, "plain").shape());
  }

  // --- oneof members ---

  @Test
  void oneofMembersCarryTheShapeOfTheirKind() {
    DescriptorProto holder =
        DescriptorProto.newBuilder()
            .setName("Holder")
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("choice"))
            .addField(field("n", 1, Type.TYPE_INT32).setOneofIndex(0))
            .addField(
                field("id", 2, Type.TYPE_STRING)
                    .setOneofIndex(0)
                    .setOptions(option(JAVA_TYPE_TAG, "java.util.UUID")))
            .addField(typed("m", 3, Type.TYPE_MESSAGE, ".pkg.Other").setOneofIndex(0))
            .addField(typed("c", 4, Type.TYPE_ENUM, ".pkg.Color").setOneofIndex(0))
            .addField(
                typed("at", 5, Type.TYPE_MESSAGE, ".google.protobuf.Timestamp").setOneofIndex(0))
            .build();
    List<Field> members = load(holder).oneofs().get(0).members();

    assertEquals(
        List.of(
            new FieldShape.Scalar(ProtoScalar.INT32, null),
            new FieldShape.Scalar(ProtoScalar.STRING, "java.util.UUID"),
            new FieldShape.Message("pkg.Other"),
            new FieldShape.Enum("pkg.Color"),
            new FieldShape.Wkt(WellKnownType.TIMESTAMP)),
        members.stream().map(Field::shape).toList());
  }

  // --- maps ---

  @Test
  void aScalarMapHasScalarKeyAndValue() {
    DescriptorProto holder =
        holder(mapOf("m", 1, "MEntry", FieldOptions.getDefaultInstance()))
            .addNestedType(mapEntry("MEntry", Type.TYPE_SFIXED64, Type.TYPE_BYTES, ""))
            .build();

    assertEquals(
        new FieldShape.Map(
            new FieldShape.Scalar(ProtoScalar.SFIXED64, null),
            new FieldShape.Scalar(ProtoScalar.BYTES, null)),
        load(holder).fields().get(0).shape());
  }

  @Test
  void aMapWithAKeyJavaTypeCarriesItOnTheKey() {
    DescriptorProto holder =
        holder(mapOf("m", 1, "MEntry", option(KEY_JAVA_TYPE_TAG, "java.util.UUID")))
            .addNestedType(mapEntry("MEntry", Type.TYPE_STRING, Type.TYPE_INT32, ""))
            .build();

    assertEquals(
        new FieldShape.Map(
            new FieldShape.Scalar(ProtoScalar.STRING, "java.util.UUID"),
            new FieldShape.Scalar(ProtoScalar.INT32, null)),
        load(holder).fields().get(0).shape());
  }

  @Test
  void aMapWithAValueJavaTypeCarriesItOnTheValue() {
    DescriptorProto holder =
        holder(mapOf("m", 1, "MEntry", option(VALUE_JAVA_TYPE_TAG, "java.net.URI")))
            .addNestedType(mapEntry("MEntry", Type.TYPE_INT32, Type.TYPE_STRING, ""))
            .build();

    assertEquals(
        new FieldShape.Map(
            new FieldShape.Scalar(ProtoScalar.INT32, null),
            new FieldShape.Scalar(ProtoScalar.STRING, "java.net.URI")),
        load(holder).fields().get(0).shape());
  }

  @Test
  void aMapWithBothJavaTypesCarriesBoth() {
    FieldOptions both =
        FieldOptions.newBuilder()
            .setUnknownFields(
                UnknownFieldSet.newBuilder()
                    .mergeFrom(option(KEY_JAVA_TYPE_TAG, "java.util.UUID").getUnknownFields())
                    .mergeFrom(option(VALUE_JAVA_TYPE_TAG, "java.net.URI").getUnknownFields())
                    .build())
            .build();
    DescriptorProto holder =
        holder(mapOf("m", 1, "MEntry", both))
            .addNestedType(mapEntry("MEntry", Type.TYPE_STRING, Type.TYPE_STRING, ""))
            .build();

    assertEquals(
        new FieldShape.Map(
            new FieldShape.Scalar(ProtoScalar.STRING, "java.util.UUID"),
            new FieldShape.Scalar(ProtoScalar.STRING, "java.net.URI")),
        load(holder).fields().get(0).shape());
  }

  @Test
  void aMapOfMessagesHasAMessageValue() {
    DescriptorProto holder =
        holder(mapOf("m", 1, "MEntry", FieldOptions.getDefaultInstance()))
            .addNestedType(mapEntry("MEntry", Type.TYPE_STRING, Type.TYPE_MESSAGE, ".pkg.Other"))
            .build();

    assertEquals(
        new FieldShape.Map(
            new FieldShape.Scalar(ProtoScalar.STRING, null), new FieldShape.Message("pkg.Other")),
        load(holder).fields().get(0).shape());
  }

  @Test
  void aMapOfEnumsHasAnEnumValue() {
    DescriptorProto holder =
        holder(mapOf("m", 1, "MEntry", FieldOptions.getDefaultInstance()))
            .addNestedType(mapEntry("MEntry", Type.TYPE_INT32, Type.TYPE_ENUM, ".pkg.Color"))
            .build();

    assertEquals(
        new FieldShape.Map(
            new FieldShape.Scalar(ProtoScalar.INT32, null), new FieldShape.Enum("pkg.Color")),
        load(holder).fields().get(0).shape());
  }

  @Test
  void aMapOfWellKnownTypesHasAWktValue() {
    DescriptorProto holder =
        holder(mapOf("m", 1, "MEntry", FieldOptions.getDefaultInstance()))
            .addNestedType(
                mapEntry(
                    "MEntry", Type.TYPE_STRING, Type.TYPE_MESSAGE, ".google.protobuf.Duration"))
            .build();

    assertEquals(
        new FieldShape.Map(
            new FieldShape.Scalar(ProtoScalar.STRING, null),
            new FieldShape.Wkt(WellKnownType.DURATION)),
        load(holder).fields().get(0).shape());
  }

  @Test
  void aMapFieldIsNeverRepeatedInItsShape() {
    Field m =
        load(holder(mapOf("m", 1, "MEntry", FieldOptions.getDefaultInstance()))
                .addNestedType(mapEntry("MEntry", Type.TYPE_STRING, Type.TYPE_INT32, ""))
                .build())
            .fields()
            .get(0);

    assertEquals(FieldLabel.OPTIONAL, m.label());
    assertEquals(FieldShape.Map.class, m.shape().getClass());
  }

  // --- constructor rejections on hand-built fields ---

  private static FieldBuilder base(FieldShape shape) {
    return Field.builder()
        .name("f")
        .javaName("f")
        .number(1)
        .label(FieldLabel.OPTIONAL)
        .shape(shape)
        .type(TypeRef.STRING);
  }

  private static FieldBuilder mapBase() {
    return base(new FieldShape.Map(
            new FieldShape.Scalar(ProtoScalar.STRING, null),
            new FieldShape.Scalar(ProtoScalar.INT32, null)))
        .type(TypeRefs.MAP.withGenerics(TypeRef.STRING, TypeRef.INTEGER));
  }

  private static FieldBuilder scalarBase(ProtoScalar scalar) {
    return base(new FieldShape.Scalar(scalar, null));
  }

  private static String rejection(FieldBuilder builder) {
    return Objects.requireNonNull(
        assertThrows(IllegalStateException.class, builder::build).getMessage());
  }

  @Test
  void aRepeatedMapIsRejected() {
    assertEquals("field f is a repeated map", rejection(mapBase().label(FieldLabel.REPEATED)));
  }

  @Test
  void aFormatJavaTypeOnANonStringScalarIsRejected() {
    assertEquals(
        "field f has a Java type java.util.UUID on a int32 scalar; only string takes one",
        rejection(base(new FieldShape.Scalar(ProtoScalar.INT32, "java.util.UUID"))));
  }

  @Test
  void aFormatJavaTypeOnANonStringMapKeyOrValueIsRejected() {
    assertEquals(
        "field f has a Java type java.util.UUID on a int64 scalar; only string takes one",
        rejection(
            mapBase()
                .shape(
                    new FieldShape.Map(
                        new FieldShape.Scalar(ProtoScalar.INT64, "java.util.UUID"),
                        new FieldShape.Scalar(ProtoScalar.INT32, null)))));
    assertEquals(
        "field f has a Java type java.net.URI on a bytes scalar; only string takes one",
        rejection(
            mapBase()
                .shape(
                    new FieldShape.Map(
                        new FieldShape.Scalar(ProtoScalar.STRING, null),
                        new FieldShape.Scalar(ProtoScalar.BYTES, "java.net.URI")))));
  }

  @Test
  void aMapKeyThatIsAFloatingPointOrBytesScalarIsRejected() {
    for (ProtoScalar key : List.of(ProtoScalar.FLOAT, ProtoScalar.DOUBLE, ProtoScalar.BYTES)) {
      assertEquals(
          "field f has a map key of type " + key.protoName(),
          rejection(
              mapBase()
                  .shape(
                      new FieldShape.Map(
                          new FieldShape.Scalar(key, null),
                          new FieldShape.Scalar(ProtoScalar.INT32, null)))));
    }
  }

  @Test
  void everyIntegralBoolAndStringMapKeyIsAccepted() {
    for (ProtoScalar key : ProtoScalar.values()) {
      if (key == ProtoScalar.FLOAT || key == ProtoScalar.DOUBLE || key == ProtoScalar.BYTES) {
        continue;
      }
      FieldShape shape =
          mapBase()
              .shape(
                  new FieldShape.Map(
                      new FieldShape.Scalar(key, null),
                      new FieldShape.Scalar(ProtoScalar.INT32, null)))
              .build()
              .shape();
      assertEquals(key, ((FieldShape.Map) shape).key().proto());
    }
  }

  @Test
  void aMapWithoutAMapTypeFailsLoudWhenItsKeyOrValueTypeIsRead() {
    Field f = mapBase().type(TypeRef.STRING).build();
    String expected = "field f is not a Map<K, V> field: " + TypeRef.STRING;

    assertEquals(expected, assertThrows(IllegalStateException.class, f::mapKeyType).getMessage());
    assertEquals(expected, assertThrows(IllegalStateException.class, f::mapValueType).getMessage());
  }

  // --- presence over the shape ---

  private static boolean nullable(FieldShape shape, FieldLabel label, boolean proto3Optional) {
    return base(shape)
        .label(label)
        .facts(new FieldFacts(proto3Optional, false))
        .build()
        .isNullable();
  }

  @Test
  void aSingularMessageAndWellKnownTypeIsAlwaysNullable() {
    assertTrue(nullable(new FieldShape.Message("pkg.Other"), FieldLabel.OPTIONAL, false));
    assertTrue(nullable(new FieldShape.Wkt(WellKnownType.TIMESTAMP), FieldLabel.REQUIRED, false));
    assertFalse(nullable(new FieldShape.Message("pkg.Other"), FieldLabel.REPEATED, false));
    assertFalse(nullable(new FieldShape.Wkt(WellKnownType.TIMESTAMP), FieldLabel.REPEATED, true));
  }

  @Test
  void aScalarOrEnumIsNullableOnlyWithOptionalOrAFormatType() {
    FieldShape.Scalar int32 = new FieldShape.Scalar(ProtoScalar.INT32, null);
    FieldShape.Scalar format = new FieldShape.Scalar(ProtoScalar.STRING, "java.util.UUID");
    FieldShape.Enum color = new FieldShape.Enum("pkg.Color");

    assertFalse(nullable(int32, FieldLabel.OPTIONAL, false));
    assertTrue(nullable(int32, FieldLabel.OPTIONAL, true));
    assertTrue(nullable(format, FieldLabel.OPTIONAL, false));
    assertFalse(nullable(int32, FieldLabel.REPEATED, true));
    assertFalse(nullable(format, FieldLabel.REPEATED, false));
    assertFalse(nullable(color, FieldLabel.OPTIONAL, false));
    assertTrue(nullable(color, FieldLabel.OPTIONAL, true));
    assertFalse(nullable(color, FieldLabel.REPEATED, true));
  }

  @Test
  void aMapIsNeverNullable() {
    assertFalse(nullable(mapBase().build().shape(), FieldLabel.OPTIONAL, true));
  }

  @Test
  void isMapIsMessageAndIsScalarFollowTheShape() {
    assertEquals(true, mapBase().build().isMap());
    assertEquals(false, mapBase().build().isMessage());
    assertEquals(true, base(new FieldShape.Message("pkg.Other")).build().isMessage());
    assertEquals(true, base(new FieldShape.Wkt(WellKnownType.TIMESTAMP)).build().isMessage());
    assertEquals(false, base(new FieldShape.Enum("pkg.Color")).build().isMessage());
    assertEquals(true, scalarBase(ProtoScalar.INT32).build().isScalar());
    assertEquals(false, base(new FieldShape.Enum("pkg.Color")).build().isScalar());
  }
}
