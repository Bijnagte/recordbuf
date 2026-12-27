package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * U3 of the Jakarta validation plan: the generator reads the per-field {@code
 * (recordbuf.constraints)} option (tag 50013, a nested {@code FieldConstraints} message), puts it
 * on {@link Field#constraints()}, rejects constraints that do not fit the field's type, and reports
 * {@link ProtoFile#usesConstraints()}.
 */
@SuppressWarnings("BadImport")
class ConstraintOptionLoadTest {

  private static final int CONSTRAINTS_TAG = 50013;
  private static final int NOT_NULL = 1;
  private static final int NOT_BLANK = 2;
  private static final int NOT_EMPTY = 3;
  private static final int UNIQUE_ITEMS = 16;
  private static final int SIZE = 4;
  private static final int MIN = 5;
  private static final int MAX = 6;
  private static final int PATTERN = 7;
  private static final int EMAIL = 8;
  private static final int POSITIVE = 9;
  private static final int PAST = 10;
  private static final int FUTURE = 11;
  private static final int VALID = 12;
  private static final int ITEMS = 13;
  private static final int KEYS = 14;
  private static final int VALUES = 15;

  // --- option encoding -----------------------------------------------------------------

  private static UnknownFieldSet.Builder constraints() {
    return UnknownFieldSet.newBuilder();
  }

  private static UnknownFieldSet.Builder flag(UnknownFieldSet.Builder b, int number) {
    return b.addField(number, UnknownFieldSet.Field.newBuilder().addVarint(1).build());
  }

  private static UnknownFieldSet.Builder varint(UnknownFieldSet.Builder b, int number, long v) {
    return b.addField(number, UnknownFieldSet.Field.newBuilder().addVarint(v).build());
  }

  private static UnknownFieldSet.Builder nested(
      UnknownFieldSet.Builder b, int number, UnknownFieldSet inner) {
    return b.addField(
        number,
        UnknownFieldSet.Field.newBuilder().addLengthDelimited(inner.toByteString()).build());
  }

  private static UnknownFieldSet.Builder size(
      UnknownFieldSet.Builder b, @Nullable Integer min, @Nullable Integer max) {
    UnknownFieldSet.Builder size = UnknownFieldSet.newBuilder();
    if (min != null) {
      varint(size, 1, min);
    }
    if (max != null) {
      varint(size, 2, max);
    }
    return nested(b, SIZE, size.build());
  }

  private static UnknownFieldSet.Builder pattern(
      UnknownFieldSet.Builder b, String regexp, long... flags) {
    UnknownFieldSet.Builder p =
        UnknownFieldSet.newBuilder()
            .addField(
                1,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(ByteString.copyFromUtf8(regexp))
                    .build());
    for (long f : flags) {
      p.mergeField(2, UnknownFieldSet.Field.newBuilder().addVarint(f).build());
    }
    return nested(b, PATTERN, p.build());
  }

  private static FieldOptions options(UnknownFieldSet... entries) {
    UnknownFieldSet.Field.Builder field = UnknownFieldSet.Field.newBuilder();
    for (UnknownFieldSet entry : entries) {
      field.addLengthDelimited(entry.toByteString());
    }
    return FieldOptions.newBuilder()
        .setUnknownFields(
            UnknownFieldSet.newBuilder().addField(CONSTRAINTS_TAG, field.build()).build())
        .build();
  }

  // --- descriptor construction ---------------------------------------------------------

  private static FieldDescriptorProto field(String name, Type type, Label label) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(1)
        .setLabel(label)
        .setType(type)
        .build();
  }

  private static FieldDescriptorProto withOptions(FieldDescriptorProto f, FieldOptions o) {
    return f.toBuilder().setOptions(o).build();
  }

  private static FieldDescriptorProto messageField(String name, String typeName) {
    return field(name, Type.TYPE_MESSAGE, Label.LABEL_OPTIONAL).toBuilder()
        .setTypeName(typeName)
        .build();
  }

  private static ProtoFile load(DescriptorProto message) {
    return Protos.load(
        new FileTable(""),
        "pkg",
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("c.proto")
            .setPackage("pkg")
            .addMessageType(message)
            .build());
  }

  private static Field loaded(FieldDescriptorProto f) {
    return load(DescriptorProto.newBuilder().setName("M").addField(f).build())
        .messages()
        .get(0)
        .fields()
        .get(0);
  }

  private static Constraints constraintsOn(
      Type type, UnknownFieldSet.Builder constraints, UnaryOperator<FieldDescriptorProto> shape) {
    Field f =
        loaded(
            shape.apply(
                withOptions(field("x", type, Label.LABEL_OPTIONAL), options(constraints.build()))));
    assertNotNull(f.constraints());
    return f.constraints();
  }

  private static Constraints constraintsOn(Type type, UnknownFieldSet.Builder constraints) {
    return constraintsOn(type, constraints, UnaryOperator.identity());
  }

  private static IllegalStateException rejected(FieldDescriptorProto f) {
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> loaded(f));
    String m = e.getMessage();
    assertNotNull(m);
    assertTrue(m.contains("recordbuf.constraints"), m);
    assertTrue(m.contains("\"x\""), m);
    return e;
  }

  private static FieldDescriptorProto constrained(
      Type type, Label label, UnknownFieldSet.Builder constraints) {
    return withOptions(field("x", type, label), options(constraints.build()));
  }

  private static Constraints constraintsOf(Field f) {
    return Objects.requireNonNull(f.constraints(), "constraints of " + f.name());
  }

  private static String messageOf(IllegalStateException e) {
    return Objects.requireNonNull(e.getMessage());
  }

  // --- loading -------------------------------------------------------------------------

  @Test
  void notNullLoads() {
    assertTrue(constraintsOn(Type.TYPE_INT32, flag(constraints(), NOT_NULL)).notNull());
  }

  @Test
  void notBlankLoads() {
    Constraints c = constraintsOn(Type.TYPE_STRING, flag(constraints(), NOT_BLANK));
    assertTrue(c.notBlank());
    assertFalse(c.notNull());
  }

  @Test
  void notEmptyLoads() {
    assertTrue(constraintsOn(Type.TYPE_STRING, flag(constraints(), NOT_EMPTY)).notEmpty());
  }

  @Test
  void sizeWithBothBoundsLoads() {
    Constraints c = constraintsOn(Type.TYPE_STRING, size(constraints(), 1, 64));
    assertEquals(1, c.sizeMin());
    assertEquals(64, c.sizeMax());
    assertTrue(c.hasSize());
  }

  @Test
  void sizeWithOnlyMinLoads() {
    Constraints c = constraintsOn(Type.TYPE_STRING, size(constraints(), 1, null));
    assertEquals(1, c.sizeMin());
    assertNull(c.sizeMax());
  }

  @Test
  void minAndMaxLoadSigned() {
    Constraints c =
        constraintsOn(Type.TYPE_INT64, varint(varint(constraints(), MIN, -5), MAX, 100));
    assertEquals(-5L, c.min());
    assertEquals(100L, c.max());
  }

  @Test
  void patternWithFlagsLoads() {
    Constraints c = constraintsOn(Type.TYPE_STRING, pattern(constraints(), "[a-z]+", 2, 5));
    assertEquals("[a-z]+", c.pattern());
    assertEquals(
        List.of(Constraints.PatternFlag.CASE_INSENSITIVE, Constraints.PatternFlag.DOTALL),
        c.patternFlags());
  }

  @Test
  void packedPatternFlagsLoad() {
    UnknownFieldSet inner =
        UnknownFieldSet.newBuilder()
            .addField(
                1,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(ByteString.copyFromUtf8("a+"))
                    .build())
            .addField(
                2,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(ByteString.copyFrom(new byte[] {1, 4}))
                    .build())
            .build();
    Constraints c = constraintsOn(Type.TYPE_STRING, nested(constraints(), PATTERN, inner));
    assertEquals(
        List.of(Constraints.PatternFlag.UNIX_LINES, Constraints.PatternFlag.MULTILINE),
        c.patternFlags());
  }

  @Test
  void emailLoads() {
    assertTrue(constraintsOn(Type.TYPE_STRING, flag(constraints(), EMAIL)).email());
  }

  @Test
  void positiveLoadsOnIntegerAndFloatingPoint() {
    assertTrue(constraintsOn(Type.TYPE_SINT32, flag(constraints(), POSITIVE)).positive());
    assertTrue(constraintsOn(Type.TYPE_DOUBLE, flag(constraints(), POSITIVE)).positive());
  }

  @Test
  void pastAndFutureLoadOnTimestamp() {
    Constraints past =
        constraintsOn(
            Type.TYPE_MESSAGE,
            flag(constraints(), PAST),
            f -> f.toBuilder().setTypeName(".google.protobuf.Timestamp").build());
    assertTrue(past.past());
    Constraints future =
        constraintsOn(
            Type.TYPE_MESSAGE,
            flag(constraints(), FUTURE),
            f -> f.toBuilder().setTypeName(".google.protobuf.Timestamp").build());
    assertTrue(future.future());
  }

  @Test
  void validLoadsOnMessageField() {
    Constraints c =
        constraintsOn(
            Type.TYPE_MESSAGE,
            flag(constraints(), VALID),
            f -> f.toBuilder().setTypeName(".pkg.Other").build());
    assertTrue(c.valid());
  }

  @Test
  void twoEntriesMerge() {
    FieldDescriptorProto f =
        withOptions(
            field("x", Type.TYPE_STRING, Label.LABEL_OPTIONAL),
            options(
                flag(size(constraints(), 1, null), NOT_BLANK).build(),
                size(flag(constraints(), EMAIL), null, 9).build()));
    Constraints c = loaded(f).constraints();
    assertNotNull(c);
    assertTrue(c.notBlank());
    assertTrue(c.email());
    assertEquals(1, c.sizeMin());
    assertEquals(9, c.sizeMax());
  }

  @Test
  void laterEntryWinsForScalars() {
    FieldDescriptorProto f =
        withOptions(
            field("x", Type.TYPE_INT32, Label.LABEL_OPTIONAL),
            options(varint(constraints(), MIN, 1).build(), varint(constraints(), MIN, 7).build()));
    assertEquals(7L, constraintsOf(loaded(f)).min());
  }

  @Test
  void absentOptionLeavesConstraintsNull() {
    assertNull(loaded(field("x", Type.TYPE_STRING, Label.LABEL_OPTIONAL)).constraints());
  }

  @Test
  void allFalseOptionLeavesConstraintsNull() {
    FieldDescriptorProto f =
        constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, varint(constraints(), NOT_BLANK, 0));
    assertNull(loaded(f).constraints());
  }

  @Test
  void notEmptyAndSizeLoadOnRepeatedString() {
    Constraints c =
        loaded(
                constrained(
                    Type.TYPE_STRING,
                    Label.LABEL_REPEATED,
                    size(flag(constraints(), NOT_EMPTY), 1, 3)))
            .constraints();
    assertNotNull(c);
    assertTrue(c.notEmpty());
    assertEquals(3, c.sizeMax());
  }

  @Test
  void uniqueItemsLoadsOnARepeatedFieldOnly() {
    UnknownFieldSet.Builder unique = flag(constraints(), UNIQUE_ITEMS);

    assertTrue(
        constraintsOf(loaded(constrained(Type.TYPE_STRING, Label.LABEL_REPEATED, unique)))
            .uniqueItems());
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, unique));
    rejected(
        constrained(
            Type.TYPE_STRING, Label.LABEL_REPEATED, nested(constraints(), ITEMS, unique.build())));
    assertThrows(
        IllegalStateException.class,
        () -> load(mapOwner(Type.TYPE_INT32, "", flag(constraints(), UNIQUE_ITEMS).build())));
  }

  @Test
  void validLoadsOnRepeatedMessage() {
    FieldDescriptorProto f =
        constrained(Type.TYPE_MESSAGE, Label.LABEL_REPEATED, flag(constraints(), VALID)).toBuilder()
            .setTypeName(".pkg.Other")
            .build();
    assertTrue(constraintsOf(loaded(f)).valid());
  }

  // --- format fields (java_type) ---------------------------------------------------------

  private static FieldDescriptorProto formatField(UnknownFieldSet.Builder constraints) {
    UnknownFieldSet unknown =
        UnknownFieldSet.newBuilder()
            .addField(
                CONSTRAINTS_TAG,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(constraints.build().toByteString())
                    .build())
            .addField(
                50010,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(ByteString.copyFromUtf8("java.time.LocalDate"))
                    .build())
            .build();
    return field("x", Type.TYPE_STRING, Label.LABEL_OPTIONAL).toBuilder()
        .setProto3Optional(true)
        .setOptions(FieldOptions.newBuilder().setUnknownFields(unknown))
        .build();
  }

  @Test
  void stringOnlyConstraintsAreRejectedOnAFormatField() {
    rejected(formatField(flag(constraints(), NOT_BLANK)));
    rejected(formatField(flag(constraints(), NOT_EMPTY)));
    rejected(formatField(flag(constraints(), EMAIL)));
    rejected(formatField(size(constraints(), 1, 2)));
    rejected(formatField(pattern(constraints(), "a+")));
  }

  @Test
  void notNullStillLoadsOnAFormatField() {
    assertTrue(constraintsOf(loaded(formatField(flag(constraints(), NOT_NULL)))).notNull());
  }

  // --- maps ----------------------------------------------------------------------------

  private static DescriptorProto mapOwner(Type valueType, String valueTypeName, UnknownFieldSet c) {
    FieldDescriptorProto.Builder value =
        field("value", valueType, Label.LABEL_OPTIONAL).toBuilder().setNumber(2);
    if (!valueTypeName.isEmpty()) {
      value.setTypeName(valueTypeName);
    }
    DescriptorProto entry =
        DescriptorProto.newBuilder()
            .setName("XEntry")
            .addField(field("key", Type.TYPE_STRING, Label.LABEL_OPTIONAL))
            .addField(value)
            .setOptions(MessageOptions.newBuilder().setMapEntry(true))
            .build();
    return DescriptorProto.newBuilder()
        .setName("M")
        .addNestedType(entry)
        .addField(
            withOptions(
                messageField("x", ".pkg.M.XEntry").toBuilder()
                    .setLabel(Label.LABEL_REPEATED)
                    .build(),
                options(c)))
        .build();
  }

  @Test
  void mapTakesNotEmptyAndSize() {
    Field f =
        load(mapOwner(Type.TYPE_INT32, "", size(flag(constraints(), NOT_EMPTY), 1, 2).build()))
            .messages()
            .get(0)
            .fields()
            .get(0);
    assertTrue(f.isMap());
    assertTrue(constraintsOf(f).notEmpty());
    assertEquals(2, constraintsOf(f).sizeMax());
  }

  @Test
  void mapOfMessagesTakesValid() {
    Field f =
        load(mapOwner(Type.TYPE_MESSAGE, ".pkg.M", flag(constraints(), VALID).build()))
            .messages()
            .get(0)
            .fields()
            .get(0);
    assertTrue(constraintsOf(f).valid());
  }

  @Test
  void validOnMapOfScalarsFails() {
    assertThrows(
        IllegalStateException.class,
        () -> load(mapOwner(Type.TYPE_INT32, "", flag(constraints(), VALID).build())));
  }

  @Test
  void notNullOnMapFails() {
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> load(mapOwner(Type.TYPE_INT32, "", flag(constraints(), NOT_NULL).build())));
    assertTrue(messageOf(e).contains("constrain what it holds with items"));
  }

  // --- elements ---

  private static UnknownFieldSet.Builder on(int member, UnknownFieldSet.Builder element) {
    return nested(constraints(), member, element.build());
  }

  @Test
  void repeatedFieldTakesItems() {
    Field f =
        loaded(
            constrained(
                Type.TYPE_STRING, Label.LABEL_REPEATED, on(ITEMS, flag(constraints(), EMAIL))));

    Constraints items = Objects.requireNonNull(constraintsOf(f).items());
    assertTrue(items.email());
    assertFalse(constraintsOf(f).email());
  }

  @Test
  void mapTakesKeysAndValues() {
    UnknownFieldSet.Builder both = on(KEYS, flag(constraints(), NOT_BLANK));
    nested(both, VALUES, varint(constraints(), MIN, 1).build());
    Field f = load(mapOwner(Type.TYPE_INT32, "", both.build())).messages().get(0).fields().get(0);

    assertTrue(Objects.requireNonNull(constraintsOf(f).keys()).notBlank());
    assertEquals(1L, Objects.requireNonNull(constraintsOf(f).values()).min());
  }

  @Test
  void anElementConstraintMustFitTheElementType() {
    IllegalStateException e =
        rejected(
            constrained(
                Type.TYPE_INT32, Label.LABEL_REPEATED, on(ITEMS, flag(constraints(), EMAIL))));

    assertTrue(messageOf(e).contains("items.email"), messageOf(e));
  }

  @Test
  void notNullValidAndNestedElementsFailOnAnElement() {
    for (UnknownFieldSet.Builder element :
        List.of(
            flag(constraints(), NOT_NULL),
            flag(constraints(), VALID),
            on(ITEMS, flag(constraints(), EMAIL)))) {
      rejected(constrained(Type.TYPE_STRING, Label.LABEL_REPEATED, on(ITEMS, element)));
    }
  }

  @Test
  void elementMembersFailOnTheWrongKindOfField() {
    UnknownFieldSet.Builder email = flag(constraints(), EMAIL);
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, on(ITEMS, email)));
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_REPEATED, on(KEYS, email)));
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_REPEATED, on(VALUES, email)));
    assertThrows(
        IllegalStateException.class,
        () -> load(mapOwner(Type.TYPE_STRING, "", on(ITEMS, email).build())));
  }

  // --- oneof and usesConstraints -------------------------------------------------------

  private static DescriptorProto oneofMessage(boolean constrained) {
    FieldDescriptorProto member = field("name", Type.TYPE_STRING, Label.LABEL_OPTIONAL);
    if (constrained) {
      member = withOptions(member, options(flag(constraints(), NOT_BLANK).build()));
    }
    return DescriptorProto.newBuilder()
        .setName("M")
        .addOneofDecl(OneofDescriptorProto.newBuilder().setName("choice"))
        .addField(member.toBuilder().setOneofIndex(0))
        .build();
  }

  @Test
  void oneofMemberConstraintsLoadAndCountAsUsed() {
    ProtoFile file = load(oneofMessage(true));
    Field member = file.messages().get(0).oneofs().get(0).members().get(0);
    assertTrue(constraintsOf(member).notBlank());
    assertTrue(file.usesConstraints());
  }

  @Test
  void oneofMemberMisuseFails() {
    FieldDescriptorProto member =
        constrained(Type.TYPE_INT32, Label.LABEL_OPTIONAL, flag(constraints(), EMAIL)).toBuilder()
            .setOneofIndex(0)
            .build();
    DescriptorProto m =
        DescriptorProto.newBuilder()
            .setName("M")
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("choice"))
            .addField(member)
            .build();
    assertThrows(IllegalStateException.class, () -> load(m));
  }

  @Test
  void usesConstraintsIsFalseWithoutTheOption() {
    assertFalse(load(oneofMessage(false)).usesConstraints());
  }

  @Test
  void usesConstraintsSeesNestedMessages() {
    DescriptorProto inner =
        DescriptorProto.newBuilder()
            .setName("Inner")
            .addField(
                constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, flag(constraints(), NOT_BLANK)))
            .build();
    DescriptorProto outer =
        DescriptorProto.newBuilder().setName("Outer").addNestedType(inner).build();
    assertTrue(load(outer).usesConstraints());
  }

  // --- applicability errors ------------------------------------------------------------

  @Test
  void emailOnInt32Fails() {
    assertTrue(
        messageOf(
                rejected(
                    constrained(Type.TYPE_INT32, Label.LABEL_OPTIONAL, flag(constraints(), EMAIL))))
            .contains("email"));
  }

  @Test
  void validOnStringFails() {
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, flag(constraints(), VALID)));
  }

  @Test
  void positiveOnStringFails() {
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, flag(constraints(), POSITIVE)));
  }

  @Test
  void pastOnInt64Fails() {
    rejected(constrained(Type.TYPE_INT64, Label.LABEL_OPTIONAL, flag(constraints(), PAST)));
  }

  @Test
  void pastOnNonTimestampMessageFails() {
    rejected(
        constrained(Type.TYPE_MESSAGE, Label.LABEL_OPTIONAL, flag(constraints(), PAST)).toBuilder()
            .setTypeName(".google.protobuf.Duration")
            .build());
  }

  @Test
  void minOnUnsignedFails() {
    rejected(constrained(Type.TYPE_UINT32, Label.LABEL_OPTIONAL, varint(constraints(), MIN, 1)));
  }

  @Test
  void notBlankOnRepeatedStringFails() {
    IllegalStateException e =
        rejected(
            constrained(Type.TYPE_STRING, Label.LABEL_REPEATED, flag(constraints(), NOT_BLANK)));
    assertTrue(messageOf(e).contains("constrain what it holds with items"));
  }

  @Test
  void sizeOnInt32Fails() {
    rejected(constrained(Type.TYPE_INT32, Label.LABEL_OPTIONAL, size(constraints(), 1, 2)));
  }

  @Test
  void notBlankOnJavaTypeStringFails() {
    FieldDescriptorProto f =
        constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, flag(constraints(), NOT_BLANK));
    FieldOptions both =
        f.getOptions().toBuilder()
            .setUnknownFields(
                f.getOptions().getUnknownFields().toBuilder()
                    .addField(
                        50010,
                        UnknownFieldSet.Field.newBuilder()
                            .addLengthDelimited(ByteString.copyFromUtf8("java.util.UUID"))
                            .build())
                    .build())
            .build();
    rejected(f.toBuilder().setOptions(both).build());
  }

  @Test
  void sizeMinGreaterThanMaxFails() {
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, size(constraints(), 5, 2)));
  }

  @Test
  void negativeSizeFails() {
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, size(constraints(), -1, null)));
  }

  @Test
  void invalidRegexpFails() {
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, pattern(constraints(), "[a-")));
  }

  @Test
  void emptyRegexpFails() {
    rejected(constrained(Type.TYPE_STRING, Label.LABEL_OPTIONAL, pattern(constraints(), "")));
  }
}
