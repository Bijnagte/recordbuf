package bijnagte.recordbuf.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.InvalidProtocolBufferException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Message fields between a start and an end tag. */
class GroupsTest {

  /** The start tag of field 3 in the group encoding. */
  private static final int START = 0x1b;

  @Test
  void aGroupReadsAsALengthDelimitedValue() throws IOException {
    // Field 3: { 1: 7, 4: { } }, then field 5: 1.
    CodedInputStream in = after(0x08, 7, 0x23, 0x24, 0x1c, 0x28, 1);

    byte[] value = Wire.readGroup(in, START).readByteArray();

    assertArrayEquals(new byte[] {0x08, 7, 0x23, 0x24}, value);
    assertEquals(0x28, Wire.readTag(in));
  }

  @Test
  void nothingFollowsTheValue() throws IOException {
    CodedInputStream group = Wire.readGroup(after(0x08, 7, 0x1c), START);
    group.readByteArray();

    assertTrue(group.isAtEnd());
  }

  @Test
  void aGroupIsWrittenBetweenItsTags() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    Wire.writeGroup(out, 2000, to -> to.writeByteArray(2000, new byte[] {0x08, 7}));
    out.flush();

    assertArrayEquals(
        new byte[] {(byte) 0x83, 0x7d, 0x08, 7, (byte) 0x84, 0x7d}, bytes.toByteArray());
    assertEquals(bytes.size(), Wire.groupSize(2000, 2));
  }

  @Test
  void aMalformedGroupIsAnInvalidMessage() {
    int[][] malformed = {
      {}, // cut off after the start tag
      {0x08, 7}, // never closed
      {0x24}, // closed by the end tag of another field
      {0x0a, 5, 1, 0x1c}, // a value that is cut off
      {0x23, 0x1c}, // the inner group is not closed
    };
    for (int[] content : malformed) {
      assertThrows(
          InvalidProtocolBufferException.class,
          () -> Wire.readGroup(after(content), START),
          Arrays.toString(content));
    }
  }

  @Test
  void groupsInGroupsStopAtTheDepthLimit() {
    int[] nested = new int[1 << 20];
    Arrays.fill(nested, START);

    assertThrows(InvalidProtocolBufferException.class, () -> Wire.readGroup(after(nested), START));
  }

  private static CodedInputStream after(int... bytes) {
    byte[] array = new byte[bytes.length];
    for (int i = 0; i < bytes.length; i++) {
      array[i] = (byte) bytes[i];
    }
    return CodedInputStream.newInstance(array);
  }
}
