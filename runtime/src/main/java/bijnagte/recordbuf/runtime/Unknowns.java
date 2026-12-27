package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordPath;
import bijnagte.recordbuf.runtime.validation.RecordViolation;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import com.google.protobuf.CodedInputStream;
import java.io.IOException;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.RandomAccess;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;

/**
 * What a record received that its schema does not know: enum values, and a oneof's discriminator in
 * JSON. (Unknown properties and fields are in the record's carriers.) They are kept in the record's
 * {@link UnknownFields}, so that writing the record passes them on: a number of a singular or
 * repeated field as that field, a number in a map as an entry with its key, and a name from JSON,
 * which only JSON can carry, beside them.
 *
 * <p>Generated records call this class for their {@code Unrecognized} accessors, and to drop a
 * number once its field or key has another value.
 */
public final class Unknowns {

  private Unknowns() {}

  /**
   * The value kept for a singular enum field or oneof member.
   *
   * @return the value, or {@code null} when it was understood or not sent
   */
  public static @Nullable UnrecognizedEnum value(
      UnknownFields unknown, int field, String property, Class<? extends Enum<?>> type) {
    List<UnrecognizedEnum> values = values(unknown, field, property, type);
    return values.isEmpty() ? null : values.getLast();
  }

  /** The values kept for a repeated enum field: numbers, then names, as they were received. */
  public static List<UnrecognizedEnum> values(
      UnknownFields unknown, int field, String property, Class<? extends Enum<?>> type) {
    if (unknown.isEmpty()) {
      return List.of();
    }
    int[] numbers = numbers(unknown, field);
    List<String> names =
        unknown.names().stream().filter(n -> n.field() == field).map(n -> n.name()).toList();
    return numbers.length == 0 && names.isEmpty()
        ? List.of()
        : new EnumValues(RecordPath.property(property), type, numbers, names);
  }

  /**
   * The values kept for an enum field, made when they are read: a packed field can hold one per
   * byte, and as objects they would take many times the memory of the message.
   */
  private static final class EnumValues extends AbstractList<UnrecognizedEnum>
      implements RandomAccess {

    private final RecordPath path;
    private final Class<? extends Enum<?>> type;
    private final int[] numbers;
    private final List<String> names;

    EnumValues(RecordPath path, Class<? extends Enum<?>> type, int[] numbers, List<String> names) {
      this.path = path;
      this.type = type;
      this.numbers = numbers;
      this.names = names;
    }

    @Override
    public UnrecognizedEnum get(int index) {
      Object value =
          index < numbers.length ? (Object) numbers[index] : names.get(index - numbers.length);
      return new UnrecognizedEnum(path, value, type);
    }

    @Override
    public int size() {
      return numbers.length + names.size();
    }
  }

  /** The values kept for a map field, by key. */
  @SuppressWarnings("unchecked") // The names of a map field were kept with its keys.
  public static <K> Map<K, UnrecognizedEnum> values(
      UnknownFields unknown,
      int field,
      String property,
      Class<? extends Enum<?>> type,
      MapKey<K> key) {
    if (unknown.isEmpty()) {
      return Map.of();
    }
    Map<K, Object> values = new LinkedHashMap<>(entries(unknown, field, key));
    for (UnknownFields.UnknownName name : unknown.names()) {
      if (name.field() == field && name.key() != null) {
        values.put((K) name.key(), name.name());
      }
    }
    Map<K, UnrecognizedEnum> out = new LinkedHashMap<>();
    values.forEach((k, value) ->
        out.put(
            k,
            new UnrecognizedEnum(
                RecordPath.root().underKey(property, Objects.requireNonNull(k)), value, type)));
    return Collections.unmodifiableMap(out);
  }

  /** The field number of the name of a oneof member, which has none. */
  private static final int NO_FIELD = 0;

  /**
   * The name kept for a oneof whose JSON named a member the schema does not have.
   *
   * @return the name, or {@code null} when the oneof was understood or not sent
   */
  public static @Nullable UnrecognizedMember member(
      UnknownFields unknown, String property, List<String> members) {
    for (UnknownFields.UnknownName name : unknown.names()) {
      if (isMember(name, property)) {
        return new UnrecognizedMember(
            RecordPath.property(property), name.name(), members, name.json());
      }
    }
    return null;
  }

  /** Whether {@code unknown} is a name of an enum constant or oneof member. */
  static boolean isUnrecognizedName(Unknown unknown) {
    return switch (unknown) {
      case UnrecognizedEnum e -> e.value() instanceof String;
      case UnrecognizedMember _ -> true;
      case UnknownProperty _, UnknownNumber _ -> false;
    };
  }

  private static boolean isMember(UnknownFields.UnknownName name, String property) {
    return name.field() == NO_FIELD && name.property().equals(property);
  }

  /** {@code unknown} after a oneof is set: without the name kept for it. */
  public static UnknownFields memberSet(UnknownFields unknown, String property) {
    return unknown.withoutNames(name -> isMember(name, property));
  }

  /** The numbers kept for a repeated enum field, in the order they were received. */
  private static int[] numbers(UnknownFields unknown, int field) {
    IntStream.Builder numbers = IntStream.builder();
    unknown.forEach((number, type, wire, start, end) -> {
      if (number == field && type == WireType.VARINT) {
        numbers.add((int) UnknownFields.varintAt(wire, start));
      }
    });
    return numbers.build().toArray();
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
   * Puts a decoded entry in a map with a closed enum. A number without a constant is kept in {@code
   * unknown} with the default as the key's value, but does not replace a value the key has.
   */
  public static <K, E> void putClosed(
      Map<K, E> map,
      UnknownFields.Builder unknown,
      int field,
      MapKey<K> key,
      EnumEntry<K> entry,
      IntFunction<@Nullable E> lookup,
      E absent) {
    if (lookup.apply(entry.number()) != null || !map.containsKey(entry.key())) {
      map.put(entry.key(), value(unknown, field, key, entry, lookup, absent));
    }
  }

  /**
   * Puts back the keys that protobuf-java leaves out of a map with a closed enum because their
   * number has no constant. It keeps their entries in the unknown fields.
   */
  public static <K, E> void putAbsent(
      Map<K, E> map, UnknownFields unknown, int field, MapKey<K> key, E absent) {
    entries(unknown, field, key).keySet().forEach(k -> map.putIfAbsent(k, absent));
  }

  /**
   * {@code unknown} without the entries that no longer hold for {@code map}: their key was removed,
   * or has a value other than {@code absent}, which stands for an unknown number.
   */
  public static <K, E> UnknownFields superseded(
      UnknownFields unknown, int field, MapKey<K> key, Map<K, E> map, E absent) {
    return unknown
        .without((number, type, wire, start, end) -> {
          EnumEntry<K> entry = number == field ? entry(type, wire, start, end, key) : null;
          return entry != null && !absent.equals(map.get(entry.key()));
        })
        .withoutNames(name -> name.field() == field && !absent.equals(map.get(name.key())));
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

  /**
   * Throws what a record does not know as violations; see {@link UnknownChecks}. It makes only the
   * ones the exception reports and counts the rest, because a small message can hold millions.
   */
  static void require(UnknownChecks<?> record) {
    Collector found = new Collector(null, ViolationCollector.MAX_VIOLATIONS);
    record.collectUnknowns(found);
    if (found.total == 0) {
      return;
    }
    ViolationCollector violations = null;
    for (Unknown e : found.found) {
      violations =
          ViolationCollector.add(
              violations,
              record.getClass(),
              e.path(),
              e.message(),
              e instanceof UnrecognizedEnum
                  ? RecordViolation.UNRECOGNIZED_ENUM_TEMPLATE
                  : RecordViolation.UNKNOWN_TEMPLATE,
              e.value());
    }
    ViolationCollector.throwIfAny(
        ViolationCollector.unreported(
            violations, record.getClass(), found.total - found.found.size()));
  }

  /**
   * Gathers what a record does not know. Generated code hands it what the accessor of each enum
   * field returns, and each field that can hold a message with one.
   */
  public static final class Collector {

    private final List<Unknown> found = new ArrayList<>();

    /** The most {@link #found} holds; what is over it is only counted. */
    private final int limit;

    /** How many were found, those over the limit included. */
    private int total;

    /** The values by JSON property, or null when that is not asked for. */
    private final @Nullable Map<String, Object> byProperty;

    Collector() {
      this(null, Integer.MAX_VALUE);
    }

    private Collector(@Nullable Map<String, Object> byProperty, int limit) {
      this.byProperty = byProperty;
      this.limit = limit;
    }

    List<Unknown> values() {
      return Collections.unmodifiableList(found);
    }

    private boolean isFull() {
      return found.size() >= limit;
    }

    private void add(Unknown unknown) {
      total++;
      if (!isFull()) {
        found.add(unknown);
      }
    }

    /** Adds {@code values}, which are not read once this is full. */
    private void addAll(Collection<? extends Unknown> values) {
      total += values.size();
      for (Unknown value : values) {
        if (isFull()) {
          return;
        }
        found.add(value);
      }
    }

    /** A singular field; {@code value} is null when it was understood. */
    public void value(String json, @Nullable UnrecognizedEnum value) {
      if (value != null) {
        add(value);
        if (byProperty != null) {
          byProperty.put(json, value);
        }
      }
    }

    /**
     * A singular field with a closed enum, which can have a value beside a number that is none.
     *
     * @param current the value of the field, or null when it has none
     */
    public void value(String json, @Nullable Object current, @Nullable UnrecognizedEnum value) {
      if (value != null && byProperty != null && !replaces(current, value)) {
        return;
      }
      value(json, value);
    }

    /** As {@link #value(String, Object, UnrecognizedEnum)}, for a oneof member. */
    public void member(
        String json,
        String discriminator,
        @Nullable Object current,
        @Nullable UnrecognizedEnum value) {
      if (value != null && byProperty != null && !replaces(current, value)) {
        return;
      }
      member(json, discriminator, value);
    }

    /** Whether the JSON has {@code value}; a name was read from JSON, where it was the value. */
    private static boolean replaces(@Nullable Object current, UnrecognizedEnum value) {
      return current == null || value.value() instanceof String;
    }

    /** A oneof member, with the JSON property that names the member that is set. */
    public void member(String json, String discriminator, @Nullable UnrecognizedEnum value) {
      value(json, value);
      if (value != null && byProperty != null) {
        byProperty.put(discriminator, json);
      }
    }

    /** A oneof; {@code value} is null when its discriminator was understood. */
    public void oneof(String json, @Nullable UnrecognizedMember value) {
      if (value != null) {
        add(value);
        if (byProperty != null) {
          byProperty.put(json, value.value());
          if (value.json() != null) {
            byProperty.put(value.value(), new MemberJson(value.json()));
          }
        }
      }
    }

    /**
     * The record's unknown protobuf fields, each number once. The numbers of its enum fields are
     * values without a constant, which are reported as such.
     */
    public void fields(UnknownFields unknown, List<Integer> enums, List<Integer> enumMaps) {
      if (byProperty != null || unknown.isEmpty()) {
        return;
      }
      Set<Integer> numbers = new LinkedHashSet<>();
      unknown.forEach((number, type, wire, start, end) -> {
        boolean isEnumValue =
            (type == WireType.VARINT && enums.contains(number))
                || (type == WireType.LENGTH_DELIMITED && enumMaps.contains(number));
        if (!isEnumValue) {
          numbers.add(number);
        }
      });
      for (Integer number : numbers) {
        add(new UnknownNumber(RecordPath.root().underKey("unknownFields", number), number));
      }
    }

    /** The record's unknown JSON properties. */
    public void properties(@Nullable Map<String, ?> jsonExtras) {
      if (byProperty == null && jsonExtras != null) {
        for (String name : jsonExtras.keySet()) {
          add(new UnknownProperty(RecordPath.property(name), name));
        }
      }
    }

    /** A repeated field. */
    public void values(String json, List<UnrecognizedEnum> values) {
      addAll(values);
      if (byProperty != null && !values.isEmpty()) {
        byProperty.put(json, values);
      }
    }

    /** A map with enum values. */
    public <K> void values(String json, Map<K, UnrecognizedEnum> values, MapKey<K> key) {
      addAll(values.values());
      if (byProperty != null && !values.isEmpty()) {
        Map<String, UnrecognizedEnum> byText = new LinkedHashMap<>();
        values.forEach((k, value) -> byText.put(key.toText(k), value));
        byProperty.put(json, byText);
      }
    }

    /** A flattened view, whose fields are properties of this record in JSON. */
    public void view(String field, @Nullable Object view) {
      if (byProperty == null) {
        message(field, view);
      } else if (view instanceof UnknownChecks<?> record) {
        record.collectUnknowns(this);
      }
    }

    /** A message field, or a oneof member that is a message; null when it is not set. */
    public void message(String field, @Nullable Object message) {
      nested(message, inner -> inner.under(field));
    }

    /** A repeated message field. */
    public void messages(String field, List<?> messages) {
      int i = 0;
      for (Object message : messages) {
        int index = i++;
        nested(message, inner -> inner.underIndex(field, index));
      }
    }

    /** A map with message values. */
    public void messageValues(String field, Map<?, ?> messages) {
      messages.forEach((key, message) -> nested(message, inner -> inner.underKey(field, key)));
    }

    /** A record of an earlier generator has no such check, and is passed over. */
    private void nested(@Nullable Object message, UnaryOperator<RecordPath> prefix) {
      if (byProperty == null && message instanceof UnknownChecks<?> record) {
        Collector inner =
            new Collector(null, limit == Integer.MAX_VALUE ? limit : limit - found.size());
        record.collectUnknowns(inner);
        total += inner.total - inner.found.size();
        for (Unknown e : inner.found) {
          RecordPath path = prefix.apply(e.path());
          add(
              switch (e) {
                case UnrecognizedEnum v -> new UnrecognizedEnum(path, v.value(), v.type());
                case UnrecognizedMember v ->
                    new UnrecognizedMember(path, v.value(), v.members(), v.json());
                case UnknownProperty v -> new UnknownProperty(path, v.value());
                case UnknownNumber v -> new UnknownNumber(path, v.value());
              });
        }
      }
    }
  }

  /**
   * The unrecognized values of a record itself, for writing them to JSON: by property, an {@link
   * UnrecognizedEnum}, a list of them, a map of them by key, or for a oneof the name of its member
   * and, under that name, its {@link MemberJson}.
   */
  public static Map<String, Object> byJsonProperty(UnknownChecks<?> record) {
    Map<String, Object> byProperty = new LinkedHashMap<>();
    record.collectUnknowns(new Collector(byProperty, Integer.MAX_VALUE));
    return byProperty;
  }

  /**
   * The JSON of a oneof member the schema does not have.
   *
   * @param json a Jackson {@code JsonNode}
   */
  public record MemberJson(Object json) {}

  /** The unrecognized values in the JSON of one record, for {@link #keep}. */
  public static final class Received {

    /** One value: at an index of a list, at a key of a map, or neither. */
    private record Item(int index, @Nullable String key, Object value) {}

    private final Map<String, List<Item>> items = new LinkedHashMap<>();

    /** The names of oneof members, each with its JSON once {@link #withoutMembers} has it. */
    private final Map<String, Optional<Object>> members = new LinkedHashMap<>();

    /** Whether nothing was received. */
    public boolean isEmpty() {
      return items.isEmpty();
    }

    /** A singular field; the value is a name or an {@code Integer}. */
    public void add(String property, Object value) {
      items.put(property, List.of(new Item(0, null, value)));
    }

    /** An element of a repeated field. */
    public void add(String property, int index, Object value) {
      items.computeIfAbsent(property, p -> new ArrayList<>()).add(new Item(index, null, value));
    }

    /** The value of a key of a map field. */
    public void add(String property, String key, Object value) {
      items.computeIfAbsent(property, p -> new ArrayList<>()).add(new Item(0, key, value));
    }

    /** The discriminator of a oneof. */
    public void addMember(String property, String name) {
      add(property, name);
      members.put(name, Optional.empty());
    }

    /** {@code extras} without the JSON of the members, which this takes. */
    private <V> Map<String, V> withoutMembers(Map<String, V> extras) {
      Map<String, V> others = new LinkedHashMap<>(extras);
      members.replaceAll(
          (name, json) -> json.isPresent() ? json : Optional.ofNullable(others.remove(name)));
      return others;
    }

    private List<Item> of(String property) {
      return items.getOrDefault(property, List.of());
    }
  }

  /**
   * A record that was read from JSON, with the values it has no constant for. The record holds the
   * default in their place: in a list at their index, which this removes, and in a map at their
   * key.
   */
  public static Object keep(UnknownChecks<?> record, Received received) {
    return Objects.requireNonNull(record.rewriteUnknowns(new Rewriter(received)));
  }

  /**
   * Changes the unrecognized values of a record: it adds the ones received in its JSON, or removes
   * the names from it and the messages in it. Generated code passes each field that matters through
   * it.
   */
  public static final class Rewriter {

    static final Rewriter WITHOUT_NAMES = new Rewriter(null);

    private final @Nullable Received received;

    private Rewriter(@Nullable Received received) {
      this.received = received;
    }

    /** A message field, which JSON has read as a record of its own. */
    @SuppressWarnings("unchecked") // A record rewrites to its own type.
    public <M> M message(M message) {
      return received == null && message instanceof UnknownChecks<?> record
          ? (M) record.rewriteUnknowns(this)
          : message;
    }

    /** As {@link #message}, for a field that may not be set. */
    public <M> @Nullable M optionalMessage(@Nullable M message) {
      return message == null ? null : message(message);
    }

    /** A flattened view, whose JSON is part of the record's. */
    @SuppressWarnings("unchecked") // A record rewrites to its own type.
    public <M> M view(M view) {
      return view instanceof UnknownChecks<?> record ? (M) record.rewriteUnknowns(this) : view;
    }

    /** As {@link #view}, for a view that may not be set. */
    public <M> @Nullable M optionalView(@Nullable M view) {
      return view == null ? null : view(view);
    }

    /** A repeated message field. */
    public <M> List<M> messages(List<M> messages) {
      return received == null ? messages.stream().map(this::message).toList() : messages;
    }

    /** A map with message values. */
    public <K, M> Map<K, M> messageValues(Map<K, M> messages) {
      if (received != null) {
        return messages;
      }
      Map<K, M> out = new LinkedHashMap<>();
      messages.forEach((key, message) -> out.put(key, message(message)));
      return out;
    }

    /** A field or oneof that is not set when the value of {@code json} is not known. */
    public <V> @Nullable V optional(String json, @Nullable V value) {
      return received == null || received.of(json).isEmpty() ? value : null;
    }

    /**
     * The record's unknown JSON properties, without the JSON of a oneof member, which goes with its
     * name. This comes before the fields.
     */
    public <V> @Nullable Map<String, V> extras(@Nullable Map<String, V> jsonExtras) {
      return received == null || jsonExtras == null
          ? jsonExtras
          : received.withoutMembers(jsonExtras);
    }

    /**
     * An enum field that cannot be without a value.
     *
     * @throws IllegalArgumentException if its value is not known, as on the protobuf wire
     */
    public <V> V required(String json, V value) {
      if (received != null && !received.of(json).isEmpty()) {
        throw new IllegalArgumentException(
            json
                + " is required, and its value \""
                + received.of(json).getFirst().value()
                + "\" is not known");
      }
      return value;
    }

    /** A repeated enum field, without the elements that stand for a value that is not known. */
    public <E> List<E> known(String json, List<E> values) {
      if (received == null || received.of(json).isEmpty()) {
        return values;
      }
      List<E> known = new ArrayList<>(values);
      for (Received.Item item : received.of(json).reversed()) {
        known.remove(item.index());
      }
      return known;
    }

    /** Starts the new unknown fields of the record. */
    public UnknownValues unknown(UnknownFields unknown) {
      return new UnknownValues(received, unknown);
    }
  }

  /** The unknown fields of a record that a {@link Rewriter} changes. */
  public static final class UnknownValues {

    private final @Nullable Received received;
    private final UnknownFields unknown;
    private final UnknownFields.Builder numbers = UnknownFields.builder();
    private final List<UnknownFields.UnknownName> names = new ArrayList<>();

    private UnknownValues(@Nullable Received received, UnknownFields unknown) {
      this.received = received;
      this.unknown = unknown;
    }

    /** An enum field that is no map. */
    public UnknownValues field(String json, String property, int field) {
      if (received != null) {
        for (Received.Item item : received.of(json)) {
          if (item.value() instanceof Integer number) {
            numbers.addVarint(field, number);
          } else {
            names.add(
                new UnknownFields.UnknownName(
                    field, null, property, item.value().toString(), null));
          }
        }
      }
      return this;
    }

    /** A oneof. */
    public UnknownValues oneof(String discriminator, String property) {
      if (received != null) {
        for (Received.Item item : received.of(discriminator)) {
          String name = item.value().toString();
          Object json = received.members.getOrDefault(name, Optional.empty()).orElse(null);
          names.add(new UnknownFields.UnknownName(NO_FIELD, null, property, name, json));
        }
      }
      return this;
    }

    /** A map with enum values. */
    public <K> UnknownValues map(String json, String property, int field, MapKey<K> type) {
      if (received != null) {
        for (Received.Item item : received.of(json)) {
          K key = type.fromText(Objects.requireNonNull(item.key()));
          if (item.value() instanceof Integer number) {
            numbers.enumEntry(field, type, new EnumEntry<>(key, number), false);
          } else {
            names.add(
                new UnknownFields.UnknownName(field, key, property, item.value().toString(), null));
          }
        }
      }
      return this;
    }

    /** The unknown fields with the changes. */
    public UnknownFields build() {
      return received == null
          ? unknown.withNames(List.of())
          : unknown.plus(numbers.build()).withNames(names);
    }
  }
}
