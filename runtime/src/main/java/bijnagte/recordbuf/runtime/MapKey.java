package bijnagte.recordbuf.runtime;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import java.io.IOException;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * How the key of a map entry is read and written, with one constant per key type a schema can have.
 * Generated code passes it where the runtime handles the entries of a map with enum values.
 *
 * @param <K> the Java type of the key
 */
public final class MapKey<K> {

  public static final MapKey<Integer> INT32 =
      new MapKey<>(
          WireType.VARINT,
          () -> 0,
          Integer::valueOf,
          String::valueOf,
          CodedInputStream::readInt32,
          (out, key) -> out.writeInt32(1, key));
  public static final MapKey<Integer> UINT32 =
      new MapKey<>(
          WireType.VARINT,
          () -> 0,
          Integer::valueOf,
          String::valueOf,
          CodedInputStream::readUInt32,
          (out, key) -> out.writeUInt32(1, key));
  public static final MapKey<Integer> SINT32 =
      new MapKey<>(
          WireType.VARINT,
          () -> 0,
          Integer::valueOf,
          String::valueOf,
          CodedInputStream::readSInt32,
          (out, key) -> out.writeSInt32(1, key));
  public static final MapKey<Integer> FIXED32 =
      new MapKey<>(
          WireType.FIXED32,
          () -> 0,
          Integer::valueOf,
          String::valueOf,
          CodedInputStream::readFixed32,
          (out, key) -> out.writeFixed32(1, key));
  public static final MapKey<Integer> SFIXED32 =
      new MapKey<>(
          WireType.FIXED32,
          () -> 0,
          Integer::valueOf,
          String::valueOf,
          CodedInputStream::readSFixed32,
          (out, key) -> out.writeSFixed32(1, key));
  public static final MapKey<Long> INT64 =
      new MapKey<>(
          WireType.VARINT,
          () -> 0L,
          Long::valueOf,
          String::valueOf,
          CodedInputStream::readInt64,
          (out, key) -> out.writeInt64(1, key));
  public static final MapKey<Long> UINT64 =
      new MapKey<>(
          WireType.VARINT,
          () -> 0L,
          Long::valueOf,
          String::valueOf,
          CodedInputStream::readUInt64,
          (out, key) -> out.writeUInt64(1, key));
  public static final MapKey<Long> SINT64 =
      new MapKey<>(
          WireType.VARINT,
          () -> 0L,
          Long::valueOf,
          String::valueOf,
          CodedInputStream::readSInt64,
          (out, key) -> out.writeSInt64(1, key));
  public static final MapKey<Long> FIXED64 =
      new MapKey<>(
          WireType.I64,
          () -> 0L,
          Long::valueOf,
          String::valueOf,
          CodedInputStream::readFixed64,
          (out, key) -> out.writeFixed64(1, key));
  public static final MapKey<Long> SFIXED64 =
      new MapKey<>(
          WireType.I64,
          () -> 0L,
          Long::valueOf,
          String::valueOf,
          CodedInputStream::readSFixed64,
          (out, key) -> out.writeSFixed64(1, key));
  public static final MapKey<Boolean> BOOL =
      new MapKey<>(
          WireType.VARINT,
          () -> false,
          Boolean::valueOf,
          String::valueOf,
          CodedInputStream::readBool,
          (out, key) -> out.writeBool(1, key));
  public static final MapKey<String> STRING =
      new MapKey<>(
          WireType.LENGTH_DELIMITED,
          () -> "",
          text -> text,
          key -> key,
          CodedInputStream::readStringRequireUtf8,
          (out, key) -> out.writeString(1, key));

  private interface Reader<K> {
    K read(CodedInputStream in) throws IOException;
  }

  private interface Writer<K> {
    void write(CodedOutputStream out, K key) throws IOException;
  }

  private final WireType wireType;
  private final Supplier<K> absent;
  private final Function<String, K> fromText;
  private final Function<K, String> toText;
  private final Reader<K> reader;
  private final Writer<K> writer;

  private MapKey(
      WireType wireType,
      Supplier<K> absent,
      Function<String, K> fromText,
      Function<K, String> toText,
      Reader<K> reader,
      Writer<K> writer) {
    this.wireType = wireType;
    this.absent = absent;
    this.fromText = fromText;
    this.toText = toText;
    this.reader = reader;
    this.writer = writer;
  }

  /**
   * This key held as another Java type, for a map with a {@code key_java_type}.
   *
   * @param parse from the type this key is read as
   * @param format the inverse of {@code parse}
   */
  public <T> MapKey<T> as(Function<K, T> parse, Function<T, K> format) {
    return new MapKey<>(
        wireType,
        () -> parse.apply(absent.get()),
        text -> parse.apply(fromText.apply(text)),
        key -> toText.apply(format.apply(key)),
        in -> parse.apply(reader.read(in)),
        (out, key) -> writer.write(out, format.apply(key)));
  }

  /** The key a JSON object has as {@code text}. */
  K fromText(String text) {
    return fromText.apply(text);
  }

  /** The key as a JSON object has it. */
  String toText(K key) {
    return toText.apply(key);
  }

  /** The tag of a key in its entry. */
  int tag() {
    return wireType.tagFor(1);
  }

  /** The key of an entry that has none on the wire. */
  K absent() {
    return absent.get();
  }

  /** The key next on {@code in}, after its tag. */
  K read(CodedInputStream in) throws IOException {
    return reader.read(in);
  }

  /** Writes the key and its tag. */
  void write(CodedOutputStream out, K key) throws IOException {
    writer.write(out, key);
  }
}
