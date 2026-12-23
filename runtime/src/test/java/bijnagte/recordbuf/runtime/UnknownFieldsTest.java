package bijnagte.recordbuf.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link UnknownFields} carrier + the {@code of(Iterable)} factory the converters use. */
class UnknownFieldsTest {

  @Test
  void ofEmptyInputReturnsSharedEmpty() {
    assertSame(UnknownFields.empty(), UnknownFields.of(List.of()));
  }

  @Test
  void ofPreservesOrderAndContents() {
    UnknownField first = new UnknownField(7, WireType.VARINT, new byte[] {1});
    UnknownField second = new UnknownField(9, WireType.I64, new byte[] {2, 3});
    UnknownFields fields = UnknownFields.of(List.of(first, second));
    assertNotSame(UnknownFields.empty(), fields);
    assertEquals(List.of(first, second), fields.fields());
  }

  @Test
  void ofCopiesItsInput() {
    ArrayList<UnknownField> input = new ArrayList<>();
    input.add(new UnknownField(1, WireType.VARINT, new byte[] {5}));
    UnknownFields fields = UnknownFields.of(input);
    input.add(new UnknownField(2, WireType.VARINT, new byte[] {6}));
    assertEquals(1, fields.fields().size());
  }

  @Test
  void withoutVarintsDropsOnlyTheVarintsOfThoseFields() {
    UnknownField varint = new UnknownField(1, WireType.VARINT, new byte[] {5});
    UnknownField text = new UnknownField(1, WireType.LENGTH_DELIMITED, new byte[] {0});
    UnknownField other = new UnknownField(2, WireType.VARINT, new byte[] {5});
    UnknownFields fields = UnknownFields.of(List.of(varint, text, other, varint));

    assertEquals(List.of(text, other), fields.withoutVarints(1).fields());
    assertEquals(List.of(text), fields.withoutVarints(1, 2).fields());
    assertSame(fields, fields.withoutVarints(3));
    assertSame(UnknownFields.empty(), UnknownFields.of(List.of(varint)).withoutVarints(1));
  }

  @Test
  void emptyCarrierIsEmpty() {
    assertTrue(UnknownFields.empty().isEmpty());
  }

  @Test
  void fromProtoOfAnEmptySetIsTheSharedEmpty() {
    assertSame(UnknownFields.empty(), UnknownFields.fromProto(null));
    assertSame(
        UnknownFields.empty(), UnknownFields.fromProto(UnknownFieldSet.getDefaultInstance()));
  }

  @Test
  void fromProtoKeepsTheField() {
    UnknownFieldSet proto =
        UnknownFieldSet.newBuilder()
            .addField(7, UnknownFieldSet.Field.newBuilder().addVarint(1).build())
            .build();

    assertEquals(
        List.of(new UnknownField(7, WireType.VARINT, new byte[] {1})),
        UnknownFields.fromProto(proto).fields());
  }

  /** Field 3 as a group holding a varint, a string and a nested group. */
  private static final byte[] GROUP = {0x1b, 0x08, 0x07, 0x12, 0x01, 'a', 0x23, 0x24, 0x1c};

  @Test
  void aGroupIsKeptByteForByte() throws IOException {
    UnknownFields fields = capture(GROUP);

    assertEquals(WireType.START_GROUP, fields.fields().get(0).wireType());
    assertArrayEquals(GROUP, bytes(fields));
  }

  @Test
  void aGroupSurvivesProtobufJava() throws IOException {
    UnknownFieldSet proto = UnknownFieldSet.parseFrom(GROUP);

    assertEquals(capture(GROUP), UnknownFields.fromProto(proto));
    assertEquals(proto, capture(GROUP).toProto());
  }

  @Test
  void aMalformedGroupIsAnInvalidMessage() {
    byte[][] malformed = {
      {0x1c}, // an end tag alone
      {0x1b}, // never closed
      {0x1b, 0x24}, // closed by another field's end tag
      {0x1b, 0x12, 0x05, 'a'}, // cut off inside
    };
    for (byte[] message : malformed) {
      assertThrows(
          InvalidProtocolBufferException.class, () -> capture(message), Arrays.toString(message));
    }
  }

  @Test
  void deeplyNestedGroupsAreRejectedNotOverflowed() {
    byte[] nested = new byte[1 << 20];
    Arrays.fill(nested, (byte) 0x1b);

    assertThrows(InvalidProtocolBufferException.class, () -> capture(nested));
    assertThrows(
        InvalidProtocolBufferException.class,
        () -> Wire.skip(CodedInputStream.newInstance(nested, 1, nested.length - 1), 0x1b));
  }

  private static UnknownFields capture(byte[] message) throws IOException {
    CodedInputStream in = CodedInputStream.newInstance(message);
    UnknownFields.Builder unknown = UnknownFields.builder();
    for (int tag = Wire.readTag(in); tag != 0; tag = Wire.readTag(in)) {
      unknown.add(in, tag);
    }
    return unknown.build();
  }

  private static byte[] bytes(UnknownFields fields) throws IOException {
    byte[] bytes = new byte[fields.getSerializedSize()];
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    fields.writeTo(out);
    out.checkNoSpaceLeft();
    return bytes;
  }
}
