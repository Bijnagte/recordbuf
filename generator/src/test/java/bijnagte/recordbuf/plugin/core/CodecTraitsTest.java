package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import bijnagte.recordbuf.plugin.model.FieldShape;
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
 * The predicates the record writer and the codec writer share. The slot count behind {@code isWide}
 * is checked against what the codec writer actually renders: a message is chunked into {@code
 * writeBodyPartN} methods exactly when it is wide.
 */
class CodecTraitsTest {

  private static final String PKG = "bijnagte.recordbuf.plugin.writer.traits";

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

  private static Field repeatedInt32(String name, int number) {
    return base(name, number)
        .label(FieldLabel.REPEATED)
        .shape(FieldTestShapes.scalar("int32"))
        .type(TypeRefs.LIST.withGenerics(TypeRef.of("java.lang.Integer")))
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

  private static Field notNullBoxedInt(String name, int number) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.scalar("int32"))
        .type(TypeRef.of("java.lang.Integer"))
        .constraints(Constraints.builder().notNull(true).build())
        .build();
  }

  private static Field formatString(String name, int number) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.formatString("java.util.UUID"))
        .type(TypeRef.of("java.util.UUID"))
        .build();
  }

  private static Field message(String name, int number, FieldLabel label) {
    TypeRef sub = TypeRef.named(PKG, "Sub");
    return base(name, number)
        .label(label)
        .shape(FieldTestShapes.message(PKG + ".Sub"))
        .type(label == FieldLabel.REPEATED ? TypeRefs.LIST.withGenerics(sub) : sub)
        .build();
  }

  private static Field wkt(String name, int number, FieldLabel label) {
    TypeRef instant = TypeRef.of("java.time.Instant");
    return base(name, number)
        .label(label)
        .shape(FieldTestShapes.message("google.protobuf.Timestamp"))
        .type(label == FieldLabel.REPEATED ? TypeRefs.LIST.withGenerics(instant) : instant)
        .build();
  }

  private static Field map(
      String name, int number, FieldShape.Scalar key, FieldShape.ElementShape value) {
    return base(name, number)
        .label(FieldLabel.OPTIONAL)
        .shape(FieldTestShapes.map(key, value))
        .type(
            TypeRefs.MAP.withGenerics(
                TypeRef.of("java.lang.String"), TypeRef.of("java.lang.String")))
        .build();
  }

  private static Oneof oneof(String name, List<Field> members) {
    return Oneof.builder()
        .name(name)
        .iface(TypeRef.named(PKG, "Holder").sub("Choice"))
        .descriptor(OneofDescriptorProto.newBuilder().setName(name).build())
        .parentDescriptor(DescriptorProto.newBuilder().setName("Holder").build())
        .members(members)
        .build();
  }

  private static Message message(List<Field> fields, List<Oneof> oneofs) {
    return Message.builder()
        .name("Holder")
        .type(TypeRef.named(PKG, "Holder"))
        .fields(fields)
        .oneofs(oneofs)
        .build();
  }

  private static List<Field> int32Fields(int count, int firstNumber) {
    List<Field> fields = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      fields.add(int32("f" + i, firstNumber + i));
    }
    return fields;
  }

  private static String render(Message m) {
    return SourceRenderer.render(
        new JavaFile(
            PKG,
            Javadoc.builder().build(),
            RecordSourceMapping.toSourceWithCodec(m, false),
            new TypeCollector(PKG)));
  }

  /** Asserts the slot count, and that the rendered codec is chunked exactly when it is wide. */
  private static void assertSlotsAndChunking(Message m, int slots, boolean wide) {
    assertEquals(slots, CodecTraits.slotCount(m), "the slot count");
    assertEquals(wide, CodecTraits.isWide(m), "isWide");
    assertEquals(
        wide,
        render(m).contains("writeBodyPart0("),
        "the codec writer chunks the write body exactly when the message is wide");
  }

  @Test
  void slot_count_matches_what_the_codec_writer_chunks_for_no_fields() {
    assertSlotsAndChunking(message(List.of(), List.of()), 0, false);
  }

  @Test
  void slot_count_matches_what_the_codec_writer_chunks_at_sixteen_fields() {
    assertSlotsAndChunking(message(int32Fields(16, 1), List.of()), 16, false);
  }

  @Test
  void slot_count_matches_what_the_codec_writer_chunks_at_seventeen_fields() {
    assertSlotsAndChunking(message(int32Fields(17, 1), List.of()), 17, true);
  }

  @Test
  void slot_count_counts_each_oneof_member_as_a_slot() {
    Oneof choice = oneof("choice", List.of(int32("a", 100), int32("b", 101)));

    assertSlotsAndChunking(message(int32Fields(16, 1), List.of(choice)), 18, true);
    assertSlotsAndChunking(message(int32Fields(14, 1), List.of(choice)), 16, false);
  }

  @Test
  void slot_count_of_a_oneof_only_message() {
    List<Field> members = new ArrayList<>();
    for (int i = 0; i < 17; i++) {
      members.add(int32("m" + i, i + 1));
    }

    assertSlotsAndChunking(message(List.of(), List.of(oneof("choice", members))), 17, true);
    assertSlotsAndChunking(
        message(List.of(), List.of(oneof("choice", members.subList(0, 16)))), 16, false);
  }

  @Test
  void isLazyCollection_is_true_for_repeated_and_map_and_false_for_singular() {
    assertTrue(CodecTraits.isLazyCollection(repeatedInt32("xs", 1)));
    assertTrue(
        CodecTraits.isLazyCollection(
            map("m", 1, FieldTestShapes.scalar("string"), FieldTestShapes.scalar("string"))));
    assertFalse(CodecTraits.isLazyCollection(int32("x", 1)));
  }

  @Test
  void isRequired_needs_not_null_on_a_singular_reference_field() {
    assertTrue(CodecTraits.isRequired(notNullString("s", 1)));
    assertFalse(CodecTraits.isRequired(int32("x", 1)), "no constraint");
    assertFalse(
        CodecTraits.isRequired(
            base("xs", 1)
                .label(FieldLabel.REPEATED)
                .shape(FieldTestShapes.scalar("string"))
                .type(TypeRefs.LIST.withGenerics(TypeRef.of("java.lang.String")))
                .constraints(Constraints.builder().notNull(true).build())
                .build()),
        "a repeated field is never required");
    assertFalse(
        CodecTraits.isRequired(
            base("n", 1)
                .label(FieldLabel.OPTIONAL)
                .shape(FieldTestShapes.scalar("int32"))
                .type(TypeRef.Primitive.INT)
                .constraints(Constraints.builder().notNull(true).build())
                .build()),
        "a primitive is never null");
    assertTrue(CodecTraits.isRequired(notNullBoxedInt("n", 1)));
    assertTrue(
        CodecTraits.isRequired(
            base("t", 1)
                .label(FieldLabel.OPTIONAL)
                .shape(FieldTestShapes.message("google.protobuf.Timestamp"))
                .type(TypeRef.of("java.time.Instant"))
                .constraints(Constraints.builder().notNull(true).build())
                .build()),
        "a not_null WKT is required");
  }

  @Test
  void catches_covers_nested_records_format_values_and_maps_that_report() {
    assertTrue(CodecTraits.catches(message("sub", 1, FieldLabel.OPTIONAL)));
    assertTrue(CodecTraits.catches(message("subs", 1, FieldLabel.REPEATED)));
    assertTrue(CodecTraits.catches(formatString("id", 1)));
    assertTrue(
        CodecTraits.catches(
            map(
                "keyed",
                1,
                FieldTestShapes.formatString("java.util.UUID"),
                FieldTestShapes.scalar("string"))),
        "a map with a format key");
    assertTrue(
        CodecTraits.catches(
            map(
                "messages",
                1,
                FieldTestShapes.scalar("string"),
                FieldTestShapes.message(PKG + ".Sub"))),
        "a map with message values");

    assertFalse(CodecTraits.catches(wkt("at", 1, FieldLabel.OPTIONAL)));
    assertFalse(CodecTraits.catches(wkt("ats", 1, FieldLabel.REPEATED)));
    assertFalse(CodecTraits.catches(int32("x", 1)));
    assertFalse(
        CodecTraits.catches(
            map("plain", 1, FieldTestShapes.scalar("string"), FieldTestShapes.scalar("int32"))),
        "a map with scalar values");
  }

  @Test
  void collectsDecode_looks_at_fields_and_oneof_members() {
    assertFalse(CodecTraits.collectsDecode(message(List.of(int32("x", 1)), List.of())));
    assertTrue(
        CodecTraits.collectsDecode(
            message(List.of(int32("x", 1), message("sub", 2, FieldLabel.OPTIONAL)), List.of())));
    assertTrue(
        CodecTraits.collectsDecode(
            message(
                List.of(),
                List.of(oneof("choice", List.of(int32("a", 1), formatString("id", 2)))))));
  }

  @Test
  void hasRequired_looks_at_regular_fields() {
    assertFalse(CodecTraits.hasRequired(message(List.of(int32("x", 1)), List.of())));
    assertTrue(CodecTraits.hasRequired(message(List.of(notNullString("s", 1)), List.of())));
  }

  @Test
  void carrierCollects_needs_a_wide_message_with_a_trigger() {
    List<Field> narrowCatching = new ArrayList<>(int32Fields(3, 10));
    narrowCatching.add(message("sub", 1, FieldLabel.OPTIONAL));
    List<Field> wideCatching = new ArrayList<>(int32Fields(16, 10));
    wideCatching.add(message("sub", 1, FieldLabel.OPTIONAL));
    List<Field> wideRequired = new ArrayList<>(int32Fields(16, 10));
    wideRequired.add(notNullString("s", 1));

    assertFalse(CodecTraits.carrierCollects(message(narrowCatching, List.of())), "narrow");
    assertFalse(CodecTraits.carrierCollects(message(int32Fields(17, 1), List.of())), "no trigger");
    assertTrue(CodecTraits.carrierCollects(message(wideCatching, List.of())), "wide and catching");
    assertTrue(CodecTraits.carrierCollects(message(wideRequired, List.of())), "wide and required");
  }
}
