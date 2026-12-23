package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.google.protobuf.CodedInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import org.jspecify.annotations.Nullable;

/**
 * The enum numbers a record received but its schema has no constant for. They are kept in the
 * record's {@link UnknownFields}, so that writing the record passes them on: a number of a singular
 * or repeated field as that field, and a number in a map as an entry with its key.
 *
 * <p>Generated records call this class for their {@code Unrecognized} accessors, and to drop a
 * number once its field or key has another value.
 */
public final class UnrecognizedEnums {

  private UnrecognizedEnums() {}

  /**
   * The number kept for a singular enum field or oneof member.
   *
   * @return the number, or {@code null} when the value was understood or not sent
   */
  public static @Nullable Integer number(UnknownFields unknown, int field) {
    List<Integer> numbers = numbers(unknown, field);
    return numbers.isEmpty() ? null : numbers.getLast();
  }

  /** The numbers kept for a repeated enum field, in the order they were received. */
  public static List<Integer> numbers(UnknownFields unknown, int field) {
    if (unknown.isEmpty()) {
      return List.of();
    }
    List<Integer> numbers = new ArrayList<>();
    unknown.forEach((number, type, wire, start, end) -> {
      if (number == field && type == WireType.VARINT) {
        numbers.add((int) UnknownFields.varintAt(wire, start));
      }
    });
    return Collections.unmodifiableList(numbers);
  }

  /** The numbers kept for a map field, by key. */
  public static <K> Map<K, Integer> entries(UnknownFields unknown, int field, MapKey<K> key) {
    if (unknown.isEmpty()) {
      return Map.of();
    }
    Map<K, Integer> entries = new LinkedHashMap<>();
    unknown.forEach((number, type, wire, start, end) -> {
      EnumEntry<K> entry = number == field ? entry(type, wire, start, end, key) : null;
      if (entry != null) {
        entries.put(entry.key(), entry.number());
      }
    });
    return Collections.unmodifiableMap(entries);
  }

  /**
   * The value a decoded entry gives its key. A number without a constant is kept in {@code
   * unknown}, and the key gets the default; a known one replaces a number kept for the key before,
   * because the last entry of a key counts.
   *
   * @param lookup the enum's exact lookup, {@code null} for an unknown number
   * @param absent the map's value for a number that is not known
   */
  public static <K, E> E value(
      UnknownFields.Builder unknown,
      int field,
      MapKey<K> key,
      EnumEntry<K> entry,
      IntFunction<@Nullable E> lookup,
      E absent) {
    E constant = lookup.apply(entry.number());
    unknown.enumEntry(field, key, entry, constant != null);
    return constant == null ? absent : constant;
  }

  /**
   * {@code unknown} without the entries that no longer hold for {@code map}: their key was removed,
   * or has a value other than {@code absent}, which stands for an unknown number.
   */
  public static <K, E> UnknownFields superseded(
      UnknownFields unknown, int field, MapKey<K> key, Map<K, E> map, E absent) {
    return unknown.without((number, type, wire, start, end) -> {
      EnumEntry<K> entry = number == field ? entry(type, wire, start, end, key) : null;
      return entry != null && !absent.equals(map.get(entry.key()));
    });
  }

  /**
   * The entries of {@code map} to write: those whose key has a number in {@code unknown} are left
   * out, because the number is written instead.
   */
  public static <K, E> Map<K, E> recognized(
      Map<K, E> map, UnknownFields unknown, int field, MapKey<K> key) {
    Map<K, Integer> kept = entries(unknown, field, key);
    if (kept.isEmpty()) {
      return map;
    }
    Map<K, E> recognized = new LinkedHashMap<>(map);
    recognized.keySet().removeAll(kept.keySet());
    return recognized;
  }

  /** {@code unknown} without the entries kept for a map field. */
  public static UnknownFields withoutEntries(UnknownFields unknown, int field) {
    return unknown.without(
        (number, type, wire, start, end) -> number == field && type == WireType.LENGTH_DELIMITED);
  }

  /** The entry an unknown field holds, or null when it holds none, as in one built by hand. */
  private static <K> @Nullable EnumEntry<K> entry(
      WireType type, byte[] wire, int start, int end, MapKey<K> key) {
    if (type != WireType.LENGTH_DELIMITED) {
      return null;
    }
    int content = UnknownFields.varintEnd(wire, start);
    try {
      return EnumEntry.readBody(CodedInputStream.newInstance(wire, content, end - content), key);
    } catch (IOException | RecordViolationException e) {
      return null;
    }
  }
}
