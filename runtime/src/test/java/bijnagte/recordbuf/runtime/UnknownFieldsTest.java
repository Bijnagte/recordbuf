package bijnagte.recordbuf.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.UnknownFieldSet;
import java.util.ArrayList;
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
}
