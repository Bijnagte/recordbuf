package bijnagte.recordbuf.runtime;

import com.google.protobuf.ByteString;
import com.google.protobuf.ProtocolStringList;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the strings of a protobuf-java message whose schema does not check UTF-8, as in proto2.
 * protobuf-java keeps the bytes of such a field, but its getter replaces what is not valid, and the
 * record would then write other bytes than it was given. So these methods fail, as decoding the
 * message does.
 */
public final class ProtobufJavaStrings {

  private ProtobufJavaStrings() {}

  /**
   * The string {@code bytes} encode.
   *
   * @param field the name of the field, for the message
   * @throws IllegalArgumentException if they are not valid UTF-8
   */
  public static String valid(ByteString bytes, String field) {
    if (!bytes.isValidUtf8()) {
      throw new IllegalArgumentException(
          "field " + field + " is not valid UTF-8, so it cannot be a Java String");
    }
    return bytes.toStringUtf8();
  }

  /** As {@link #valid(ByteString, String)}, for each element of a repeated field. */
  @SuppressWarnings("NonApiType") // A List<String> does not have the bytes.
  public static List<String> valid(ProtocolStringList strings, String field) {
    List<String> valid = new ArrayList<>(strings.size());
    for (ByteString bytes : strings.asByteStringList()) {
      valid.add(valid(bytes, field));
    }
    return valid;
  }
}
