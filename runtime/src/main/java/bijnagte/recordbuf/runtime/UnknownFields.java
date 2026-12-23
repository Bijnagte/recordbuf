package bijnagte.recordbuf.runtime;

import com.google.protobuf.ByteString;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.UnknownFieldSet;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The always-on, record-local carrier of the fields a decode saw on the wire that its schema does
 * not model. It rides on every generated record as a component; messages that see nothing unknown
 * hold the shared {@link #empty()}, so the common case pays nothing.
 *
 * <p>Mirroring protobuf-java's unknown-field semantics, it keeps captured fields in wire order,
 * preserves repeats (each occurrence of a field number is a separate {@link UnknownField}), and is
 * immutable once built. A decoded record re-emits its unknown fields on encode, so a message read
 * through an older schema survives a round-trip byte-for-byte. Nested records carry their own
 * independently: a nested message's unknown fields are captured and re-emitted by that nested
 * record's own codec, invisible to the outer codec.
 */
public final class UnknownFields {

  /**
   * The shared empty carrier. The component default for every record and the value of any decode
   * that saw nothing unknown; identity-equal so no per-record allocation is needed when there is
   * nothing to carry.
   */
  public static final UnknownFields EMPTY = new UnknownFields(List.of());

  private final List<UnknownField> fields;

  private UnknownFields(List<UnknownField> fields) {
    this.fields = List.copyOf(fields);
  }

  /** The shared empty carrier ({@link #EMPTY}). */
  public static UnknownFields empty() {
    return EMPTY;
  }

  /**
   * A carrier built from {@code fields} in their iteration order, defensively copied.
   *
   * <p>Generated converters use this to build a record's {@code unknownFields} component from an
   * external representation of the captured entries (e.g. the Avro bridge's entry records) without
   * widening the carrier's canonical-constructor API. An empty input returns the shared {@link
   * #empty()} instance (preserving its identity-equal fast path); the result is never {@code null}.
   *
   * @param fields the captured entries, in wire order; must not be {@code null} nor contain {@code
   *     null} entries
   * @return a carrier holding a defensive copy of {@code fields} (the shared {@link #empty()} for
   *     an empty input)
   */
  public static UnknownFields of(Iterable<UnknownField> fields) {
    List<UnknownField> copy = new ArrayList<>();
    for (UnknownField field : fields) {
      copy.add(field);
    }
    if (copy.isEmpty()) {
      return EMPTY;
    }
    return new UnknownFields(copy);
  }

  /**
   * Convert a protobuf-java {@link UnknownFieldSet} to a recordbuf {@link UnknownFields}.
   *
   * <p>Iterates the protobuf-java field map and reconstructs the exact post-tag value bytes for
   * each captured entry. Wire order is not preserved (protobuf-java groups by field number), but
   * every field's tag and value bytes are exact.
   *
   * @param proto the protobuf-java unknown-field set; may be {@code null} or empty
   * @return a recordbuf carrier holding the same fields (the shared {@link #empty()} for a null or
   *     empty input)
   */
  public static UnknownFields fromProto(@Nullable UnknownFieldSet proto) {
    // Not proto.isEmpty(): protobuf-java 3 does not have it.
    if (proto == null || proto.asMap().isEmpty()) {
      return EMPTY;
    }
    List<UnknownField> fields = new ArrayList<>();
    for (var entry : proto.asMap().entrySet()) {
      int fieldNumber = entry.getKey();
      UnknownFieldSet.Field f = entry.getValue();
      for (long v : f.getVarintList()) {
        fields.add(new UnknownField(fieldNumber, WireType.VARINT, varintBytes(v)));
      }
      for (int v : f.getFixed32List()) {
        fields.add(new UnknownField(fieldNumber, WireType.FIXED32, fixed32Bytes(v)));
      }
      for (long v : f.getFixed64List()) {
        fields.add(new UnknownField(fieldNumber, WireType.I64, fixed64Bytes(v)));
      }
      for (ByteString v : f.getLengthDelimitedList()) {
        byte[] content = v.toByteArray();
        fields.add(
            new UnknownField(fieldNumber, WireType.LENGTH_DELIMITED, prependVarintLength(content)));
      }
      for (UnknownFieldSet group : f.getGroupList()) {
        byte[] end = varintBytes(WireType.END_GROUP.tagFor(fieldNumber) & 0xFFFFFFFFL);
        fields.add(
            new UnknownField(
                fieldNumber, WireType.START_GROUP, Wire.concat(group.toByteArray(), end)));
      }
    }
    return fields.isEmpty() ? EMPTY : new UnknownFields(fields);
  }

  /**
   * The total serialized size in bytes of all captured fields (tag + value for each).
   *
   * <p>Used by the two-pass encode to size the output buffer before writing.
   *
   * @return the number of bytes this carrier would occupy on the wire
   */
  public int getSerializedSize() {
    int size = 0;
    for (UnknownField f : fields) {
      size += CodedOutputStream.computeTagSize(f.fieldNumber());
      size += f.value().length;
    }
    return size;
  }

  /**
   * This carrier followed by {@code other}'s fields.
   *
   * @param other the fields to append
   * @return this carrier when {@code other} is empty, else the combined carrier
   */
  public UnknownFields plus(UnknownFields other) {
    if (other.isEmpty()) {
      return this;
    }
    if (isEmpty()) {
      return other;
    }
    List<UnknownField> all = new ArrayList<>(fields);
    all.addAll(other.fields);
    return new UnknownFields(all);
  }

  /**
   * This carrier without the varints of the given fields. A record uses it for an enum field that
   * holds a number no constant has, once the field gets a value: the number is written after the
   * known fields, so keeping it would override the new value for every reader.
   *
   * @param fieldNumbers the numbers of the fields that have a value now
   * @return this carrier when it holds none of them, else a carrier with the rest
   */
  public UnknownFields withoutVarints(int... fieldNumbers) {
    if (isEmpty()) {
      return this;
    }
    List<UnknownField> kept = new ArrayList<>(fields);
    for (int number : fieldNumbers) {
      kept.removeIf(f -> f.fieldNumber() == number && f.wireType() == WireType.VARINT);
    }
    if (kept.size() == fields.size()) {
      return this;
    }
    return kept.isEmpty() ? EMPTY : new UnknownFields(kept);
  }

  /**
   * Whether this carrier holds nothing to re-emit.
   *
   * @return {@code true} when this carrier holds nothing to re-emit.
   */
  public boolean isEmpty() {
    return fields.isEmpty();
  }

  /**
   * A fresh accumulator for a decode loop. Generated codecs obtain one via {@link Builder} before
   * the {@code while (!isAtEnd())} loop and hand its {@link Builder#build() result} to the record's
   * constructor as the {@code unknownFields} component.
   */
  public static Builder builder() {
    return new Builder();
  }

  /** The captured fields in wire order, most-recently-seen last. */
  public List<UnknownField> fields() {
    return fields;
  }

  /**
   * Value equality by captured content, per the carrier's purpose: two decoded records that saw the
   * same unknown fields compare equal regardless of the fresh per-decode carrier instances. A
   * carrier that saw nothing is equal only to {@link #empty()}.
   */
  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (!(o instanceof UnknownFields that)) {
      return false;
    }
    return fields.equals(that.fields);
  }

  @Override
  public int hashCode() {
    return fields.hashCode();
  }

  @Override
  public String toString() {
    return "UnknownFields" + fields;
  }

  /**
   * Re-emit every captured field's bytes onto {@code out}, in wire order, as each field's tag then
   * its exact post-tag value.
   */
  public void writeTo(CodedOutputStream out) throws IOException {
    for (UnknownField f : fields) {
      out.writeTag(f.fieldNumber(), f.wireType().code());
      out.writeRawBytes(f.value());
    }
  }

  /**
   * Convert this carrier to a protobuf-java {@link UnknownFieldSet}: the inverse of {@link
   * #fromProto}. Generated {@code Interop.to} uses it so unknown fields survive the round trip.
   *
   * @return the equivalent protobuf-java unknown-field set (the default instance when empty)
   */
  public UnknownFieldSet toProto() {
    if (fields.isEmpty()) {
      return UnknownFieldSet.getDefaultInstance();
    }
    try {
      byte[] bytes = new byte[getSerializedSize()];
      CodedOutputStream out = CodedOutputStream.newInstance(bytes);
      writeTo(out);
      out.checkNoSpaceLeft();
      return UnknownFieldSet.parseFrom(bytes);
    } catch (IOException e) {
      throw new IllegalStateException("unknown fields are not valid wire data", e);
    }
  }

  private static byte[] varintBytes(long v) {
    int[] buf = new int[10];
    int n = 0;
    long v0 = v;
    while (true) {
      if ((v0 & ~0x7FL) == 0) {
        buf[n++] = (int) v0;
        break;
      }
      buf[n++] = (int) ((v0 & 0x7F) | 0x80);
      v0 >>>= 7;
    }
    byte[] out = new byte[n];
    for (int i = 0; i < n; i++) {
      out[i] = (byte) buf[i];
    }
    return out;
  }

  private static byte[] fixed32Bytes(int v) {
    return new byte[] {(byte) v, (byte) (v >>> 8), (byte) (v >>> 16), (byte) (v >>> 24)};
  }

  private static byte[] fixed64Bytes(long v) {
    byte[] out = new byte[8];
    for (int i = 0; i < 8; i++) {
      out[i] = (byte) (v >>> (8 * i));
    }
    return out;
  }

  private static byte[] prependVarintLength(byte[] content) {
    byte[] len = varintBytes(content.length & 0xFFFFFFFFL);
    byte[] out = new byte[len.length + content.length];
    System.arraycopy(len, 0, out, 0, len.length);
    System.arraycopy(content, 0, out, len.length, content.length);
    return out;
  }

  /**
   * A mutable accumulator the generated decode loop captures into, one {@link UnknownField} per
   * unknown wire value, in wire order, then {@link #build()}'s into an immutable {@link
   * UnknownFields}.
   */
  public static final class Builder {

    /**
     * Captured so far; {@code null} until the first unknown field is seen, so the common all-known
     * decode loop allocates no list. This accumulator is never stored as a record component (its
     * {@link #build()} result is the stable value a record holds), so the escape is local and fine.
     */
    @Nullable private List<UnknownField> fields;

    private Builder() {
      this.fields = null;
    }

    /**
     * Capture the unknown field whose tag {@code tag} was just read from {@code in} into this
     * accumulator. The value's raw bytes are read on demand from the stream and stored; a {@code
     * VARINT} field yields its varint bytes, an {@code I64} its 8 raw bytes, and a {@code
     * LENGTH_DELIMITED} its length prefix plus content, a group its fields and end tag — for a
     * byte-identical re-emit on encode.
     *
     * @param in the decode stream, positioned just past the field's tag
     * @param tag the raw tag varint, whose low bits give the wire type
     * @return this builder, for chaining
     * @throws IOException if the stream ends before the value is fully read
     */
    public Builder add(CodedInputStream in, int tag) throws IOException {
      WireType wireType = WireType.fromTag(tag);
      byte[] value =
          switch (wireType) {
            case VARINT -> varint64Bytes(in.readRawVarint64());
            case I64 -> in.readRawBytes(8);
            case LENGTH_DELIMITED -> {
              int len = in.readRawVarint32();
              byte[] content = in.readRawBytes(len);
              yield concat(varint32Bytes(len), content);
            }
            case START_GROUP -> Groups.capture(in, tag);
            case END_GROUP -> throw Groups.unexpectedEnd();
            case FIXED32 -> in.readRawBytes(4);
          };
      int fieldNumber = tag >>> 3;
      if (fields == null) {
        fields = new ArrayList<>(2);
      }
      fields.add(new UnknownField(fieldNumber, wireType, value));
      return this;
    }

    /**
     * Append a field that was already captured.
     *
     * @param field the field
     * @return this builder, for chaining
     */
    public Builder add(UnknownField field) {
      if (fields == null) {
        fields = new ArrayList<>(2);
      }
      fields.add(field);
      return this;
    }

    /**
     * Capture a varint field that was already read, as the decode loop does for an enum number no
     * constant has: the field is kept so it re-emits on encode, as a proto2 parser keeps an unknown
     * enum value.
     *
     * @param fieldNumber the field number
     * @param value the varint value; a negative {@code int} enum number is passed sign-extended
     * @return this builder, for chaining
     */
    public Builder addVarint(int fieldNumber, long value) {
      if (fields == null) {
        fields = new ArrayList<>(2);
      }
      fields.add(new UnknownField(fieldNumber, WireType.VARINT, varint64Bytes(value)));
      return this;
    }

    /**
     * Finish capturing: an empty accumulator yields the shared {@link #empty()} instead of
     * allocating a fresh empty carrier.
     */
    public UnknownFields build() {
      if (fields == null || fields.isEmpty()) {
        return EMPTY;
      }
      return new UnknownFields(fields);
    }

    private static byte[] concat(byte[] prefix, byte[] content) {
      byte[] out = new byte[prefix.length + content.length];
      System.arraycopy(prefix, 0, out, 0, prefix.length);
      System.arraycopy(content, 0, out, prefix.length, content.length);
      return out;
    }

    private static byte[] varint32Bytes(int v) {
      return varint64Bytes(v & 0xFFFFFFFFL);
    }

    private static byte[] varint64Bytes(long v) {
      int[] buf = new int[10];
      int n = 0;
      long v0 = v;
      while (true) {
        if ((v0 & ~0x7FL) == 0) {
          buf[n++] = (int) v0;
          break;
        }
        buf[n++] = (int) ((v0 & 0x7F) | 0x80);
        v0 >>>= 7;
      }
      byte[] out = new byte[n];
      for (int i = 0; i < n; i++) {
        out[i] = (byte) buf[i];
      }
      return out;
    }
  }
}
