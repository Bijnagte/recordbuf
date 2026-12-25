package bijnagte.recordbuf.runtime;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.UnknownFieldSet;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;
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
 *
 * <p>The fields are held as their wire bytes, one block for all of them, so a message of many small
 * unknown fields takes about the memory it took on the wire. {@link #fields()} makes the {@link
 * UnknownField}s from it.
 *
 * <p>It can also hold names from JSON that the schema does not have, of enum constants and oneof
 * members, when an app chose to keep them. A name has no number, so it can be written to JSON but
 * not to the wire: {@link #requireNumbers()} fails then, and so does everything that writes this
 * carrier.
 */
public final class UnknownFields {

  /**
   * The shared empty carrier. The component default for every record and the value of any decode
   * that saw nothing unknown; identity-equal so no per-record allocation is needed when there is
   * nothing to carry.
   */
  public static final UnknownFields EMPTY = new UnknownFields(new byte[0], List.of());

  private static final int MAX_FIELD_NUMBER = (1 << 29) - 1;

  /** The fields as on the wire, a tag and a value each: whole fields only. Never written to. */
  private final byte[] wire;

  private final List<UnknownName> names;

  private UnknownFields(byte[] wire, List<UnknownName> names) {
    this.wire = wire;
    this.names = names;
  }

  /**
   * A name of an enum constant or oneof member the schema does not have.
   *
   * @param field the number of the enum field, 0 for a oneof
   * @param key the key of the entry the name is the value of, null when the field is no map
   * @param property the Java name of the field or oneof
   * @param name the name as it was received
   * @param json the JSON of a oneof member, null when there is none
   */
  record UnknownName(
      int field, @Nullable Object key, String property, String name, @Nullable Object json) {}

  private static UnknownFields of(byte[] wire, List<UnknownName> names) {
    return wire.length == 0 && names.isEmpty() ? EMPTY : new UnknownFields(wire, names);
  }

  private static UnknownFields ofWire(byte[] wire) {
    return of(wire, List.of());
  }

  List<UnknownName> names() {
    return names;
  }

  UnknownFields withNames(List<UnknownName> newNames) {
    return newNames.equals(names) ? this : of(wire, List.copyOf(newNames));
  }

  /** This carrier without the names that pass {@code drop}. */
  UnknownFields withoutNames(Predicate<UnknownName> drop) {
    return names.isEmpty() ? this : withNames(names.stream().filter(drop.negate()).toList());
  }

  /**
   * This carrier, when it can be written to the protobuf wire or to Avro.
   *
   * @return this carrier
   * @throws IllegalStateException if it holds a name of an unknown enum constant or oneof member
   */
  public UnknownFields requireNumbers() {
    if (!names.isEmpty()) {
      UnknownName first = names.get(0);
      throw new IllegalStateException(
          (first.field() == 0 ? "the member \"" : "the enum value \"")
              + first.name()
              + "\" of "
              + first.property()
              + (first.key() == null ? "" : "[" + first.key() + "]")
              + " came from JSON and has no number in this schema, so only JSON can carry it; set"
              + " the field, or write withoutUnrecognizedNames()");
    }
    return this;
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
   * @throws IllegalArgumentException if a field's value is not one value of its wire type
   */
  public static UnknownFields of(Iterable<UnknownField> fields) {
    Builder builder = builder();
    fields.forEach(builder::add);
    return builder.build();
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
    return proto == null || proto.asMap().isEmpty() ? EMPTY : ofWire(proto.toByteArray());
  }

  /**
   * The total serialized size in bytes of all captured fields (tag + value for each).
   *
   * <p>Used by the two-pass encode to size the output buffer before writing.
   *
   * @return the number of bytes this carrier would occupy on the wire
   */
  public int getSerializedSize() {
    requireNumbers();
    return wire.length;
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
    return new UnknownFields(
        Wire.concat(wire, other.wire),
        Stream.concat(names.stream(), other.names.stream()).toList());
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
    return without((number, type, wire, start, end) ->
            type == WireType.VARINT && contains(fieldNumbers, number))
        .withoutNames(name -> contains(fieldNumbers, name.field()));
  }

  /** Looks at one field: its value is {@code wire} from {@code start} to {@code end}. */
  @FunctionalInterface
  interface FieldTest {
    boolean test(int number, WireType type, byte[] wire, int start, int end);
  }

  /** As {@link FieldTest}, with nothing to say about the field. */
  @FunctionalInterface
  interface FieldVisitor {
    void visit(int number, WireType type, byte[] wire, int start, int end);
  }

  /** Visits the fields in wire order. */
  void forEach(FieldVisitor visitor) {
    int at = 0;
    while (at < wire.length) {
      int tag = (int) varintAt(wire, at);
      int end = fieldEnd(wire, at);
      visitor.visit(tag >>> 3, WireType.fromTag(tag), wire, varintEnd(wire, at), end);
      at = end;
    }
  }

  /** This carrier when no field passes {@code drop}, else a carrier with the others. */
  UnknownFields without(FieldTest drop) {
    WireBuffer kept = null;
    int keptTo = 0; // everything before it is in kept, or was dropped
    int at = 0;
    while (at < wire.length) {
      int tag = (int) varintAt(wire, at);
      int end = fieldEnd(wire, at);
      if (drop.test(tag >>> 3, WireType.fromTag(tag), wire, varintEnd(wire, at), end)) {
        if (kept == null) {
          kept = new WireBuffer();
        }
        kept.append(wire, keptTo, at);
        keptTo = end;
      }
      at = end;
    }
    if (kept == null) {
      return this;
    }
    kept.append(wire, keptTo, wire.length);
    return of(kept.toArray(), names);
  }

  private static boolean contains(int[] numbers, int number) {
    for (int n : numbers) {
      if (n == number) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether this carrier holds nothing to re-emit.
   *
   * @return {@code true} when this carrier holds nothing to re-emit.
   */
  public boolean isEmpty() {
    return wire.length == 0 && names.isEmpty();
  }

  /**
   * A fresh accumulator for a decode loop. Generated codecs obtain one via {@link Builder} before
   * the {@code while (!isAtEnd())} loop and hand its {@link Builder#build() result} to the record's
   * constructor as the {@code unknownFields} component.
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * The captured fields in wire order, most-recently-seen last, without the names of unknown enum
   * constants. Unless it is empty, the list is made anew by each call, so keep it rather than call
   * this in a loop.
   */
  public List<UnknownField> fields() {
    if (wire.length == 0) {
      return List.of();
    }
    List<UnknownField> fields = new ArrayList<>();
    forEach((number, type, wire, start, end) ->
        fields.add(new UnknownField(number, type, Arrays.copyOfRange(wire, start, end))));
    return Collections.unmodifiableList(fields);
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
    return Arrays.equals(wire, that.wire) && names.equals(that.names);
  }

  @Override
  public int hashCode() {
    return 31 * Arrays.hashCode(wire) + names.hashCode();
  }

  @Override
  public String toString() {
    return "UnknownFields" + fields() + (names.isEmpty() ? "" : names);
  }

  /**
   * Re-emit every captured field's bytes onto {@code out}, in wire order, as each field's tag then
   * its exact post-tag value.
   */
  public void writeTo(CodedOutputStream out) throws IOException {
    requireNumbers();
    out.writeRawBytes(wire);
  }

  /**
   * Convert this carrier to a protobuf-java {@link UnknownFieldSet}: the inverse of {@link
   * #fromProto}. Generated {@code Interop.to} uses it so unknown fields survive the round trip.
   *
   * @return the equivalent protobuf-java unknown-field set (the default instance when empty)
   */
  public UnknownFieldSet toProto() {
    requireNumbers();
    try {
      return isEmpty() ? UnknownFieldSet.getDefaultInstance() : UnknownFieldSet.parseFrom(wire);
    } catch (IOException e) {
      throw new IllegalStateException("unknown fields are not valid wire data", e);
    }
  }

  // The scanners below read this class's own blocks, which hold whole, valid fields.

  /** The index after the varint at {@code at}. */
  static int varintEnd(byte[] wire, int at) {
    int end = at;
    while (wire[end] < 0) {
      end++;
    }
    return end + 1;
  }

  static long varintAt(byte[] wire, int at) {
    long value = 0;
    int i = at;
    for (int shift = 0; ; shift += 7) {
      byte b = wire[i++];
      value |= (long) (b & 0x7F) << shift;
      if (b >= 0) {
        return value;
      }
    }
  }

  /** The index after the field whose tag is at {@code at}, a whole group for a start tag. */
  private static int fieldEnd(byte[] wire, int at) {
    int groups = 0;
    int end = at;
    do {
      int tag = (int) varintAt(wire, end);
      end = varintEnd(wire, end);
      switch (WireType.fromTag(tag)) {
        case VARINT -> end = varintEnd(wire, end);
        case I64 -> end += 8;
        case FIXED32 -> end += 4;
        case LENGTH_DELIMITED -> end = varintEnd(wire, end) + (int) varintAt(wire, end);
        case START_GROUP -> groups++;
        case END_GROUP -> groups--;
      }
    } while (groups > 0);
    return end;
  }

  /** A growing byte array. */
  private static final class WireBuffer {
    private byte[] array = new byte[32];
    private int size;

    void append(byte[] from, int start, int end) {
      int length = end - start;
      if (length > array.length - size) {
        array = Arrays.copyOf(array, Math.max(Math.addExact(size, length), grown(array.length)));
      }
      System.arraycopy(from, start, array, size, length);
      size += length;
    }

    void append(byte[] from) {
      append(from, 0, from.length);
    }

    void appendVarint(long value) {
      byte[] encoded = new byte[CodedOutputStream.computeUInt64SizeNoTag(value)];
      long rest = value;
      for (int i = 0; i < encoded.length - 1; i++) {
        encoded[i] = (byte) (rest | 0x80);
        rest >>>= 7;
      }
      encoded[encoded.length - 1] = (byte) rest;
      append(encoded);
    }

    void appendTag(int tag) {
      appendVarint(tag & 0xFFFFFFFFL);
    }

    private static int grown(int length) {
      return length > Integer.MAX_VALUE / 2 ? Integer.MAX_VALUE - 8 : length * 2;
    }

    byte[] toArray() {
      return Arrays.copyOf(array, size);
    }
  }

  /**
   * A mutable accumulator the generated decode loop captures into, one {@link UnknownField} per
   * unknown wire value, in wire order, then {@link #build()}'s into an immutable {@link
   * UnknownFields}.
   */
  public static final class Builder {

    /**
     * Captured so far; {@code null} until the first unknown field is seen, so the common all-known
     * decode loop allocates nothing.
     */
    @Nullable private WireBuffer captured;

    /**
     * The numbers of singular enum fields that no constant has, by field, until a later occurrence
     * replaces them. They are written after the last field, so replacing one needs no search
     * through what was captured.
     */
    @Nullable private Map<Integer, Integer> enumNumbers;

    /** The same for the entries of map fields, by field and key. */
    @Nullable private Map<Integer, Map<Object, byte[]>> enumEntries;

    private Builder() {}

    /**
     * Notes the number of a singular enum field, replacing the one of an earlier occurrence.
     *
     * @param known whether a constant has the number, so that there is nothing to keep
     */
    void enumNumber(int field, int number, boolean known) {
      if (!known) {
        if (enumNumbers == null) {
          enumNumbers = new LinkedHashMap<>();
        }
        enumNumbers.put(field, number);
      } else if (enumNumbers != null) {
        enumNumbers.remove(field);
      }
    }

    /** As {@link #enumNumber}, for an entry of a map field, replacing the one of the same key. */
    <K> void enumEntry(int field, MapKey<K> key, EnumEntry<K> entry, boolean known) {
      if (!known) {
        if (enumEntries == null) {
          enumEntries = new LinkedHashMap<>();
        }
        try {
          enumEntries
              .computeIfAbsent(field, f -> new LinkedHashMap<>())
              .put(entry.key(), entry.toByteArray(key));
        } catch (IOException e) {
          throw new IllegalStateException("a map entry could not be written to memory", e);
        }
      } else if (enumEntries != null) {
        Map<Object, byte[]> entries = enumEntries.get(field);
        if (entries != null) {
          entries.remove(entry.key());
        }
      }
    }

    private WireBuffer captured() {
      if (captured == null) {
        captured = new WireBuffer();
      }
      return captured;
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
      switch (WireType.fromTag(tag)) {
        case VARINT -> {
          long value = in.readRawVarint64();
          captured().appendTag(tag);
          captured().appendVarint(value);
        }
        case I64 -> append(tag, in.readRawBytes(8));
        case FIXED32 -> append(tag, in.readRawBytes(4));
        case LENGTH_DELIMITED -> {
          int length = in.readRawVarint32();
          byte[] content = in.readRawBytes(length);
          captured().appendTag(tag);
          captured().appendVarint(length);
          captured().append(content);
        }
        case START_GROUP -> append(tag, Groups.capture(in, tag));
        case END_GROUP -> throw Groups.unexpectedEnd();
      }
      return this;
    }

    private void append(int tag, byte[] value) {
      captured().appendTag(tag);
      captured().append(value);
    }

    /**
     * Append a field that was already captured.
     *
     * @param field the field
     * @return this builder, for chaining
     * @throws IllegalArgumentException if its number is not a field number, or its value is not one
     *     value of its wire type
     */
    public Builder add(UnknownField field) {
      int number = field.fieldNumber();
      if (number < 1 || number > MAX_FIELD_NUMBER) {
        throw new IllegalArgumentException("no field can have the number " + number);
      }
      int tag = field.wireType().tagFor(number);
      byte[] value = field.value();
      if (!isOneValue(tag, value)) {
        throw new IllegalArgumentException(
            "unknown field " + number + " does not hold one " + field.wireType() + " value");
      }
      append(tag, value);
      return this;
    }

    private static boolean isOneValue(int tag, byte[] value) {
      CodedInputStream in = CodedInputStream.newInstance(value);
      try {
        Wire.skip(in, tag);
        return in.isAtEnd();
      } catch (IOException e) {
        return false;
      }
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
      captured().appendTag(WireType.VARINT.tagFor(fieldNumber));
      captured().appendVarint(value);
      return this;
    }

    /**
     * Finish capturing: an empty accumulator yields the shared {@link #empty()} instead of
     * allocating a fresh empty carrier.
     */
    public UnknownFields build() {
      if (enumNumbers != null) {
        enumNumbers.forEach(this::addVarint);
        enumNumbers = null;
      }
      if (enumEntries != null) {
        enumEntries.forEach((field, entries) ->
            entries
                .values()
                .forEach(entry -> {
                  captured().appendTag(WireType.LENGTH_DELIMITED.tagFor(field));
                  captured().appendVarint(entry.length);
                  captured().append(entry);
                }));
        enumEntries = null;
      }
      return captured == null ? EMPTY : ofWire(captured.toArray());
    }
  }
}
