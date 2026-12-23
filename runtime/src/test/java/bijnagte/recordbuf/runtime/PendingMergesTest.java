package bijnagte.recordbuf.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.InvalidProtocolBufferException;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** Collecting the later occurrences of a message field. */
class PendingMergesTest {

  @Test
  void occurrencesAreJoinedAfterTheHeldValue() throws IOException {
    PendingMerges merges = add(null, 0x08, 1);
    add(merges, 0x08, 2);

    assertArrayEquals(new byte[] {0x10, 5, 0x08, 1, 0x08, 2}, merges.bytes(3));
  }

  /** {@code 78} and {@code 79} are each cut off, but one after the other they are field 15. */
  @Test
  void malformedOccurrencesDoNotCombineIntoAValidOne() {
    assertThrows(InvalidProtocolBufferException.class, () -> add(null, 0x78));
  }

  /** Adds an occurrence of field 3 with these bytes. */
  private static PendingMerges add(@Nullable PendingMerges merges, int... occurrence)
      throws IOException {
    byte[] field = new byte[occurrence.length + 1];
    field[0] = (byte) occurrence.length;
    for (int i = 0; i < occurrence.length; i++) {
      field[i + 1] = (byte) occurrence[i];
    }
    return PendingMerges.add(
        merges, 3, "held", held -> new byte[] {0x10, 5}, CodedInputStream.newInstance(field));
  }
}
