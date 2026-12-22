package bijnagte.recordbuf.runtime;

import com.google.protobuf.CodedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The later occurrences of one message's singular message fields. Protobuf merges a field that
 * occurs again into the value already read, which is parsing the serialized forms one after the
 * other. A record cannot be merged into, so the bytes are collected here and decoded once, after
 * the last field: the work grows with the input, not with the number of occurrences times the
 * merged size.
 *
 * <p>A decode creates one only when a field actually occurs twice.
 */
public final class PendingMerges {

  /** The serialized form of a value already decoded. */
  @FunctionalInterface
  public interface Encoder<T> {
    byte[] encode(T value) throws IOException;
  }

  private final Map<Integer, ByteArrayOutputStream> fields = new HashMap<>(2);

  private PendingMerges() {}

  /**
   * Collects the occurrence of field {@code number} that is next on {@code in}. The first time, the
   * value already decoded, {@code held}, is written ahead of it.
   *
   * @return {@code merges}, or a new instance when it was null
   */
  public static <T> PendingMerges add(
      @Nullable PendingMerges merges, int number, T held, Encoder<T> encoder, CodedInputStream in)
      throws IOException {
    PendingMerges result = merges == null ? new PendingMerges() : merges;
    ByteArrayOutputStream bytes = result.fields.get(number);
    if (bytes == null) {
      bytes = new ByteArrayOutputStream();
      bytes.writeBytes(encoder.encode(held));
      result.fields.put(number, bytes);
    }
    bytes.writeBytes(in.readByteArray());
    return result;
  }

  /** Whether field {@code number} occurred more than once. */
  public boolean holds(int number) {
    return fields.containsKey(number);
  }

  /** The serialized form of all of field {@code number}'s occurrences. */
  public byte[] bytes(int number) {
    ByteArrayOutputStream bytes = fields.get(number);
    if (bytes == null) {
      throw new IllegalStateException("field " + number + " has nothing to merge");
    }
    return bytes.toByteArray();
  }

  /** Forgets field {@code number}: a oneof member that another member replaced. */
  public void discard(int number) {
    fields.remove(number);
  }
}
