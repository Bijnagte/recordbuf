package bijnagte.recordbuf.runtime;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.InvalidProtocolBufferException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.jspecify.annotations.Nullable;

/**
 * Reads a group (a field of wire type 3, delimited by an end tag) that no generated field models:
 * proto2 groups and editions {@code DELIMITED} messages. Groups nest, so the depth is checked
 * against the decode limit.
 */
final class Groups {

  private Groups() {}

  /** The bytes after the start tag {@code tag}, through the matching end tag. */
  static byte[] capture(CodedInputStream in, int tag) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    copy(in, out, Wire.tagFieldNumber(tag), DecodeScope.remainingDepth());
    out.flush();
    return bytes.toByteArray();
  }

  /**
   * A stream with the contents of the group that is next on {@code in}, after its start tag {@code
   * tag}, in the form of a length-delimited value: a length and that many bytes. What reads a
   * nested message or a well-known type from its length on can then read a group too.
   */
  static CodedInputStream asDelimited(CodedInputStream in, int tag) throws IOException {
    byte[] group = capture(in, tag);
    int length = group.length - CodedOutputStream.computeUInt32SizeNoTag(tag);
    byte[] prefix = new byte[CodedOutputStream.computeUInt32SizeNoTag(length)];
    CodedOutputStream.newInstance(prefix).writeUInt32NoTag(length);
    return CodedInputStream.newInstance(Wire.concat(prefix, group), 0, prefix.length + length);
  }

  /** Writes what {@code value} writes as one length-delimited field as a group instead. */
  static void write(CodedOutputStream out, int field, Wire.FieldWriter value) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    CodedOutputStream buffer = CodedOutputStream.newInstance(bytes);
    value.write(buffer);
    buffer.flush();
    CodedInputStream in = CodedInputStream.newInstance(bytes.toByteArray());
    Wire.readTag(in);
    int length = in.readRawVarint32();
    out.writeTag(field, WireType.START_GROUP.code());
    out.writeRawBytes(in.readRawBytes(length));
    out.writeTag(field, WireType.END_GROUP.code());
  }

  /** Reads past the group whose start tag is {@code tag}. */
  static void skip(CodedInputStream in, int tag) throws IOException {
    copy(in, null, Wire.tagFieldNumber(tag), DecodeScope.remainingDepth());
  }

  /** An end tag with no group open, or for another group than the open one. */
  static InvalidProtocolBufferException unexpectedEnd() {
    return new InvalidProtocolBufferException(
        "Protocol message end-group tag did not match expected tag.");
  }

  private static void copy(
      CodedInputStream in, @Nullable CodedOutputStream out, int field, int remainingDepth)
      throws IOException {
    if (remainingDepth <= 0) {
      throw new InvalidProtocolBufferException(
          "recursion depth of groups exceeds the decode limit");
    }
    while (true) {
      int tag = Wire.readTag(in);
      if (tag == 0) {
        throw new InvalidProtocolBufferException("Protocol message ended inside a group.");
      }
      if (out != null) {
        out.writeUInt32NoTag(tag);
      }
      switch (WireType.fromTag(tag)) {
        case VARINT -> {
          long value = in.readRawVarint64();
          if (out != null) {
            out.writeUInt64NoTag(value);
          }
        }
        case I64 -> copyBytes(in, out, 8);
        case FIXED32 -> copyBytes(in, out, 4);
        case LENGTH_DELIMITED -> {
          int length = in.readRawVarint32();
          if (out != null) {
            out.writeUInt32NoTag(length);
          }
          copyBytes(in, out, length);
        }
        case START_GROUP -> copy(in, out, Wire.tagFieldNumber(tag), remainingDepth - 1);
        case END_GROUP -> {
          if (Wire.tagFieldNumber(tag) != field) {
            throw unexpectedEnd();
          }
          return;
        }
      }
    }
  }

  private static void copyBytes(CodedInputStream in, @Nullable CodedOutputStream out, int length)
      throws IOException {
    if (out == null) {
      in.skipRawBytes(length);
    } else {
      out.writeRawBytes(in.readRawBytes(length));
    }
  }
}
