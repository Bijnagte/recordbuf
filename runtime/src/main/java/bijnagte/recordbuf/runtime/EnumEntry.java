package bijnagte.recordbuf.runtime;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * An entry of a map with enum values as it is on the wire, where the value is a number the schema
 * may have no constant for.
 *
 * @param key the key
 * @param number the number of the value
 */
public record EnumEntry<K>(K key, int number) {

  private static final int VALUE_TAG = WireType.VARINT.tagFor(2);

  /**
   * Reads the length-delimited entry that is next on {@code in}. As in any message, the last key
   * and value count, and other fields are skipped.
   */
  public static <K> EnumEntry<K> read(CodedInputStream in, MapKey<K> key) throws IOException {
    return DecodeScope.delimited(in, entry -> readBody(entry, key));
  }

  static <K> EnumEntry<K> readBody(CodedInputStream in, MapKey<K> type) throws IOException {
    K key = null;
    int number = 0;
    for (int tag = Wire.readTag(in); tag != 0; tag = Wire.readTag(in)) {
      if (tag == type.tag()) {
        key = type.read(in);
      } else if (tag == VALUE_TAG) {
        number = in.readEnum();
      } else {
        Wire.skip(in, tag);
      }
    }
    return new EnumEntry<>(key == null ? type.absent() : key, number);
  }

  /** The entry without its length. */
  byte[] toByteArray(MapKey<K> type) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    type.write(out, key);
    out.writeEnum(2, number);
    out.flush();
    return bytes.toByteArray();
  }
}
