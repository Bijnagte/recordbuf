package bijnagte.recordbuf.json;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.annotation.Nulls;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.deser.jdk.StringDeserializer;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reading a oneof whose message members are inline in JSON: their fields are properties of the
 * parent, beside the discriminator ({@code {"name":"Rex","kind":"dog","breed":"Lab"}}).
 *
 * <p>It is the value of the discriminator parameter of a record's generated {@code @JsonCreator},
 * there also when the JSON has no discriminator. The creator takes the properties that are not its
 * own as a map, asks {@link #select} which member is set, and {@link #read} moves that member's
 * properties out of the map and reads them, with the mapper that reads the record. What is left in
 * the map are the record's unknown properties.
 */
public final class InlineOneof {

  /**
   * An attribute of a read: with {@code true}, every member has a property of its own, as in the
   * nested style, and no discriminator is needed. {@code recordbuf-graphql} reads inputs so. JSON
   * from a client never comes in this form, because a member can have a field of its own name.
   */
  public static final Object MEMBERS_NESTED = InlineOneof.class;

  private final DeserializationContext ctxt;
  private final @Nullable String discriminator;
  private final Class<?> record;

  /** The name of the inline member that {@link #select} found. */
  private @Nullable String selected;

  private InlineOneof(
      DeserializationContext ctxt,
      @Nullable String discriminator,
      @Nullable BeanProperty property) {
    this.ctxt = ctxt;
    this.discriminator = discriminator;
    this.record =
        property == null || property.getMember() == null
            ? Object.class
            : property.getMember().getDeclaringClass();
  }

  private boolean membersNested() {
    return Boolean.TRUE.equals(ctxt.getAttribute(MEMBERS_NESTED));
  }

  /** Whether the inline member {@code name} is set. */
  private boolean isSet(String name, Map<String, JsonNode> extras) {
    if (membersNested()) {
      JsonNode member = extras.get(name);
      return member != null && !member.isNull();
    }
    return name.equals(discriminator);
  }

  /**
   * On the parameter of a record's creator that takes the discriminator of a oneof with inline
   * members: the JSON names of the members, as {@link JsonOneof.Discriminator}.
   */
  @Target(ElementType.PARAMETER)
  @Retention(RetentionPolicy.RUNTIME)
  @JacksonAnnotationsInside
  @JsonDeserialize(using = Deserializer.class)
  @JsonSetter(nulls = Nulls.SET) // Also with a mapper that skips nulls: the creator needs a value.
  public @interface Discriminator {

    /** The JSON names of the members. */
    String[] value();

    /** The other names that the discriminator may have. */
    JsonOneof.Alias[] aliases() default {};
  }

  /**
   * On the method of a record that returns the inline member that is set: its fields are written
   * beside the discriminator.
   */
  @Target(ElementType.METHOD)
  @Retention(RetentionPolicy.RUNTIME)
  @JacksonAnnotationsInside
  @JsonUnwrapped
  public @interface Fields {}

  /** The members of a oneof and the JSON properties of the inline ones. */
  public static final class Members {

    private final String oneof;
    private final String property;
    private final List<String> names = new ArrayList<>();

    /** The properties of each inline member, by its name. */
    private final Map<String, Set<String>> inline = new LinkedHashMap<>();

    private Members(String oneof, String property) {
      this.oneof = oneof;
      this.property = property;
    }

    /** Adds a member whose fields are beside the discriminator, with their names and aliases. */
    public Members inline(String name, String... properties) {
      names.add(name);
      inline.put(name, Set.of(properties));
      return this;
    }

    /** Adds a member that has a property of its own. */
    public Members own(String name) {
      names.add(name);
      return this;
    }

    /**
     * Removes the properties of the inline members from the unknown properties of a record: once
     * the oneof is set in Java, they no longer say anything about it.
     */
    public void removeFrom(@Nullable Map<String, JsonNode> extras) {
      if (extras == null) {
        return;
      }
      inline.values().forEach(extras.keySet()::removeAll);
    }

    /**
     * The inline member as its fields go into the JSON of its parent. A member that was read on its
     * own, not in this parent, can have unknown properties. They are left out, as those of a
     * flattened view are: beside the fields of the parent, a name can mean something else. What
     * stays is what a oneof of the member itself left over, whose names are known.
     *
     * @param name the member's name
     * @param extras the unknown properties of the member
     * @param with makes the member with other unknown properties
     */
    public <T> T beside(
        String name,
        T member,
        @Nullable Map<String, JsonNode> extras,
        Function<Map<String, JsonNode>, T> with) {
      if (extras == null || extras.isEmpty()) {
        return member;
      }
      Map<String, JsonNode> known = new LinkedHashMap<>(extras);
      known.keySet().retainAll(Objects.requireNonNull(inline.get(name)));
      return known.size() == extras.size() ? member : with.apply(known);
    }
  }

  /**
   * The members of a oneof, to add in their order.
   *
   * @param oneof the oneof's name, for error messages
   * @param property the JSON property of its discriminator
   */
  public static Members members(String oneof, String property) {
    return new Members(oneof, property);
  }

  /**
   * Fails, because the records were generated in a way that has no JSON for a oneof with inline
   * members.
   *
   * @param oneof the oneof's interface
   * @param reason the end of the message
   * @throws UnsupportedOperationException always
   */
  @SuppressWarnings("DoNotCallSuggester") // Generated code calls it where the JSON would be.
  public static void unavailable(String oneof, String reason) {
    throw new UnsupportedOperationException(
        "There is no JSON for "
            + oneof
            + ", whose members are inline (recordbuf.json_oneof_style): "
            + reason);
  }

  /**
   * The value of a sealed message as one of its records, for the JSON creator of that record.
   *
   * @param type the record
   * @throws IllegalArgumentException if the JSON is of another record of the message
   */
  public static <T> T require(Class<T> type, Object value) {
    if (!type.isInstance(value)) {
      throw new IllegalArgumentException(
          "the JSON is of a "
              + value.getClass().getSimpleName()
              + ", not of a "
              + type.getSimpleName());
    }
    return type.cast(value);
  }

  /**
   * Checks the JSON of one record of a sealed message, which something other than {@code select}
   * chose by the discriminator.
   *
   * @param members the members of the oneof
   * @param kind the JSON name of the record's member, or {@code null} for no known member
   * @param discriminator the discriminator, or {@code null} when absent
   * @param extras the properties that are not the record's
   * @throws IllegalArgumentException if the properties are of another record, or of none
   */
  public static void requireKind(
      Members members,
      @Nullable String kind,
      @Nullable String discriminator,
      @Nullable Map<String, JsonNode> extras) {
    if (discriminator != null && !members.names.contains(discriminator)) {
      throw new IllegalArgumentException(
          "oneof "
              + members.oneof
              + ": unknown member \""
              + discriminator
              + "\"; expected one of "
              + members.names);
    }
    if (!Objects.equals(kind, discriminator)) {
      throw new IllegalArgumentException(
          "oneof "
              + members.oneof
              + ": \""
              + members.property
              + "\" is "
              + discriminator
              + ", but the record is that of "
              + kind);
    }
    for (Map.Entry<String, JsonNode> extra :
        extras == null ? Map.<String, JsonNode>of().entrySet() : extras.entrySet()) {
      if (extra.getValue() == null || extra.getValue().isNull()) {
        continue;
      }
      String name = extra.getKey();
      if (kind != null
          ? members.names.contains(name) && !members.inline.containsKey(name)
          : members.names.contains(name)
              || members.inline.values().stream().anyMatch(own -> own.contains(name))) {
        throw new IllegalArgumentException(
            "oneof "
                + members.oneof
                + (kind != null
                    ? " has more than one member set: [" + kind + ", " + name + "]"
                    : ": \""
                        + members.property
                        + "\" is missing, but \""
                        + name
                        + "\" is there; expected it to be one of "
                        + members.names));
      }
    }
  }

  /**
   * Whether the JSON says anything about the oneof through this parameter: it has a discriminator,
   * or a property of an inline member for which {@link #select} then fails.
   */
  public boolean isPresent(Members members, Map<String, JsonNode> extras) {
    return discriminator != null
        || members.inline.keySet().stream().anyMatch(name -> isSet(name, extras))
        || strayProperty(members, extras) != null;
  }

  /**
   * The index of the set member, or {@code -1} when the oneof is unset.
   *
   * <p>An inline member is set when the discriminator names it. A member with its own property
   * follows {@link JsonOneof#select}. With no member set and no discriminator, a property of an
   * inline member is malformed input, unless the mapper {@linkplain
   * RecordbufJsonModule#keepUnknowns keeps unknown values}.
   *
   * @param members the members of the oneof
   * @param extras the properties of the JSON object that no other parameter takes
   * @param values the bound values of the members with their own property, in their order, {@code
   *     null} for an absent one
   * @throws IllegalArgumentException if the properties do not describe exactly one member (or none)
   */
  public int select(Members members, Map<String, JsonNode> extras, @Nullable Object... values) {
    @Nullable Object[] present = new Object[members.names.size()];
    int own = 0;
    for (int i = 0; i < present.length; i++) {
      String name = members.names.get(i);
      if (members.inline.containsKey(name)) {
        present[i] = isSet(name, extras) ? name : null;
      } else {
        present[i] = values[own++];
      }
    }
    int set = JsonOneof.select(members.oneof, discriminator, members.names, present);
    selected = set < 0 ? null : members.names.get(set);
    if (set < 0 && discriminator == null) {
      Stray stray = strayProperty(members, extras);
      if (stray != null) {
        throw new IllegalArgumentException(
            "oneof "
                + members.oneof
                + ": \""
                + members.property
                + "\" is missing, but \""
                + stray.property()
                + "\" is a property of its member \""
                + stray.member()
                + "\"; expected \""
                + members.property
                + "\" to be one of "
                + members.names);
      }
    }
    return set;
  }

  /** A property of an inline member, found without the discriminator. */
  private record Stray(String property, String member) {}

  private @Nullable Stray strayProperty(Members members, Map<String, JsonNode> extras) {
    if (membersNested() || KeepUnknowns.isReading(ctxt)) {
      return null;
    }
    for (Map.Entry<String, JsonNode> extra : extras.entrySet()) {
      if (extra.getValue().isNull()) {
        continue;
      }
      for (Map.Entry<String, Set<String>> member : members.inline.entrySet()) {
        if (has(member.getValue(), extra.getKey())) {
          return new Stray(extra.getKey(), member.getKey());
        }
      }
    }
    return null;
  }

  /**
   * Reads the inline member that {@link #select} found, and removes its properties from {@code
   * extras}.
   *
   * @param type the record of the member
   */
  public <T> T read(Members members, Map<String, JsonNode> extras, Class<T> type) {
    String name = Objects.requireNonNull(selected);
    if (membersNested()) {
      try {
        return Objects.requireNonNull(ctxt.readTreeAsValue(extras.remove(name), type));
      } catch (JacksonException e) {
        throw e.prependPath(record, name);
      }
    }
    Set<String> properties = Objects.requireNonNull(members.inline.get(name));
    ObjectNode member = ctxt.getNodeFactory().objectNode();
    Iterator<Map.Entry<String, JsonNode>> it = extras.entrySet().iterator();
    while (it.hasNext()) {
      Map.Entry<String, JsonNode> extra = it.next();
      if (has(properties, extra.getKey())) {
        member.set(extra.getKey(), extra.getValue());
        it.remove();
      }
    }
    return Objects.requireNonNull(ctxt.readTreeAsValue(member, type));
  }

  private boolean has(Collection<String> properties, String name) {
    return properties.contains(name)
        || (ctxt.isEnabled(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES)
            && properties.stream().anyMatch(name::equalsIgnoreCase));
  }

  /** Reads the value of a {@link Discriminator} parameter. */
  public static final class Deserializer extends StdDeserializer<InlineOneof> {

    private final List<String> members;
    private final Map<String, String> aliases;
    private final @Nullable BeanProperty property;

    /** For Jackson, which then asks for the deserializer of the parameter at hand. */
    public Deserializer() {
      this(List.of(), Map.of(), null);
    }

    private Deserializer(
        List<String> members, Map<String, String> aliases, @Nullable BeanProperty property) {
      super(InlineOneof.class);
      this.members = members;
      this.aliases = aliases;
      this.property = property;
    }

    @Override
    public ValueDeserializer<?> createContextual(
        DeserializationContext ctxt, @Nullable BeanProperty property) {
      Discriminator declared =
          property == null ? null : property.getAnnotation(Discriminator.class);
      return declared == null
          ? this
          : new Deserializer(
              List.of(declared.value()), JsonOneof.byAlias(declared.aliases()), property);
    }

    @Override
    public InlineOneof deserialize(JsonParser p, DeserializationContext ctxt) {
      String name = StringDeserializer.instance.deserialize(p, ctxt);
      return new InlineOneof(
          ctxt, JsonOneof.kept(p, ctxt, property, name, members, aliases), property);
    }

    /** Also for a property that is not there. */
    @Override
    public InlineOneof getNullValue(DeserializationContext ctxt) {
      return new InlineOneof(ctxt, null, property);
    }
  }
}
