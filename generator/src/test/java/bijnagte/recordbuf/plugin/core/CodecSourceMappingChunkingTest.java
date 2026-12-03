package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldBuilder;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What the wide-message machinery renders, which the fixtures cannot show as text: a message with
 * more than {@code CHUNK_SLOTS} slots is split into {@code writeBodyPartN} / {@code sizePartN} and
 * decodes through the builder carrier in {@code decodePartN}; one at or under it renders none of
 * that. The carrier collects violations only when a field can report one.
 */
class CodecSourceMappingChunkingTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.writer.chunking";

  // Touching TypeRef through a named type first initializes it before TypeRef.Primitive does, which
  // the renderer needs when the first test method to run builds only primitive fields.
  private static final TypeRef SUB = TypeRef.named(PKG, "Sub");

  private static FieldBuilder base(String name, int number) {
    return Field.builder().name(name).javaName(name).number(number).jsonName(name);
  }

  private static Field int32(String name, int number) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.scalar("int32"))
        .type(TypeRef.Primitive.INT)
        .build();
  }

  private static Field nestedMessage(String name, int number) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.message(PKG + ".Sub"))
        .type(SUB)
        .build();
  }

  private static Field notNullString(String name, int number) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.scalar("string"))
        .type(TypeRef.of("java.lang.String"))
        .constraints(Constraints.builder().notNull(true).build())
        .build();
  }

  private static Field enumField(String name, int number) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.enumOf(PKG + ".Color"))
        .type(TypeRef.named(PKG, "Color"))
        .build();
  }

  private static Field timestamp(String name, int number) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.message("google.protobuf.Timestamp"))
        .type(TypeRef.of("java.time.Instant"))
        .build();
  }

  private static Field bytesField(String name, int number) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.scalar("bytes"))
        .type(TypeRefs.BYTES)
        .build();
  }

  private static List<Field> int32Fields(int count, int firstNumber) {
    List<Field> fields = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      fields.add(int32("f" + i, firstNumber + i));
    }
    return fields;
  }

  private static Oneof oneof(List<Field> members) {
    return Oneof.builder()
        .name("choice")
        .iface(TypeRef.named(PKG, "Holder").sub("Choice"))
        .descriptor(OneofDescriptorProto.newBuilder().setName("choice").build())
        .parentDescriptor(DescriptorProto.newBuilder().setName("Holder").build())
        .members(members)
        .build();
  }

  private static Oneof int32Oneof(int members, int firstNumber) {
    List<Field> fields = new ArrayList<>();
    for (int i = 0; i < members; i++) {
      fields.add(int32("m" + i, firstNumber + i));
    }
    return oneof(fields);
  }

  private static String render(List<Field> fields, List<Oneof> oneofs) {
    Message m =
        Message.builder()
            .name("Holder")
            .type(TypeRef.named(PKG, "Holder"))
            .fields(fields)
            .oneofs(oneofs)
            .build();
    return SourceRenderer.render(
        new JavaFile(
            PKG,
            Javadoc.builder().build(),
            RecordSourceMapping.toSourceWithCodec(m, false),
            new TypeCollector(PKG)));
  }

  private static void assertChunked(String codec) {
    assertTrue(codec.contains("writeBodyPart0("), "writeBodyPart0");
    assertTrue(codec.contains("writeBodyPart1("), "writeBodyPart1");
    assertFalse(codec.contains("writeBodyPart2("), "no third write part");
    assertTrue(codec.contains("sizePart0("), "sizePart0");
    assertTrue(codec.contains("sizePart1("), "sizePart1");
    assertFalse(codec.contains("sizePart2("), "no third size part");
  }

  private static void assertNotChunked(String codec) {
    assertFalse(codec.contains("writeBodyPart"), "no write parts");
    assertFalse(codec.contains("sizePart"), "no size parts");
  }

  @Test
  void sixteenFields_renderNoParts_andSeventeenRenderTwo() {
    assertNotChunked(render(int32Fields(16, 1), List.of()));
    assertChunked(render(int32Fields(17, 1), List.of()));
  }

  @Test
  void aOneofOnlyMessage_chunksAtSeventeenMembersNotSixteen() {
    assertNotChunked(render(List.of(), List.of(int32Oneof(16, 1))));
    assertChunked(render(List.of(), List.of(int32Oneof(17, 1))));
  }

  @Test
  void fieldsAndOneofMembers_countTogether() {
    assertNotChunked(render(int32Fields(14, 1), List.of(int32Oneof(2, 100))));
    assertChunked(render(int32Fields(15, 1), List.of(int32Oneof(2, 100))));
  }

  @Test
  void aWideMessage_decodesThroughTheBuilderCarrierInParts() {
    String codec = render(int32Fields(17, 1), List.of());
    assertTrue(codec.contains("decodeField("), "decodeField routes to the parts");
    assertTrue(codec.contains("decodePart0("), "decodePart0");
    assertTrue(codec.contains("decodePart1("), "decodePart1");
    assertTrue(codec.contains("decodeCarrier"), "the builder carrier");
  }

  @Test
  void aWideMessageWithNothingThatReports_rendersNoViolationCarrier() {
    assertFalse(render(int32Fields(17, 1), List.of()).contains("recordbufDecodeViolations"));
  }

  @Test
  void aWideMessage_withANestedRecordOrANotNullField_carriesViolations() {
    List<Field> nested = new ArrayList<>(int32Fields(16, 10));
    nested.add(nestedMessage("sub", 1));
    assertTrue(render(nested, List.of()).contains("recordbufDecodeViolations"), "nested record");

    List<Field> required = new ArrayList<>(int32Fields(16, 10));
    required.add(notNullString("s", 1));
    assertTrue(render(required, List.of()).contains("recordbufDecodeViolations"), "not_null");
  }

  @Test
  void aWideMessage_withAFormatFieldInAOneofMember_carriesViolations() {
    Field format =
        base("id", 200)
            .label(FieldLabel.OPTIONAL)
            .shape(FieldTestShapes.formatString("java.util.UUID"))
            .type(TypeRef.of("java.util.UUID"))
            .build();
    assertTrue(
        render(int32Fields(16, 1), List.of(oneof(List.of(format))))
            .contains("recordbufDecodeViolations"));
  }

  @Test
  void aNarrowMessage_rendersNoChunkingAndNoCarrier() {
    List<Field> fields = new ArrayList<>(int32Fields(3, 10));
    fields.add(nestedMessage("sub", 1));
    fields.add(notNullString("s", 2));
    String codec = render(fields, List.of());
    for (String wide :
        List.of(
            "writeBodyPart",
            "sizePart",
            "decodeField(",
            "decodePart",
            "decodeCarrier",
            "recordbufDecodeViolations")) {
      assertFalse(codec.contains(wide), wide);
    }
  }

  @Test
  void oneofMembers_areWrittenSizedAndDecodedThroughTheirShapesStrategies() {
    Oneof choice =
        oneof(
            List.of(
                int32("num", 1),
                enumField("color", 2),
                nestedMessage("sub", 3),
                timestamp("at", 4),
                bytesField("raw", 5)));
    String codec = render(List.of(), List.of(choice));

    assertTrue(codec.contains("out.writeInt32(1, n_.value())"), "scalar write");
    assertTrue(codec.contains("out.writeEnum(2, c_.value().getNumber())"), "enum write");
    assertTrue(codec.contains("encodeTo(out, 3, s_.value())"), "message write");
    assertTrue(codec.contains("Wkt.writeTimestamp(out, 4, a_.value())"), "WKT write");
    assertTrue(codec.contains("out.writeByteArray(5, r_.value().toByteArray())"), "bytes write");

    assertTrue(codec.contains("size += CodedOutputStream.computeInt32Size(1, n_.value())"));
    assertTrue(codec.contains("computeInt32Size(2, c_.value().getNumber())"), "enum size");
    assertTrue(codec.contains("getSerializedSize(s_.value())"), "message size");
    assertTrue(codec.contains("Wkt.timestampSize(a_.value())"), "WKT size");
    assertTrue(codec.contains("computeInt32Size(1, r_.value().size()) - 1"), "bytes size");

    assertTrue(codec.contains("unknown.addVarint(2, _n)"), "an unknown enum number is kept");
    assertTrue(codec.contains("choice = new Choice.NumValue(in.readInt32())"), "scalar decode");
    assertTrue(codec.contains("new Choice.SubValue(Sub.SubCodec.decodeInto("), "message merge");
    assertTrue(codec.contains("new Choice.AtValue(Wkt.parseTimestamp("), "WKT decode");
  }
}
